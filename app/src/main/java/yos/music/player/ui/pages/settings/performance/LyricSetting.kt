package yos.music.player.ui.pages.settings.performance

import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavController
import kotlinx.coroutines.launch
import yos.music.player.R
import yos.music.player.data.libraries.SettingsLibrary
import yos.music.player.ui.pages.settings.Divider
import yos.music.player.ui.pages.settings.GroupSpacer
import yos.music.player.ui.pages.settings.GroupSpacerMedium
import yos.music.player.ui.pages.settings.ListHeader
import yos.music.player.ui.pages.settings.SelectItem
import yos.music.player.ui.pages.settings.SettingBackground
import yos.music.player.ui.pages.settings.SwitchItem
import yos.music.player.ui.theme.LyricFonts
import yos.music.player.ui.widgets.basic.RoundColumn
import yos.music.player.ui.widgets.basic.Title

@Composable
fun LyricSetting(navController: NavController) =
    SettingBackground {
        Title(title = stringResource(id = R.string.settings_performance_lyric_title),
            onBack = {
                navController.popBackStack()
            },
            content = {
                item("settings") {
                    Column(Modifier.fillMaxSize()) {
                        // GroupSpacerMedium()
                        ListHeader(content = stringResource(id = R.string.settings_performance_lyric_style))

                        RoundColumn {
                            LyricFontItem()
                            Divider()
                            SelectItem(
                                title = stringResource(id = R.string.settings_performance_lyric_style_font_weight),
                                items = listOf(
                                    "Thin",
                                    "ExtraLight",
                                    "Light",
                                    "Regular",
                                    "Medium",
                                    "SemiBold",
                                    "Bold",
                                    "ExtraBold",
                                    "Black"
                                ),
                                value = SettingsLibrary.LyricFontWeight,
                                onValueChange = {
                                    SettingsLibrary.LyricFontWeight = it
                                }
                            )
                        }
                        ListHeader(
                            content = stringResource(id = R.string.settings_performance_lyric_font_desc) +
                                // The Arabic fallback chain needs Android 10.
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                    " " + stringResource(id = R.string.settings_performance_lyric_font_arabic_desc)
                                } else ""
                        )

                        GroupSpacerMedium()

                        RoundColumn {
                            SwitchItem(
                                title = stringResource(id = R.string.settings_performance_lyric_line_balance),
                                // desc = stringResource(id = R.string.settings_performance_lyric_line_balance_desc),
                                onClick = {
                                    SettingsLibrary.LyricLineBalance =
                                        !SettingsLibrary.LyricLineBalance
                                },
                                checkedLambda = { SettingsLibrary.LyricLineBalance }
                            )
                        }
                        ListHeader(content = stringResource(id = R.string.settings_performance_lyric_line_balance_desc))

                        GroupSpacer()

                        ListHeader(content = stringResource(id = R.string.settings_performance_lyric_others))

                        RoundColumn {
                            SwitchItem(
                                title = stringResource(id = R.string.settings_performance_lyric_blur_effect),
                                // desc = stringResource(id = R.string.settings_performance_lyric_blur_effect_desc),
                                onClick = {
                                    SettingsLibrary.LyricBlurEffect =
                                        !SettingsLibrary.LyricBlurEffect
                                },
                                checkedLambda = { SettingsLibrary.LyricBlurEffect }
                            )
                        }

                        ListHeader(content = stringResource(id = R.string.settings_performance_lyric_blur_effect_desc))
                        GroupSpacer()
                    }
                }
            }
        )
    }

// Font files go through the system file picker, so no storage permission is needed. The
// picked file is copied into app storage, which keeps working if the original moves.
@Composable
private fun LyricFontItem() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                if (LyricFonts.importFont(context, uri) == null) showInvalidFont(context)
            }
        }
    }

    val system = stringResource(id = R.string.settings_performance_lyric_font_system)
    val choose = stringResource(id = R.string.settings_performance_lyric_font_choose)

    SelectItem(
        title = stringResource(id = R.string.settings_performance_lyric_font),
        items = listOf(system, choose),
        value = if (LyricFonts.hasCustomFont) SettingsLibrary.LyricFontName.ifEmpty { system } else system,
        onValueChange = {
            when (it) {
                // Font files often have no font MIME type in file managers, so accept anything
                // and let LyricFonts reject what isn't a font.
                choose -> runCatching { picker.launch(arrayOf("*/*")) }
                    .onFailure { showInvalidFont(context) }
                system -> scope.launch { LyricFonts.clearFont(context) }
            }
        }
    )
}

private fun showInvalidFont(context: Context) =
    Toast.makeText(context, R.string.settings_performance_lyric_font_invalid, Toast.LENGTH_SHORT).show()
