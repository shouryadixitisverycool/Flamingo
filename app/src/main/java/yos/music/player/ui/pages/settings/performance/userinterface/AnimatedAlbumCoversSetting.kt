package yos.music.player.ui.pages.settings.performance.userinterface

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.navigation.NavController
import kotlinx.coroutines.launch
import yos.music.player.R
import yos.music.player.code.AnimatedArtworkLibrary
import yos.music.player.code.AnimatedArtworkQuality
import yos.music.player.code.utils.others.Vibrator
import yos.music.player.data.libraries.SettingsLibrary
import yos.music.player.ui.UI
import yos.music.player.ui.pages.settings.Divider
import yos.music.player.ui.pages.settings.GroupSpacer
import yos.music.player.ui.pages.settings.GroupSpacerMedium
import yos.music.player.ui.pages.settings.LabelItem
import yos.music.player.ui.pages.settings.ListHeader
import yos.music.player.ui.pages.settings.SelectItem
import yos.music.player.ui.pages.settings.SettingBackground
import yos.music.player.ui.pages.settings.SliderItem
import yos.music.player.ui.pages.settings.SwitchItem
import yos.music.player.ui.toUI
import yos.music.player.ui.widgets.basic.RoundColumn
import yos.music.player.ui.widgets.basic.Title
import kotlin.math.roundToInt

