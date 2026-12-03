package yos.music.player.baselineprofile

import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Startup and per-interaction frame timings. Run on a physical device with an English UI
 * and the library already scanned:
 *
 *   ./gradlew :baselineprofile:connectedBenchmarkReleaseAndroidTest
 *
 * To compare against another revision, run the same benchmarks on both and compare
 * timeToInitialDisplayMs, frameDurationCpuMs and frameOverrunMs (P50/P90/P99).
 */
@RunWith(AndroidJUnit4::class)
class InteractionBenchmarks {
    @get:Rule
    val rule = MacrobenchmarkRule()

    // UseIfAvailable so the same benchmark runs against a build without a generated profile
    // (for example an older revision), giving a like-for-like comparison.
    private val compilation = CompilationMode.Partial(BaselineProfileMode.UseIfAvailable)

    private fun frames(
        setup: MacrobenchmarkScope.() -> Unit = {},
        measure: MacrobenchmarkScope.() -> Unit,
    ) = rule.measureRepeated(
        packageName = TARGET_PACKAGE,
        metrics = listOf(FrameTimingMetric()),
        compilationMode = compilation,
        startupMode = StartupMode.WARM,
        iterations = 5,
        setupBlock = {
            pressHome()
            startActivityAndWait()
            dismissFirstRunDialog()
            setup()
        },
        measureBlock = measure,
    )

    @Test
    fun coldStartup() = rule.measureRepeated(
        packageName = TARGET_PACKAGE,
        metrics = listOf(StartupTimingMetric()),
        compilationMode = compilation,
        startupMode = StartupMode.COLD,
        iterations = 10,
        setupBlock = { pressHome() },
    ) {
        startActivityAndWait()
    }

    @Test
    fun openSongs() = frames(setup = { goToLibrary() }) { openLibraryScreen("Songs") }

    @Test
    fun openAlbums() = frames(setup = { goToLibrary() }) { openLibraryScreen("Albums") }

    @Test
    fun openArtists() = frames(setup = { goToLibrary() }) { openLibraryScreen("Artists") }

    @Test
    fun switchTabs() = frames(setup = { goHome() }) { switchTabs() }

    @Test
    fun nowPlayingSkips() = frames(setup = { startPlaybackFromSongs() }) { nowPlayingSkips() }
}
