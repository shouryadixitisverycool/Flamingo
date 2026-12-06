package yos.music.player.data.libraries

import androidx.compose.runtime.Stable
import com.funny.data_saver.core.mutableDataSaverListStateOf
import com.funny.data_saver.core.mutableDataSaverStateOf
import yos.music.player.data.SettingsSaver

@Stable
object SettingsLibrary {

    /**
     * Audio Output Mode (1: Normal, 2: Bit-Perfect Native, 3: Bit-Perfect Direct USB)
     */
    @Stable
    var AudioOutputMode by mutableDataSaverStateOf(
        dataSaverInterface = SettingsSaver,
        key = "settings_audio_output_mode",
        initialValue = 1
    )

    @Stable
    private var followedArtistsSaver by mutableDataSaverListStateOf(
        dataSaverInterface = SettingsSaver,
        key = "settings_library_followed_artists",
        initialValue = listOf<YosStringWrapper>()
    )

    val FollowedArtists: List<String>
        get() = followedArtistsSaver.map { it.value }

    fun isArtistFollowed(artistName: String): Boolean
    {
        return FollowedArtists.contains(artistName)
    }

    fun followArtist(artistName: String)
    {
        if (!isArtistFollowed(artistName)) {
            followedArtistsSaver = followedArtistsSaver + YosStringWrapper(artistName)
        }
    }

    fun unfollowArtist(artistName: String)
    {
        followedArtistsSaver = followedArtistsSaver - YosStringWrapper(artistName)
    }

    fun toggleArtistFollowed(artistName: String)
    {
        if (isArtistFollowed(artistName)) {
            unfollowArtist(artistName)
        } else {
            followArtist(artistName)
        }
    }

    /**
     * 是否显示音量条
     */
    @Stable
    var NowPlayingShowVolumeBar by mutableDataSaverStateOf(
        dataSaverInterface = SettingsSaver,
        key = "settings_performance_ui_nowplaying_show_volume_bar",
        initialValue = true
    )

    /**
     * 应用主题
     */
    @Stable
    var CustomTheme by mutableDataSaverStateOf(
        dataSaverInterface = SettingsSaver,
        key = "settings_performance_ui_theme",
        initialValue = "Auto"
    )

    /**
     * 是否已设置过屏幕圆角大小
     */
    @Stable
    var ScreenCornerSet by mutableDataSaverStateOf(
        dataSaverInterface = SettingsSaver,
        key = "settings_performance_ui_corner_set",
        initialValue = false
    )

    /**
     * 屏幕圆角大小
     */
    @Stable
    var ScreenCorner by mutableDataSaverStateOf(
        dataSaverInterface = SettingsSaver,
        key = "settings_performance_ui_corner",
        initialValue = "30"
    )

    /**
     * 歌曲排序
     */
    @Stable
    var SongSort by mutableDataSaverStateOf(
        dataSaverInterface = SettingsSaver,
        key = "yos_player_song_sort",
        initialValue = SongSortEnum.MUSIC_TITLE.ordinal
    )

    @Stable
    enum class SongSortEnum {
        MUSIC_TITLE, MUSIC_DURATION, ARTIST_NAME, MODIFIED_DATE
    }

    /**
     * 启用降序
     */
    @Stable
    var EnableDescending by mutableDataSaverStateOf(
        dataSaverInterface = SettingsSaver,
        key = "yos_player_enable_descending",
        initialValue = false
    )

    /**
     * 歌词界面 - 翻译
     */
    @Stable
    var NowPlayingTranslation by mutableDataSaverStateOf(
        dataSaverInterface = SettingsSaver,
        key = "now_playing_translation",
        initialValue = true
    )

    /**
     * 每次启动时刷新媒体库
     */
    @Stable
    var RefreshEveryTime by mutableDataSaverStateOf(
        dataSaverInterface = SettingsSaver,
        key = "settings_library_refresh_everytime",
        initialValue = false
    )

