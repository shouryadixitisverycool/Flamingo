package yos.music.player.data.models

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.ViewModel
import yos.music.player.data.libraries.YosMediaItem

data class YourMixState(
    val songs: List<YosMediaItem> = emptyList(),
    val builtWithLoadedHistory: Boolean = false,
    val builtWithHistoryEnabled: Boolean = false,
    val builtUsingStats: Boolean = false,
    val builtUsingRecent: Boolean = false,
    val playedFromMix: Boolean = false,
)

class ImageViewModel : ViewModel() {
    val yourMixState: MutableState<YourMixState> = mutableStateOf(YourMixState())
}
