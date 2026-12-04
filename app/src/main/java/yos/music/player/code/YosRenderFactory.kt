package yos.music.player.code

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory

@OptIn(UnstableApi::class)
class YosRenderFactory(context: Context) : DefaultRenderersFactory(context)
