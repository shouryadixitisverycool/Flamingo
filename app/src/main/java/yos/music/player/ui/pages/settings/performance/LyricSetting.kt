package yos.music.player.ui.pages.settings.performance

import android.content.Context
import android.net.Uri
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
                            LyricFontItems()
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
                                if (LyricFonts.supportsArabicFallback) "" else
                                    "\n" + stringResource(id = R.string.settings_performance_lyric_arabic_font_unsupported)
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
private fun LyricFontItems() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    fun pick(slot: LyricFonts.Slot): (Uri?) -> Unit = { uri ->
        if (uri != null) {
            scope.launch {
                val name = LyricFonts.importFont(context, uri, slot)
                if (name == null) showInvalidFont(context)
            }
        }
    }

    val primaryPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
        pick(LyricFonts.Slot.Primary)
    )
    val arabicPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
        pick(LyricFonts.Slot.Arabic)
    )

    val system = stringResource(id = R.string.settings_performance_lyric_font_system)
    val choose = stringResource(id = R.string.settings_performance_lyric_font_choose)
    // Font files often have no font MIME type in file managers, so accept anything and let
    // LyricFonts reject what isn't a font.
    val mimeTypes = arrayOf("*/*")

    SelectItem(
        title = stringResource(id = R.string.settings_performance_lyric_font),
        items = listOf(system, choose),
        value = if (LyricFonts.hasCustomFont(LyricFonts.Slot.Primary)) {
            SettingsLibrary.LyricFontName.ifEmpty { system }
        } else {
            system
        },
        onValueChange = {
            when (it) {
                choose -> runCatching { primaryPicker.launch(mimeTypes) }
                    .onFailure { showInvalidFont(context) }
                system -> scope.launch {
                    LyricFonts.clearFont(context, LyricFonts.Slot.Primary)
                }
            }
        }
    )

    Divider()

    val builtin = "Noto Sans Arabic"
    SelectItem(
        enabled = LyricFonts.supportsArabicFallback,
        title = stringResource(id = R.string.settings_performance_lyric_arabic_font),
        items = listOf(builtin, system, choose),
        value = if (!LyricFonts.supportsArabicFallback) {
            system
        } else when (SettingsLibrary.LyricArabicFont) {
            LyricFonts.ARABIC_SYSTEM -> system
            LyricFonts.ARABIC_CUSTOM -> if (LyricFonts.hasCustomFont(LyricFonts.Slot.Arabic)) {
                SettingsLibrary.LyricArabicFontName.ifEmpty { system }
            } else {
                system
            }
            else -> builtin
        },
        onValueChange = {
            when (it) {
                choose -> runCatching { arabicPicker.launch(mimeTypes) }
                    .onFailure { showInvalidFont(context) }
                builtin, system -> scope.launch {
                    val mode =
                        if (it == builtin) LyricFonts.ARABIC_BUILTIN else LyricFonts.ARABIC_SYSTEM
                    LyricFonts.clearFont(context, LyricFonts.Slot.Arabic, arabicMode = mode)
                }
            }
        }
    )
}

private fun showInvalidFont(context: Context) =
    Toast.makeText(context, R.string.settings_performance_lyric_font_invalid, Toast.LENGTH_SHORT).show()