@Composable
fun AnimatedAlbumCoversSetting(navController: NavController) =
    SettingBackground {
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val videoPermissionLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) {}
        val animatedAlbumCoverCacheDeleteArmed = remember("AnimatedAlbumCoversSetting_animatedAlbumCoverCacheDeleteArmed") {
            mutableStateOf(false)
        }
        val animatedAlbumCoverCacheSizeBytes = remember("AnimatedAlbumCoversSetting_animatedAlbumCoverCacheSizeBytes") {
            mutableLongStateOf(0L)
        }

        // Slider position while dragging. Only persisted (and the cache trimmed) when the drag ends.
        val animatedAlbumCoverCacheLimitDraft = remember("AnimatedAlbumCoversSetting_animatedAlbumCoverCacheLimitDraft") {
            mutableFloatStateOf(
                SettingsLibrary.AnimatedAlbumCoverCacheLimitMb
                    .coerceIn(AnimatedArtworkLibrary.CacheLimitMinMb, AnimatedArtworkLibrary.CacheLimitMaxMb)
                    .toFloat()
            )
        }
        val animatedAlbumCoverCacheLimitLastStep = remember("AnimatedAlbumCoversSetting_animatedAlbumCoverCacheLimitLastStep") {
            mutableIntStateOf(snapAnimatedAlbumCoverCacheLimit(animatedAlbumCoverCacheLimitDraft.floatValue))
        }

        LaunchedEffect(Unit)
        {
            animatedAlbumCoverCacheSizeBytes.longValue = AnimatedArtworkLibrary.cachedArtworkFilesSizeBytes(context)
        }

        Title(title = stringResource(id = R.string.settings_library_animated_album_covers),
            onBack = {
                navController.popBackStack()
            },
            content = {
                item("settings") {
                    Column(Modifier.fillMaxSize()) {
                        RoundColumn {
                            SwitchItem(
                                title = stringResource(id = R.string.settings_library_animated_album_covers),
                                onClick = {
                                    SettingsLibrary.AnimatedAlbumCovers =
                                        !SettingsLibrary.AnimatedAlbumCovers
                                    if (
                                        SettingsLibrary.AnimatedAlbumCovers &&
                                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                        ContextCompat.checkSelfPermission(
                                            context,
                                            Manifest.permission.READ_MEDIA_VIDEO
                                        ) != PackageManager.PERMISSION_GRANTED
                                    )
                                    {
                                        videoPermissionLauncher.launch(Manifest.permission.READ_MEDIA_VIDEO)
                                    }
                                },
                                checkedLambda = { SettingsLibrary.AnimatedAlbumCovers }
                            )

                            Divider()

                            LabelItem(
                                title = stringResource(id = R.string.settings_library_animated_album_cover_blacklist),
                            ) {
                                navController.toUI(UI.Settings.AnimatedAlbumCoverBlacklist)
                            }

                        }
                        ListHeader(content = stringResource(id = R.string.settings_library_animated_album_covers_desc))

                        GroupSpacerMedium()

                        val qualityLabels = AnimatedArtworkQuality.entries.associateWith {
                            animatedAlbumCoverQualityLabel(it)
                        }
                        val apiEnabled = SettingsLibrary.AnimatedAlbumCoversUseApi

                        RoundColumn {
                            SwitchItem(
                                title = stringResource(id = R.string.settings_library_animated_album_covers_use_api),
                                onClick = {
                                    SettingsLibrary.AnimatedAlbumCoversUseApi =
                                        !SettingsLibrary.AnimatedAlbumCoversUseApi
                                },
                                checkedLambda = { SettingsLibrary.AnimatedAlbumCoversUseApi }
                            )

                            Divider()

                            SelectItem(
                                enabled = apiEnabled,
                                title = stringResource(id = R.string.settings_library_animated_album_cover_quality),
                                items = qualityLabels.values.toList(),
                                value = qualityLabels.getValue(
                                    AnimatedArtworkQuality.fromKey(SettingsLibrary.AnimatedAlbumCoverQuality)
                                ),
                                onValueChange = { label ->
                                    val quality = qualityLabels.entries.firstOrNull { it.value == label }?.key
                                        ?: return@SelectItem
                                    SettingsLibrary.AnimatedAlbumCoverQuality = quality.key
                                }
                            )

                            Divider()

                            val cacheLimitStep = snapAnimatedAlbumCoverCacheLimit(animatedAlbumCoverCacheLimitDraft.floatValue)
                            SliderItem(
                                enabled = apiEnabled,
                                title = stringResource(id = R.string.settings_library_animated_album_cover_cache_limit),
                                valueLabel = if (cacheLimitStep <= 0)
                                {
                                    stringResource(id = R.string.settings_library_animated_album_cover_cache_limit_stream_only)
                                }
                                else
                                {
                                    stringResource(id = R.string.settings_library_animated_album_cover_cache_limit_value, cacheLimitStep)
                                },
                                value = animatedAlbumCoverCacheLimitDraft.floatValue,
                                valueRange = AnimatedArtworkLibrary.CacheLimitMinMb.toFloat()..AnimatedArtworkLibrary.CacheLimitMaxMb.toFloat(),
                                onValueChange = { newValue ->
                                    animatedAlbumCoverCacheLimitDraft.floatValue = newValue
                                    val step = snapAnimatedAlbumCoverCacheLimit(newValue)
                                    if (step != animatedAlbumCoverCacheLimitLastStep.intValue)
                                    {
                                        animatedAlbumCoverCacheLimitLastStep.intValue = step
                                        Vibrator.click(context)
                                    }
                                },
                                onValueChangeFinished = {
                                    val limitMb = snapAnimatedAlbumCoverCacheLimit(animatedAlbumCoverCacheLimitDraft.floatValue)
                                    animatedAlbumCoverCacheLimitDraft.floatValue = limitMb.toFloat()
                                    animatedAlbumCoverCacheLimitLastStep.intValue = limitMb
                                    if (limitMb == SettingsLibrary.AnimatedAlbumCoverCacheLimitMb) {return@SliderItem}

                                    SettingsLibrary.AnimatedAlbumCoverCacheLimitMb = limitMb
                                    val appContext = context.applicationContext
                                    scope.launch {
                                        AnimatedArtworkLibrary.trimCacheToLimit(appContext, limitMb)
                                        animatedAlbumCoverCacheSizeBytes.longValue =
                                            AnimatedArtworkLibrary.cachedArtworkFilesSizeBytes(appContext)
                                    }
                                }
                            )
                        }
                        ListHeader(content = stringResource(id = R.string.settings_library_animated_album_covers_api_desc))

                        GroupSpacerMedium()

                        RoundColumn {
                            LabelItem(
                                title = stringResource(
                                    id = R.string.settings_library_animated_album_cover_cache_clear,
                                    formatAnimatedAlbumCoverCacheSize(animatedAlbumCoverCacheSizeBytes.longValue)
                                ),
                                superLink = true,
                            ) {
                                if (!animatedAlbumCoverCacheDeleteArmed.value)
                                {
                                    animatedAlbumCoverCacheDeleteArmed.value = true
                                    Toast.makeText(
                                        context,
                                        R.string.settings_library_animated_album_cover_cache_clear_confirm,
                                        Toast.LENGTH_SHORT
                                    ).show()
                                    return@LabelItem
                                }

                                animatedAlbumCoverCacheDeleteArmed.value = false
                                scope.launch {
                                    val deletedCount = AnimatedArtworkLibrary.deleteCachedArtworkFiles(context)
                                    animatedAlbumCoverCacheSizeBytes.longValue = AnimatedArtworkLibrary.cachedArtworkFilesSizeBytes(context)
                                    Toast.makeText(
                                        context,
                                        context.getString(
                                            R.string.settings_library_animated_album_cover_cache_clear_done,
                                            deletedCount
                                        ),
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                        }

                        GroupSpacer()
                    }
                }
            }
        )
    }

@Composable
private fun animatedAlbumCoverQualityLabel(quality: AnimatedArtworkQuality): String =
    stringResource(
        id = when (quality)
        {
            AnimatedArtworkQuality.LOW -> R.string.settings_library_animated_album_cover_quality_low
            AnimatedArtworkQuality.MEDIUM -> R.string.settings_library_animated_album_cover_quality_medium
            AnimatedArtworkQuality.HIGH -> R.string.settings_library_animated_album_cover_quality_high
        },
        quality.maxDimension
    )

private fun snapAnimatedAlbumCoverCacheLimit(value: Float): Int
{
    val step = AnimatedArtworkLibrary.CacheLimitStepMb
    return ((value / step).roundToInt() * step)
        .coerceIn(AnimatedArtworkLibrary.CacheLimitMinMb, AnimatedArtworkLibrary.CacheLimitMaxMb)
}

private fun formatAnimatedAlbumCoverCacheSize(sizeBytes: Long): String
{
    if (sizeBytes <= 0L) {return "0Mb"}

    return "${(sizeBytes + 1024L * 1024L - 1L) / (1024L * 1024L)}Mb"
}