    @Stable
    var AnimatedAlbumCovers by mutableDataSaverStateOf(
        dataSaverInterface = SettingsSaver,
        key = "settings_library_animated_album_covers",
        initialValue = false
    )

    @Stable
    var AnimatedAlbumCoverBlacklist by mutableDataSaverStateOf(
        dataSaverInterface = SettingsSaver,
        key = "settings_library_animated_album_cover_blacklist",
        initialValue = ""
    )

    @Stable
    var AnimatedAlbumCoversUseApi by mutableDataSaverStateOf(
        dataSaverInterface = SettingsSaver,
        key = "settings_library_animated_album_covers_use_api",
        initialValue = false
    )

    @Stable
    var AnimatedAlbumCoverQuality by mutableDataSaverStateOf(
        dataSaverInterface = SettingsSaver,
        key = "settings_library_animated_album_cover_quality",
        initialValue = "medium"
    )

    @Stable
    var AnimatedAlbumCoverCacheLimitMb by mutableDataSaverStateOf(
        dataSaverInterface = SettingsSaver,
        key = "settings_library_animated_album_cover_cache_limit_mb",
        initialValue = 150
    )

    fun isAnimatedAlbumCoverBlacklisted(albumName: String): Boolean
    {
        val normalizedAlbumName = albumName.trim()
        if (normalizedAlbumName.isEmpty()) {return false}

        return AnimatedAlbumCoverBlacklist
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .any { it.equals(normalizedAlbumName, ignoreCase = true) }
    }

    @Stable
    var ArtistSplitSeparators by mutableDataSaverStateOf(
        dataSaverInterface = SettingsSaver,
        key = "settings_library_artist_split_separators",
        initialValue = ","
    )

    /**
     * 歌词字体字重
     */
    @Stable
    var LyricFontWeight by mutableDataSaverStateOf(
        dataSaverInterface = SettingsSaver,
        key = "settings_performance_lyric_font_weight",
        initialValue = "ExtraBold"
    )

    /**
     * Display name of the font file picked for lyrics, or "" for the system font.
     * The file itself lives in [yos.music.player.ui.theme.LyricFonts].
     */
    @Stable
    var LyricFontName by mutableDataSaverStateOf(
        dataSaverInterface = SettingsSaver,
        key = "settings_performance_lyric_font_name",
        initialValue = ""
    )

    /**
     * 歌词平衡行模式
     */
    @Stable
    var LyricLineBalance by mutableDataSaverStateOf(
        dataSaverInterface = SettingsSaver,
        key = "settings_performance_lyric_line_balance",
        initialValue = false
    )

    /**
     * 歌词模糊效果
     */
    @Stable
    var LyricBlurEffect by mutableDataSaverStateOf(
        dataSaverInterface = SettingsSaver,
        key = "settings_performance_lyric_blur_effect",
        initialValue = false
    )

    /**
     * 播放界面背景动态效果
     */
    @Stable
    var NowplayingBackgroundEffect by mutableDataSaverStateOf(
        dataSaverInterface = SettingsSaver,
        key = "settings_performance_ui_nowplaying_background_effect",
        initialValue = false
    )

    /**
     * 界面工具栏模糊效果
     */
    @Stable
    var BarBlurEffect by mutableDataSaverStateOf(
        dataSaverInterface = SettingsSaver,
        key = "settings_performance_ui_blur_effect",
        initialValue = false
    )

    /**
     * 媒体通知-额外的媒体图标
     */
    @Stable
    var NotificationEnableIcon by mutableDataSaverStateOf(
        dataSaverInterface = SettingsSaver,
        key = "settings_performance_notification_enable_icon",
        initialValue = true
    )

    /**
     * 媒体通知-小一号图标
     */
    @Stable
    var NotificationSmallerIcon by mutableDataSaverStateOf(
        dataSaverInterface = SettingsSaver,
        key = "settings_performance_notification_smaller_icon",
        initialValue = false
    )

    /**
     * 渐入渐出播放
     */
    @Stable
    var FadePlay by mutableDataSaverStateOf(
        dataSaverInterface = SettingsSaver,
        key = "settings_audio_fade_in_out",
        initialValue = true
    )

