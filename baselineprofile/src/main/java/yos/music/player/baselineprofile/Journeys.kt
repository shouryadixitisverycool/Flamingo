package yos.music.player.baselineprofile

import android.view.KeyEvent
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.Until

const val TARGET_PACKAGE = "yos.music.player"
private const val WAIT_MS = 3_000L

// Journeys assume English UI and a library that has already been scanned
// (Settings > Refresh Media Library). Steps whose target isn't found are skipped.
// The bottom bar labels aren't exposed to accessibility, so tabs are tapped by position.

private enum class Tab(val xFraction: Float) { HOME(1f / 6), LIBRARY(0.5f), STATS(5f / 6) }

private fun MacrobenchmarkScope.tapTab(tab: Tab) {
    device.click((device.displayWidth * tab.xFraction).toInt(), (device.displayHeight * 0.922f).toInt())
    device.waitForIdle()
}

fun MacrobenchmarkScope.dismissFirstRunDialog() {
    device.wait(Until.findObject(By.text("Save Changes")), 1_000)?.click()
    device.waitForIdle()
}

fun MacrobenchmarkScope.tapText(text: String): Boolean {
    // The node can be replaced between lookup and click while a screen is still animating in.
    repeat(3) {
        val target = device.wait(Until.findObject(By.text(text)), WAIT_MS) ?: return false
        try {
            target.click()
            device.waitForIdle()
            return true
        } catch (_: StaleObjectException) {
            device.waitForIdle()
        }
    }
    return false
}

fun MacrobenchmarkScope.flingMainList() {
    val list = device.findObject(By.scrollable(true)) ?: return
    // Keep the fling away from the system gesture areas.
    list.setGestureMargin(device.displayWidth / 5)
    repeat(2) {
        list.fling(Direction.DOWN)
        device.waitForIdle()
    }
    list.fling(Direction.UP)
    device.waitForIdle()
}

fun MacrobenchmarkScope.goToLibrary() = tapTab(Tab.LIBRARY)

fun MacrobenchmarkScope.goHome() = tapTab(Tab.HOME)

/** From the Library tab: open [screen], fling its list, go back. */
fun MacrobenchmarkScope.openLibraryScreen(screen: String) {
    if (!tapText(screen)) return
    flingMainList()
    device.pressBack()
    device.waitForIdle()
}

/** Library tab, then each list screen: open, fling, back. */
fun MacrobenchmarkScope.browseLibrary() {
    goToLibrary()
    for (screen in listOf("Songs", "Albums", "Artists", "Playlists")) {
        openLibraryScreen(screen)
    }
}

/** Home -> Library -> Stats -> Home. */
fun MacrobenchmarkScope.switchTabs() {
    tapTab(Tab.LIBRARY)
    tapTab(Tab.STATS)
    flingMainList()
    tapTab(Tab.HOME)
}

/** Starts playback from the Songs list so the Now Playing sheet has a track. */
fun MacrobenchmarkScope.startPlaybackFromSongs() {
    goToLibrary()
    if (!tapText("Songs")) return
    tapText("Play")
    device.pressBack()
    device.waitForIdle()
}

/** Open the Now Playing sheet from the mini player, skip three tracks, close it. */
fun MacrobenchmarkScope.nowPlayingSkips() {
    device.click(device.displayWidth * 2 / 5, (device.displayHeight * 0.83f).toInt())
    device.waitForIdle()
    Thread.sleep(600) // let the open animation finish
    repeat(3) {
        device.pressKeyCode(KeyEvent.KEYCODE_MEDIA_NEXT)
        device.waitForIdle()
        Thread.sleep(400)
    }
    device.pressBack()
    device.waitForIdle()
    Thread.sleep(600)
}
