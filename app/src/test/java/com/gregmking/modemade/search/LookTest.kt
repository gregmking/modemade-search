package com.gregmking.modemade.search

import android.content.Context
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.core.graphics.createBitmap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.xmlpull.v1.XmlPullParser
import java.io.File

/** Which skin these tests were built with. */
internal val skinName: String get() = checkNotNull(System.getProperty("skin"))

/** Drawings to look at, in app/build/screens. */
internal fun Bitmap.keep(name: String) = File(checkNotNull(System.getProperty("screens")), "$name.png").run {
    parentFile?.mkdirs()
    outputStream().use { compress(Bitmap.CompressFormat.PNG, 100, it) }
}

/** The app opens in its own skin, with its own icon. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h914dp-420dpi")
class LookTest {
    @get:Rule val rule = createAndroidComposeRule<SearchActivity>()
    private val context: Context = RuntimeEnvironment.getApplication()

    @Test fun `the build has the skin it says it has`() =
        assertEquals("${skinName}Skin".lowercase(), SelectedSkin::class.java.simpleName.lowercase())

    @Test fun `every license can be read`() {
        assertEquals(3, skinLicenses.size)
        for ((name, read) in skinLicenses) assertTrue(name, read(context).length > 500)
    }

    @Test fun `opens in light`() = opens("early-light")
    @Test @Config(qualifiers = "+night") fun `opens in the dark`() = opens("early-dark")

    private fun opens(name: String) {
        rule.onNodeWithText(context.getString(R.string.early_title)).assertExists()
        rule.onRoot().captureToImage().asAndroidBitmap().keep(name)
    }

    @Test fun `the icon stays inside what every launcher shows`() {
        val icon = context.getDrawable(R.mipmap.ic_launcher) as AdaptiveIconDrawable
        for ((name, layer) in listOf("foreground" to icon.foreground, "monochrome" to checkNotNull(icon.monochrome))) {
            val size = 432
            val drawn = createBitmap(size, size)
            layer.setBounds(0, 0, size, size)
            layer.draw(Canvas(drawn))
            var marks = 0
            for (y in 0 until size) for (x in 0 until size) if (Color.alpha(drawn.getPixel(x, y)) > 128) {
                marks++
                // Launchers may cut the icon down to a circle 66 of its 108 dp across.
                val out = kotlin.math.hypot(x + .5 - size / 2, y + .5 - size / 2) * 108 / size
                assertFalse("$name at $x, $y", out > 33)
            }
            assertTrue("$name is empty", marks > 1000)
        }
        val whole = createBitmap(432, 432)
        icon.setBounds(0, 0, 432, 432)
        icon.draw(Canvas(whole))
        whole.keep("icon")
    }

    @Test fun `nothing is backed up or moved to another phone`() {
        assertEquals(0, context.applicationInfo.flags and ApplicationInfo.FLAG_ALLOW_BACKUP)
        val left = mutableMapOf<String, Set<String>>()
        var section = ""
        val rules = context.resources.getXml(R.xml.data_extraction)
        while (rules.next() != XmlPullParser.END_DOCUMENT) if (rules.eventType == XmlPullParser.START_TAG) when (rules.name) {
            "cloud-backup", "device-transfer" -> { section = rules.name; left[section] = PLACES }
            "exclude" -> if (rules.getAttributeValue(null, "path") == ".") left[section] = left.getValue(section) - rules.getAttributeValue(null, "domain")
        }
        assertEquals(mapOf("cloud-backup" to emptySet<String>(), "device-transfer" to emptySet()), left)
    }

    private companion object {
        /** Everywhere Android can take an app's data from. */
        val PLACES = listOf("root", "file", "database", "sharedpref").flatMap { listOf(it, "device_$it") }.toSet() + "external"
    }
}
