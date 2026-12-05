package com.example

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import com.example.data.mediastore.PhotoBitmapProcessor
import com.example.domain.model.EditFilterPreset
import com.example.domain.model.PhotoEditState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `read localized app_name from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val enConfig = Configuration(context.resources.configuration).apply {
            setLocale(Locale.ENGLISH)
        }
        val enContext = context.createConfigurationContext(enConfig)
        assertEquals("Gallery", enContext.getString(R.string.app_name))

        val ruConfig = Configuration(context.resources.configuration).apply {
            setLocale(Locale("ru"))
        }
        val ruContext = context.createConfigurationContext(ruConfig)
        assertEquals("Галерея", ruContext.getString(R.string.app_name))
    }

    @Test
    fun `photo editor processor rotates and crops bitmap`() {
        val src = Bitmap.createBitmap(100, 50, Bitmap.Config.ARGB_8888)
        val state = PhotoEditState(
            rotationDegrees = 90,
            filterPreset = EditFilterPreset.BW,
            vignette = 0.4f,
        )
        val out = PhotoBitmapProcessor.renderEditedBitmap(src, state)
        assertEquals(50, out.width)
        assertEquals(100, out.height)
        assertTrue(!out.isRecycled)
        out.recycle()
        src.recycle()
    }
}
