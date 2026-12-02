package yos.music.player.data.objects

import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableIntStateOf

@Stable
object MainViewModelObject {
    // val statusBarLyricHooked = mutableStateOf(false)
    // val statusBarLyricVersion = mutableIntStateOf(0)

    val syncLyricIndex = mutableIntStateOf(-1)

    // val nowPage = mutableStateOf(NowPlayingPage.Album)
}