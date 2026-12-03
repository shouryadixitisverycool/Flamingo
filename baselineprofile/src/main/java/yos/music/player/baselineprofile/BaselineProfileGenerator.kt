package yos.music.player.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Generates the app's baseline profile. Run on a physical device with an English UI and
 * a scanned music library:
 *
 *   ./gradlew :app:generateBaselineProfile
 *
 * The result is written to app/src/release/generated/baselineProfiles/ and should be
 * committed. Re-run after large UI changes.
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {
    @get:Rule
    val rule = BaselineProfileRule()

    @Test
    fun generate() = rule.collect(packageName = TARGET_PACKAGE, includeInStartupProfile = true) {
        pressHome()
        startActivityAndWait()
        dismissFirstRunDialog()
        browseLibrary()
        switchTabs()
        startPlaybackFromSongs()
        nowPlayingSkips()
    }
}
