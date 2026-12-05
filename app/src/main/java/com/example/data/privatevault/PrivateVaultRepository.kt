package com.example.data.privatevault

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.example.core.ThumbnailLoader
import com.example.data.local.PrivateItemDao
import com.example.data.local.PrivateItemEntity
import com.example.domain.model.MediaItem
import com.example.domain.model.PrivateMediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
private const val KEY_ALIAS = "gallery_private_vault_aes256"
private const val TRANSFORMATION = "AES/GCM/NoPadding"
private const val GCM_TAG_BITS = 128
private const val GCM_IV_BYTES = 12

class PrivateVaultRepository(
    private val context: Context,
    private val privateItemDao: PrivateItemDao,
) {
    private val vaultDir: File by lazy {
        File(context.filesDir, "private_vault").apply {
            if (!exists()) mkdirs()
            val nomedia = File(this, ".nomedia")
            if (!nomedia.exists()) nomedia.createNewFile()
        }
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    fun observeItems(): Flow<List<PrivateMediaItem>> =
        privateItemDao.observeAll().map { list ->
            list.map {
                PrivateMediaItem(
                    id = it.id,
                    encryptedFileName = it.encryptedFileName,
                    originalName = it.originalName,
                    mimeType = it.mimeType,
                    isVideo = it.isVideo,
                    createdAtMs = it.createdAtMs,
                    sizeBytes = it.sizeBytes,
                    durationMs = it.durationMs,
                    width = it.width,
                    height = it.height,
                )
            }
        }

    suspend fun importFromMediaStore(item: MediaItem): PrivateMediaItem? = withContext(Dispatchers.IO) {
        val encName = "vault_${UUID.randomUUID()}.enc"
        val outFile = File(vaultDir, encName)

        val key = getOrCreateKey()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv

        val copied = runCatching {
            context.contentResolver.openInputStream(item.uri)?.use { input ->
                FileOutputStream(outFile).use { fos ->
                    fos.write(iv.size)
                    fos.write(iv)
                    CipherOutputStream(fos, cipher).use { cos ->
                        input.copyTo(cos, bufferSize = 64 * 1024)
                    }
                }
                true
            } ?: false
        }.getOrDefault(false)

        if (!copied) {
            outFile.delete()
            return@withContext null
        }

        // Also store encrypted thumbnail for instant private grid display
        runCatching {
            val thumb = ThumbnailLoader.loadThumbnail(context, item.uri, item.isVideo, 360)
            if (thumb != null) {
                val baos = ByteArrayOutputStream()
                thumb.compress(Bitmap.CompressFormat.JPEG, 85, baos)
                encryptBytesToFile(baos.toByteArray(), File(vaultDir, "$encName.thumb"))
            }
        }

        val entity = PrivateItemEntity(
            encryptedFileName = encName,
            originalName = item.displayName,
            mimeType = item.mimeType,
            isVideo = item.isVideo,
            createdAtMs = System.currentTimeMillis(),
            sizeBytes = item.sizeBytes,
            durationMs = item.durationMs,
            width = item.width,
            height = item.height,
        )
        val id = privateItemDao.insert(entity)
        PrivateMediaItem(
            id = id,
            encryptedFileName = entity.encryptedFileName,
            originalName = entity.originalName,
            mimeType = entity.mimeType,
            isVideo = entity.isVideo,
            createdAtMs = entity.createdAtMs,
            sizeBytes = entity.sizeBytes,
            durationMs = entity.durationMs,
            width = entity.width,
            height = entity.height,
        )
    }

    suspend fun decryptThumbnail(item: PrivateMediaItem): Bitmap? = withContext(Dispatchers.IO) {
        val thumbFile = File(vaultDir, "${item.encryptedFileName}.thumb")
        if (thumbFile.exists()) {
            val bytes = decryptFileToBytes(thumbFile) ?: return@withContext null
            return@withContext BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }
        if (!item.isVideo) {
            val bytes = decryptFileToBytes(File(vaultDir, item.encryptedFileName)) ?: return@withContext null
            val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
            return@withContext BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        }
        null
    }

    suspend fun decryptBitmap(item: PrivateMediaItem): Bitmap? = withContext(Dispatchers.IO) {
        if (item.isVideo) return@withContext null
        val bytes = decryptFileToBytes(File(vaultDir, item.encryptedFileName)) ?: return@withContext null
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }

    suspend fun decryptToTempFile(item: PrivateMediaItem): File? = withContext(Dispatchers.IO) {
        val encFile = File(vaultDir, item.encryptedFileName)
        if (!encFile.exists()) return@withContext null
        val ext = item.originalName.substringAfterLast('.', if (item.isVideo) "mp4" else "jpg")
        val temp = File(context.cacheDir, "vault_play_${item.id}.$ext")
        val ok = decryptFileToFile(encFile, temp)
        if (ok) temp else null
    }

    suspend fun restoreToGallery(item: PrivateMediaItem): Uri? = withContext(Dispatchers.IO) {
        val encFile = File(vaultDir, item.encryptedFileName)
        if (!encFile.exists()) return@withContext null

        val collection = if (item.isVideo) {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        } else {
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, item.originalName)
            put(MediaStore.MediaColumns.MIME_TYPE, item.mimeType)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val dir = if (item.isVideo) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES
                put(MediaStore.MediaColumns.RELATIVE_PATH, "$dir/Gallery")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
        }

        val uri = context.contentResolver.insert(collection, values) ?: return@withContext null
        val ok = runCatching {
            context.contentResolver.openOutputStream(uri)?.use { out ->
                FileInputStream(encFile).use { fis ->
                    val ivLen = fis.read()
                    if (ivLen != GCM_IV_BYTES) return@runCatching false
                    val iv = ByteArray(ivLen)
                    if (fis.read(iv) != ivLen) return@runCatching false
                    val cipher = Cipher.getInstance(TRANSFORMATION)
                    cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
                    CipherInputStream(fis, cipher).use { cis ->
                        cis.copyTo(out, bufferSize = 64 * 1024)
                    }
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                context.contentResolver.update(
                    uri,
                    ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) },
                    null,
                    null,
                )
            }
            true
        }.getOrDefault(false)

        if (!ok) {
            runCatching { context.contentResolver.delete(uri, null, null) }
            return@withContext null
        }

        deletePrivateItem(item)
        uri
    }

    suspend fun deletePrivateItem(item: PrivateMediaItem) = withContext(Dispatchers.IO) {
        File(vaultDir, item.encryptedFileName).delete()
        File(vaultDir, "${item.encryptedFileName}.thumb").delete()
        privateItemDao.deleteById(item.id)
    }

    private fun encryptBytesToFile(plain: ByteArray, dest: File) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        FileOutputStream(dest).use { fos ->
            fos.write(iv.size)
            fos.write(iv)
            CipherOutputStream(fos, cipher).use { it.write(plain) }
        }
    }

    private fun decryptFileToBytes(src: File): ByteArray? = runCatching {
        FileInputStream(src).use { fis ->
            val ivLen = fis.read()
            if (ivLen <= 0 || ivLen > 32) return null
            val iv = ByteArray(ivLen)
            if (fis.read(iv) != ivLen) return null
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            CipherInputStream(fis, cipher).use { it.readBytes() }
        }
    }.getOrNull()

    private fun decryptFileToFile(src: File, dest: File): Boolean = runCatching {
        FileInputStream(src).use { fis ->
            val ivLen = fis.read()
            if (ivLen <= 0 || ivLen > 32) return false
            val iv = ByteArray(ivLen)
            if (fis.read(iv) != ivLen) return false
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            CipherInputStream(fis, cipher).use { cis ->
                FileOutputStream(dest).use { fos ->
                    cis.copyTo(fos, bufferSize = 64 * 1024)
                }
            }
        }
        true
    }.getOrDefault(false)
}
