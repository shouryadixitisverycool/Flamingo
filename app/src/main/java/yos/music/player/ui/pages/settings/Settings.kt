package yos.music.player.ui.pages.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.navigation.NavController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import yos.music.player.R
import yos.music.player.code.MediaController
import yos.music.player.code.utils.player.CrossfadePolicy
import yos.music.player.code.utils.player.PlaybackFadeEngine
import yos.music.player.data.libraries.MusicLibrary
import yos.music.player.data.libraries.SettingsLibrary
import yos.music.player.ui.UI
import yos.music.player.ui.toUI
import yos.music.player.ui.widgets.basic.RoundColumn
import yos.music.player.ui.widgets.basic.Title

@Composable
fun Settings(navController: NavController) =
    SettingBackground {
        val context = LocalContext.current
        Title(title = stringResource(id = R.string.page_settings_title),
            onBack = {
                navController.popBackStack()
            },
            content = {
                item("settings") {
                    Column(Modifier.fillMaxSize()) {
                        // GroupSpacerMedium()
                        ListHeader(stringResource(id = R.string.page_library_title))
                        RoundColumn {
                            SwitchItem(
                                title = stringResource(id = R.string.settings_library_refresh_everytime),
                                onClick = {
                                    SettingsLibrary.RefreshEveryTime =
                                        !SettingsLibrary.RefreshEveryTime
                                },
                                checkedLambda = { SettingsLibrary.RefreshEveryTime }
                            )

                            Divider()
                            LabelItem(title = stringResource(id = R.string.settings_library_overview)) {
                                navController.toUI(UI.Settings.LibraryOverview)
                            }
                            Divider()
                            LabelItem(
                                title = stringResource(id = R.string.settings_library_artist_split_title),
                                desc = stringResource(id = R.string.settings_library_artist_split_desc),
                            ) {
                                navController.toUI(UI.Settings.ArtistSplit)
                            }
                        }

                        GroupSpacerMedium()
                        RoundColumn {
                            val scope = rememberCoroutineScope()
                            LabelItem(
                                title = stringResource(id = R.string.settings_library_refresh_now),
                                //desc = stringResource(id = R.string.settings_library_refresh_now_desc)
                                superLink = true
                            ) {
                                scope.launch(Dispatchers.Main) {
                                    var toast = Toast.makeText(
                                        context,
                                        R.string.tip_scanning,
                                        Toast.LENGTH_SHORT
                                    )
                                    toast.show()
                                    if (!MusicLibrary.hasAudioPermission(context)) {
                                        toast.cancel()
                                        Toast.makeText(context, R.string.permission_grant_subtitle, Toast.LENGTH_SHORT).show()
                                        return@launch
                                    }

                                    withContext(Dispatchers.IO) {
                                        MusicLibrary.scanMedia(context)
                                    }
                                    toast.cancel()
                                    val size = MediaController.mainMusicList.size
                                    if (size == 0) {
                                        toast = Toast.makeText(
                                            context,
                                            R.string.tip_no_song,
                                            Toast.LENGTH_SHORT
                                        )
                                    } else {
                                        val msg =
                                            context.getString(R.string.tip_scan_finished, size)
                                        toast = Toast.makeText(context, msg, Toast.LENGTH_SHORT)
                                    }
                                    toast.show()
                                }
                            }
                        }
                        ListHeader(content = stringResource(id = R.string.settings_library_refresh_now_desc))

                        GroupSpacer()
                        ListHeader(stringResource(id = R.string.settings_performance))
                        RoundColumn {
                            LabelItem(title = stringResource(id = R.string.settings_performance_lyric_title)) {
                                navController.toUI(UI.Settings.LyricSetting)
                            }
                            Divider()
                            LabelItem(title = stringResource(id = R.string.settings_performance_ui_title)) {
                                navController.toUI(UI.Settings.UserInterfaceSetting)
                            }
                            Divider()
                            LabelItem(title = stringResource(id = R.string.settings_performance_notification_title)) {
                                navController.toUI(UI.Settings.NotificationSetting)
                            }
                        }

                        GroupSpacer()
                        ListHeader(stringResource(id = R.string.settings_audio))
                        RoundColumn {
                            SelectItem(
                                title = stringResource(id = R.string.settings_audio_output_mode_title),
                                items = listOf(
                                    stringResource(id = R.string.settings_audio_output_mode_normal),
                                    stringResource(id = R.string.settings_audio_output_mode_bit_perfect_native),
                                    stringResource(id = R.string.settings_audio_output_mode_bit_perfect_usb)
                                ),
                                value = when (SettingsLibrary.AudioOutputMode) {
                                    2 -> stringResource(id = R.string.settings_audio_output_mode_bit_perfect_native)
                                    3 -> stringResource(id = R.string.settings_audio_output_mode_bit_perfect_usb)
                                    else -> stringResource(id = R.string.settings_audio_output_mode_normal)
                                },
                                onValueChange = { label ->
                                    SettingsLibrary.AudioOutputMode = when (label) {
                                        context.getString(R.string.settings_audio_output_mode_bit_perfect_native) -> 2
                                        context.getString(R.string.settings_audio_output_mode_bit_perfect_usb) -> 3
                                        else -> 1
                                    }
                                }
                            )
                            Divider()

                            SwitchItem(
                                title = stringResource(id = R.string.settings_audio_output_mode),
                                // desc = stringResource(id = R.string.settings_audio_output_mode_desc),
                                enabled = true,
                                onClick = {
                                    SettingsLibrary.AudioOutputMode = when (SettingsLibrary.AudioOutputMode) {
                                        1 -> stringResource(id = R.string.settings_audio_output_mode_normal
                                        2 -> stringResource(id = R.string.settings_audio_output_mode_bit_perfect_native
                                        3 -> stringResource(id = R.string.settings_audio_output_mode_bit_perfect_usb)
                                    }
                                },
                                checkedLambda = { SettingsLibrary.AudioOutputMode }
                            )
                        }
                                navController.toUI(UI.Settings.ExoplayerSetting)
                            }
                            Divider()
                            SwitchItem(
                                title = stringResource(id = R.string.settings_audio_fade_in_out),
                                // desc = stringResource(id = R.string.settings_audio_fade_in_out_desc),
                                onClick = {
                                    SettingsLibrary.FadePlay = !SettingsLibrary.FadePlay
                                },
                                checkedLambda = { SettingsLibrary.FadePlay }
                            )
                        }
                        ListHeader(content = stringResource(id = R.string.settings_audio_fade_in_out_desc))

                        GroupSpacerMedium()
                        RoundColumn {
                            val offLabel = stringResource(id = R.string.settings_audio_crossfade_off)
                            val secondsFormat = stringResource(id = R.string.settings_audio_crossfade_seconds)
                            val crossfadeLabels = remember(offLabel, secondsFormat) {
                                CrossfadePolicy.DURATION_OPTIONS_MS.associateWith { ms ->
                                    if (ms == 0L) offLabel else secondsFormat.format(ms / 1_000L)
                                }
                            }
                            val crossfadeMs = SettingsLibrary.CrossfadeDurationMs
                            SelectItem(
                                title = stringResource(id = R.string.settings_audio_crossfade),
                                items = crossfadeLabels.values.toList(),
                                value = crossfadeLabels[crossfadeMs] ?: secondsFormat.format(crossfadeMs / 1_000L),
                                onValueChange = { label ->
                                    crossfadeLabels.entries.firstOrNull { it.value == label }?.let {
                                        SettingsLibrary.CrossfadeDurationMs = it.key
                                        PlaybackFadeEngine.active?.onSettingsChanged()
                                    }
                                }
                            )
                            Divider()
                            SwitchItem(
                                enabled = crossfadeMs > 0L,
                                title = stringResource(id = R.string.settings_audio_crossfade_album_gapless),
                                onClick = if (crossfadeMs > 0L) {
                                    {
                                        SettingsLibrary.CrossfadeKeepAlbumsGapless =
                                            !SettingsLibrary.CrossfadeKeepAlbumsGapless
                                        PlaybackFadeEngine.active?.onSettingsChanged()
                                    }
                                } else null,
                                checkedLambda = { SettingsLibrary.CrossfadeKeepAlbumsGapless }
                            )
                        }
                        ListHeader(content = stringResource(id = R.string.settings_audio_crossfade_desc))

                        GroupSpacer()
                        ListHeader(stringResource(id = R.string.settings_play))
                        RoundColumn {
                            SwitchItem(
                                title = stringResource(id = R.string.settings_play_history),
                                // desc = stringResource(id = R.string.settings_play_history_desc),
                                onClick = { },
                                checkedLambda = { SettingsLibrary.ListenHistory }
                            )
                        }
                        ListHeader(content = stringResource(id = R.string.settings_play_history_desc))

                        GroupSpacer()
                        ListHeader(stringResource(id = R.string.settings_stats))
                        StatsDataSection()
                        ListHeader(content = stringResource(id = R.string.settings_stats_desc))

                        GroupSpacer()
                        ListHeader(stringResource(id = R.string.settings_extend))
                        RoundColumn {
                            LabelItem(
                                title = stringResource(id = R.string.settings_extend_statusbarlyric),
                                // desc = stringResource(id = R.string.settings_extend_statusbarlyric_desc)
                            ) {
                                navController.toUI(UI.Settings.LyricGetter)
                            }
                        }

                        GroupSpacer()
                        ListHeader(stringResource(id = R.string.settings_others))
                        RoundColumn {
                            LabelItem(
                                title = stringResource(id = R.string.settings_others_about),
                                // desc = stringResource(id = R.string.settings_others_about_desc)
                            ) {
                                navController.toUI(UI.Settings.About)
                            }
                        }
                    }
                }
            })
    }


fun safeStartActivity(context: Context, intent: Intent, options: Bundle?) {
    if (intent.resolveActivity(context.packageManager) != null) {
        ContextCompat.startActivity(context, intent, options)
    } else {
        Toast.makeText(
            context,
            context.getString(R.string.tip_intent_resolve_failed),
            Toast.LENGTH_SHORT
        ).show()
    }
}

fun startWeb(url: String, context: Context) {
    try {
        val uri: Uri =
            Uri.parse(url)
        val intent = Intent(Intent.ACTION_VIEW, uri)
        safeStartActivity(context, intent, null)
    } catch (_: Exception) {
    }
}