    /**
     * 播放历史
     */
    @Stable
    var ListenHistory by mutableDataSaverStateOf(
        dataSaverInterface = SettingsSaver,
        key = "settings_play_history",
        initialValue = true
    )

    /**
     * 聆听统计 - 上次选择的时间段
     */
    @Stable
    var StatsSelectedPeriod by mutableDataSaverStateOf(
        dataSaverInterface = SettingsSaver,
        key = "settings_stats_selected_period",
        initialValue = 0
    )

    /**
     * 状态栏歌词
     */
    @Stable
    var StatusBarLyricEnabled by mutableDataSaverStateOf(
        dataSaverInterface = SettingsSaver,
        key = "statusBarLyricEnabled",
        initialValue = false
    )

    /**
     * 状态栏歌词 Hook 状态
     */
    @Stable
    var StatusBarLyricHooked by mutableDataSaverStateOf(
        dataSaverInterface = SettingsSaver,
        key = "statusBarLyricHooked",
        initialValue = false
    )

    /**
     * ExoPlayer行为 - 音频属性
     */
    @Stable
    var AudioAttributes by mutableDataSaverStateOf(
        dataSaverInterface = SettingsSaver,
        key = "settings_audio_exoplayer_audio_attributes",
        initialValue = true
    )

    /**
     * ExoPlayer解码 - 编解码器
     */
    @Stable
    var Codec by mutableDataSaverStateOf(
        dataSaverInterface = SettingsSaver,
        key = "settings_audio_exoplayer_codec",
        initialValue = "Auto"
    )

    /**
     * ExoPlayer解码 - 硬件音频轨道播放参数
     */
    @Stable
    var HardwareAudioTrackPlayBackParams by mutableDataSaverStateOf(
        dataSaverInterface = SettingsSaver,
        key = "settings_audio_exoplayer_hardware_audio_track_playback_params",
        initialValue = false
    )

    /**
     * ExoPlayer解码 - 音频浮点输出
     */
    @Stable
    var AudioFloatOutput by mutableDataSaverStateOf(
        dataSaverInterface = SettingsSaver,
        key = "settings_audio_exoplayer_audio_float_output",
        initialValue = false
    )

    /**
     * 排除一分钟以内的歌曲
     */
    @Stable
    var EnableExcludeSongsUnderOneMinute by mutableDataSaverStateOf(
        dataSaverInterface = SettingsSaver,
        key = "settings_library_enable_exclude_songs_under_one_minute",
        initialValue = true
    )

    /**
     * Sleep timer fade-out duration in milliseconds (PRD §5.6.4 FR-ST-9).
     *
     * Accepted UI values: 0 (no fade) / 5000 / 10000 / 30000.
     * Default: 5000 ms (5-second fade) — matches the "polished" expectation
     * for bedtime use without being so long the user wonders if the timer
     * fired.
     */
    @Stable
    var SleepTimerFadeDurationMs by mutableDataSaverStateOf(
        dataSaverInterface = SettingsSaver,
        key = "settings_sleep_timer_fade_duration_ms",
        initialValue = 5000L,
    )

    /**
     * Crossfade length between consecutive tracks, in milliseconds. 0 turns
     * crossfade off. The settings page offers the values in
     * [yos.music.player.code.utils.player.CrossfadePolicy.DURATION_OPTIONS_MS].
     */
    @Stable
    var CrossfadeDurationMs by mutableDataSaverStateOf(
        dataSaverInterface = SettingsSaver,
        key = "settings_audio_crossfade_duration_ms",
        initialValue = 0L,
    )

    /**
     * When on, the next track of the same album, in album order, follows the
     * current one without a crossfade, so albums mastered for gapless playback
     * stay gapless.
     */
    @Stable
    var CrossfadeKeepAlbumsGapless by mutableDataSaverStateOf(
        dataSaverInterface = SettingsSaver,
        key = "settings_audio_crossfade_album_gapless",
        initialValue = true,
    )
}
