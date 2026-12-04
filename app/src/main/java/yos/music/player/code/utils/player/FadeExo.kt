package yos.music.player.code.utils.player

import androidx.compose.runtime.Stable
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import yos.music.player.data.objects.MediaViewModelObject

/**
 * Play and pause from the UI. The fade itself happens in the playback service
 * ([PlaybackFadeEngine]), which also handles the notification and other
 * session controllers, so these only send the command and update the play
 * button right away.
 */
@Stable
object FadeExo {
    fun MediaController.fadePlay() {
        MediaViewModelObject.isPlaying.value = true
        if (playbackState == Player.STATE_IDLE) {
            prepare()
        }
        play()
    }

    fun MediaController.fadePause() {
        MediaViewModelObject.isPlaying.value = false
        pause()
    }

    /**
     * Fade-to-pause with a caller-supplied duration. Used by the sleep timer
     * (PRD §5.6.4 FR-ST-9) so its fade can be longer than the play/pause
     * button's default. If [durationMs] is 0 or negative the call is a hard
     * pause with no fade.
     */
    fun MediaController.fadePause(durationMs: Long) {
        MediaViewModelObject.isPlaying.value = false
        val engine = PlaybackFadeEngine.active
        if (engine != null) {
            engine.pause(durationMs.coerceAtLeast(0L))
        } else {
            pause()
        }
    }
}
