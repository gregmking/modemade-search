package com.gregmking.modemade.search.baselineprofile

import android.os.SystemClock
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.util.regex.Pattern

/**
 * Records the code Modemade Search runs when its panel opens, while a question is typed and sent, and in Settings. An
 * emulator has no key of its own, so no answer comes: what draws one is not in the profile.
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {

    @get:Rule
    val rule = BaselineProfileRule()

    /** Opening the panel: the startup profile, and part of the baseline profile. */
    @Test
    fun startup() = rule.collect(packageName = PACKAGE, includeInStartupProfile = true) { openPanel() }

    /** A question and Settings: the baseline profile only. */
    @Test
    fun journeys() = rule.collect(packageName = PACKAGE, includeInStartupProfile = false) {
        openPanel()
        expect(tap(By.desc("Settings"))) { "The panel has no way to Settings" }
        for (page in listOf("Your instructions", "Search provider", "Open-source licenses")) {
            expect(tap(By.text(page))) { "$page isn't there" }
            expect(device.wait(Until.gone(By.text(LAST)), 5_000)) { "$page didn't open" }
            settle()
            flingList()
            expect(tap(By.desc("Back"))) { "$page has no Back" }
            expect(device.wait(Until.hasObject(By.text(LAST)), 5_000)) { "Back didn't return from $page" }
            settle()
        }
        flingList()
        expect(tap(By.desc("Back"))) { "Settings has no Back" }
        val field = device.wait(Until.findObject(By.clazz("android.widget.EditText")), 5_000)
        expect(field != null) { "The panel didn't come back" }
        field.text = "When is sunrise?"
        expect(tap(By.desc("Search"))) { "The question can't be sent" }
        // Without a network it says so, and with one that the key is wrong.
        expect(device.wait(Until.hasObject(By.text(Pattern.compile("Try again|Check your key"))), 40_000)) { "Nothing came of the question" }
        device.waitForIdle()
    }

    private fun MacrobenchmarkScope.openPanel() {
        device.executeShellCommand("am broadcast --include-stopped-packages -n $PACKAGE/.ProfileKey")
        killProcess()
        pressHome()
        startActivityAndWait()
        expect(device.wait(Until.hasObject(By.clazz("android.widget.EditText")), 10_000)) { "The panel didn't open" }
    }

    private fun MacrobenchmarkScope.expect(ok: Boolean, what: () -> String) {
        if (!ok) {
            val screen = ByteArrayOutputStream().also { device.dumpWindowHierarchy(it) }.toString()
            throw AssertionError("${what()}. On screen:\n${screen.take(20_000)}")
        }
    }

    /** Waits for the page on its way out to be gone. Until then it has a Back too, which does nothing. */
    private fun MacrobenchmarkScope.settle() {
        val until = SystemClock.uptimeMillis() + 5_000
        while (device.findObjects(By.desc("Back")).size > 1 && SystemClock.uptimeMillis() < until) SystemClock.sleep(50)
        device.waitForIdle()
    }

    private fun MacrobenchmarkScope.flingList() {
        for (direction in listOf(Direction.DOWN, Direction.UP)) {
            try {
                val list = device.findObject(By.scrollable(true)) ?: return
                list.setGestureMargin(device.displayWidth / 5)
                list.fling(direction)
            } catch (_: StaleObjectException) {
                // The list was redrawn while being found; carry on with the next fling.
            }
            device.waitForIdle()
        }
    }

    /**
     * Taps what [selector] finds within [timeout] ms. The screen keeps redrawing while it settles, which can replace a found element before it's tapped: find it again.
     */
    private fun MacrobenchmarkScope.tap(selector: BySelector, timeout: Long = 5_000): Boolean {
        repeat(3) {
            val found = device.wait(Until.findObject(selector), timeout) ?: return false
            try {
                found.click()
                return true
            } catch (_: StaleObjectException) {
                // Redrawn between finding and tapping: try again.
            }
        }
        return false
    }

    private companion object {
        const val PACKAGE = "com.gregmking.modemade.search"
        /** A heading that only the first page of Settings has. */
        const val LAST = "Ways to start"
    }
}
