@file:Suppress("SameParameterValue")

package yos.music.player.data.libraries

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Parcelable
import androidx.compose.runtime.Stable
import androidx.compose.ui.util.fastMap
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.funny.data_saver.core.mutableDataSaverListStateOf
import com.google.gson.reflect.TypeToken
import com.tencent.mmkv.MMKV
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.parcelize.Parcelize
import uk.akane.libphonograph.constructor.ItemConstructor
import uk.akane.libphonograph.reader.Reader
import uk.akane.libphonograph.reader.ReaderConfiguration
import uk.akane.libphonograph.reader.ReaderResult
import yos.music.player.AppGson
import yos.music.player.code.MediaController
import yos.music.player.data.NormalSaver
import yos.music.player.data.SongListSaver

@Stable
data class Time(
    val min: String,
    val sec: String
)
@Parcelize
@Stable
data class PlayListV1(
    val mainMusicList: List<YosMediaItem>? = null,
    val playingMusicList: List<YosMediaItem>? = null,
    val nextInQueueMusicList: List<YosMediaItem>? = null,
    val historyMusicList: List<YosMediaItem>? = null,
    val musicPlaying: YosMediaItem? = null,
    val shuffleModeEnabled: Boolean = false,
    val playingMusicUris: List<String>? = null,
    val nextInQueueMusicUris: List<String>? = null,
    val historyMusicUris: List<String>? = null,
    val musicPlayingUri: String? = null,
) : Parcelable

@Parcelize
@Stable
data class PlayStatus(
    val music: YosMediaItem?,
    val position: Long,
    val shuffleModeEnabled: Boolean,
    val repeatMode: Int
) : Parcelable

@Parcelize
@Stable
data class Folder(val name: String, val path: String, val songs: List<YosMediaItem>) : Parcelable

@Parcelize
@Stable
data class YosMediaItem(
    val uri: Uri?,
    val mediaId: String?,
    val mimeType: String?,
    val title: String?,
    val writer: String?,
    val compilation: String?,
    val composer: String?,
    val artists: String?,
    val album: String?,
    val albumArtists: String?,
    val thumb: Uri?,
    val trackNumber: Int?,
    val discNumber: Int?,
    val genre: String?,
    val recordingDay: Int?,
    val recordingMonth: Int?,
    val recordingYear: Int?,
    val releaseYear: Int?,
    val artistId: Long?,
    val albumId: Long?,
    val genreId: Long?,
    val author: String?,
    val addDate: Long?,
    val duration: Long,
    val modifiedDate: Long?,
    val cdTrackNumber: Int?
    //val samplingRate: Int,
    //val bitrate: Int
) : Parcelable

@Stable
@Parcelize
data class YosStringWrapper(val value: String) : Parcelable

@Stable
object MusicLibrary {
    // yos_player_core 负责歌曲列表 V1、播放状态记录

    private const val mmkvID = "yos_player_core"
    private const val playListKey = "yos_play_list_v1"
    private const val playStatusKey = "yos_player_play_status"

    private val gson get() = AppGson.instance
    private val mmkv by lazy { MMKV.mmkvWithID(mmkvID) }

    var hideSongs by mutableDataSaverListStateOf(
        dataSaverInterface = SongListSaver,
        key = "hide_songs",
        initialValue = listOf<YosMediaItem>()
    )
        private set

    var folders by mutableDataSaverListStateOf(
        dataSaverInterface = SongListSaver,
        key = "folders",
        initialValue = listOf<Folder>()
    )
        private set

    private var hideFoldersSaver by mutableDataSaverListStateOf(
        dataSaverInterface = NormalSaver, key = "hide_folders", initialValue = listOf<YosStringWrapper>()
    )

    fun hasAudioPermission(context: Context): Boolean {
        val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }

        return ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    }

    val hideFolders: List<String>
        get() = hideFoldersSaver.map { it.value }

    private var songSaver by mutableDataSaverListStateOf(
        dataSaverInterface = SongListSaver, key = "songs", initialValue = listOf<YosMediaItem>()
    )

    // Inputs and result are published together in one write, so a reader on another thread
    // (prewarm, background sort, search) never pairs new inputs with an old result.
    private class VisibleSongs(
        val source: List<YosMediaItem>,
        val hiddenSongs: List<YosMediaItem>,
        val folders: List<Folder>,
        val hiddenFolders: List<YosStringWrapper>,
        val visible: List<YosMediaItem>,
    )

    @Volatile
    private var visibleSongsCache: VisibleSongs? = null

    val songs: List<YosMediaItem>
        get() {
            // Read each state once: these reads also make composables observe them.
            val source = songSaver
            val hiddenSongs = hideSongs
            val currentFolders = folders
            val hiddenFolders = hideFoldersSaver
            visibleSongsCache?.let {
                if (it.source === source && it.hiddenSongs === hiddenSongs &&
                    it.folders === currentFolders && it.hiddenFolders === hiddenFolders
                ) {
                    return it.visible
                }
            }

            val hiddenSongUris = hiddenSongs.mapNotNull { it.uri }.toSet()
            val hiddenFolderPaths = hiddenFolders.map { it.value }.toSet()
            val hiddenFolderSongUris = currentFolders
                .asSequence()
                .filter { it.path in hiddenFolderPaths }
                .flatMap { it.songs.asSequence() }
                .mapNotNull { it.uri }
                .toSet()

            val visibleSongs = source.filter { song ->
                song.uri !in hiddenSongUris && song.uri !in hiddenFolderSongUris
            }

            visibleSongsCache = VisibleSongs(source, hiddenSongs, currentFolders, hiddenFolders, visibleSongs)
            return visibleSongs
        }

    // Album and artist lookups used to filter every song on each call, and list screens
    // call them once per row. The index groups songs once per song list and separator setting.
    // Iteration order matches the old filter/distinct results: songs in library order.
    private class LibraryIndex(val source: List<YosMediaItem>, val separators: String) {
        val albumSongs: Map<String, List<YosMediaItem>> by lazy { groupSongsByAlbum(source) }

        val artistSongs: Map<String, List<YosMediaItem>> by lazy {
            groupSongsByArtist(source) { it.artistsList ?: defaultArtists }
        }

        // First song wins, matching songs.firstOrNull { it.uri == uri }.
        val songsByUri: Map<Uri, YosMediaItem> by lazy {
            val byUri = HashMap<Uri, YosMediaItem>(source.size * 2)
            for (song in source) {
                val uri = song.uri ?: continue
                if (!byUri.containsKey(uri)) byUri[uri] = song
            }
            byUri
        }

        val albums: List<String> by lazy { albumSongs.keys.toList() }
        val albumsByDateAdded: List<String> by lazy { rankAlbumsByDateAdded(albumSongs) }
        val artists: List<String> by lazy { artistSongs.keys.toList() }
    }

    @Volatile
    private var libraryIndex: LibraryIndex? = null

    private fun index(): LibraryIndex {
        // Both reads go through snapshot state, so composables still recompose on change.
        val current = songs
        val separators = SettingsLibrary.ArtistSplitSeparators
        libraryIndex?.let {
            if (it.source === current && it.separators == separators) return it
        }
        return LibraryIndex(current, separators).also { libraryIndex = it }
    }

    val artists: List<String>
        get() = index().artists

    val albums: List<String>
        get() = index().albums

    /** Albums newest first by MediaStore date added. See [rankAlbumsByDateAdded]. */
    val albumsByDateAdded: List<String>
        get() = index().albumsByDateAdded

    /** Pinned albums that are in the library, deduplicated and in pin order. */
    val pinnedAlbums: List<String>
        get() = presentPinnedAlbums(index().albumSongs.keys, AlbumPinLibrary.pinnedAlbums)

    /** O(1) replacement for `songs.firstOrNull { it.uri == uri }`. */
    fun songForUri(uri: Uri?): YosMediaItem? = uri?.let { index().songsByUri[it] }

    /** Resolves URIs in order, dropping ones not in the library. */
    fun songsForUris(uris: List<Uri>): List<YosMediaItem> {
        val byUri = index().songsByUri
        return uris.mapNotNull { byUri[it] }
    }

    @Stable
    object Album {
        operator fun get(albumName: String): List<YosMediaItem> =
            index().albumSongs[albumName] ?: emptyList()
    }

    @Stable
    object Artist {
        operator fun get(artistName: String): List<YosMediaItem> =
            index().artistSongs[artistName] ?: emptyList()
    }

    fun updatePlayList(playListV1: PlayListV1) {
        updateData(playListKey, playListV1)
    }

    fun loadPlayList(): PlayListV1 {
        val loadedData = loadData(playListKey) ?: PlayListV1(null, null)
        return loadedData
    }

    fun MediaItem.toYosMediaItem(): YosMediaItem {
        return YosMediaItem(
            uri = this.localConfiguration?.uri,
            mediaId = this.mediaId,
            mimeType = this.localConfiguration?.mimeType,
            title = this.title,
            writer = this.writer,
            compilation = this.compilation,
            composer = this.composer,
            artists = this.mediaMetadata.artist?.toString(),
            album = this.album,
            albumArtists = this.albumArtists,
            thumb = this.thumb,
            trackNumber = this.trackNumber,
            discNumber = this.discNumber,
            genre = this.genre,
            recordingDay = this.recordingDay,
            recordingMonth = this.recordingMonth,
            recordingYear = this.recordingYear,
            releaseYear = this.releaseYear,
            artistId = this.artistId,
            albumId = this.albumId,
            genreId = this.genreId,
            author = this.author,
            addDate = this.addDate,
            duration = this.duration,
            modifiedDate = this.modifiedDate,
            cdTrackNumber = this.cdTrackNumber
            //samplingRate = this.samplingRate,
            //bitrate = this.bitrate
        )
    }

    fun YosMediaItem.toMediaItem(): MediaItem {
        return MediaItem.Builder()
            .setUri(this.uri)
            .setMediaId(this.mediaId!!)
            .setMimeType(this.mimeType)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(this.title)
                    .setWriter(this.writer)
                    .setCompilation(this.compilation)
                    .setComposer(this.composer)
                    .setArtist(this.artists)
                    .setAlbumTitle(this.album)
                    .setAlbumArtist(this.albumArtists)
                    .setArtworkUri(this.thumb)
                    .setTrackNumber(this.trackNumber)
                    .setDiscNumber(this.discNumber)
                    .setGenre(this.genre)
                    .setRecordingDay(this.recordingDay)
                    .setRecordingMonth(this.recordingMonth)
                    .setRecordingYear(this.recordingYear)
                    .setReleaseYear(this.releaseYear)
                    .setExtras(
                        SongExtras.bundle(
                            artistId = artistId,
                            albumId = albumId,
                            genreId = genreId,
                            author = author,
                            addDate = addDate,
                            duration = duration,
                            modifiedDate = modifiedDate,
                            cdTrackNumber = cdTrackNumber,
                        )
                    )
                    .build()
            )
            .build()
    }

    fun updatePlayStatus(playStatus: PlayStatus) {
        updateData(playStatusKey, playStatus)
    }

    fun loadPlayStatus(): PlayStatus {
        return loadData(playStatusKey) ?: PlayStatus(null, 0L, false, 0)
    }

    private inline fun <reified T> updateData(key: String, value: T) {
        val json = gson.toJson(value)
        mmkv.encode(key, json)
    }

    private inline fun <reified T> loadData(key: String): T? {
        val json = mmkv.decodeString(key)
        return json?.let {
            val type = object : TypeToken<T>() {}.type
            gson.fromJson(it, type)
        }
    }

    fun hideFolder(folder: Folder) {
        updateFolderVisibility(folder, hide = true)
    }

    fun unHideFolder(folder: Folder) {
        updateFolderVisibility(folder, hide = false)
    }

    fun hideSong(song: YosMediaItem) {
        hideSongs = hideSongs + song
    }

    fun unHideSong(song: YosMediaItem) {
        hideSongs = hideSongs - song
    }

    private fun updateFolderVisibility(folder: Folder, hide: Boolean) {
        if (hide) {
            if (folders.any { it.path == folder.path }) {
                hideFoldersSaver = hideFoldersSaver.plus(YosStringWrapper(folder.path))
            }
        } else {
            if (hideFolders.any { it == folder.path }) {
                hideFoldersSaver = hideFoldersSaver.minus(YosStringWrapper(folder.path))
            }
        }
    }

    private val readerConfiguration = ReaderConfiguration(
        ItemConstructor { uri, mediaId, mimeType, title, writer, compilation,
                          composer, artist, albumTitle, albumArtist, artworkUri,
                          cdTrackNumber, trackNumber, discNumber, genre,
                          recordingDay, recordingMonth, recordingYear, releaseYear,
                          artistId, albumId, genreId, author, addDate,
                          duration, modifiedDate ->
            //val audioProperties = getAudioProperties(uri.path!!)
            return@ItemConstructor MediaItem
                .Builder()
                .setUri(uri)
                .setMediaId(mediaId.toString())
                .setMimeType(mimeType)
                .setMediaMetadata(
                    MediaMetadata
                        .Builder()
                        .setIsBrowsable(false)
                        .setIsPlayable(true)
                        .setTitle(title)
                        .setWriter(writer)
                        .setCompilation(compilation)
                        .setComposer(composer)
                        .setArtist(artist)
                        .setAlbumTitle(albumTitle)
                        .setAlbumArtist(albumArtist)
                        .setArtworkUri(artworkUri)
                        .setTrackNumber(trackNumber)
                        .setDiscNumber(discNumber)
                        .setGenre(genre)
                        .setRecordingDay(recordingDay)
                        .setRecordingMonth(recordingMonth)
                        .setRecordingYear(recordingYear)
                        .setReleaseYear(releaseYear)
                        .setExtras(
                            SongExtras.bundle(
                                artistId = artistId,
                                albumId = albumId,
                                genreId = genreId,
                                author = author,
                                addDate = addDate,
                                duration = duration,
                                modifiedDate = modifiedDate,
                                cdTrackNumber = cdTrackNumber?.toIntOrNull(),
                            )
                        )
                        .build(),
                ).build()
        },
        shouldFetchPlaylist = true,
        shouldIncludeExtraFormat = true
    )

    suspend fun scanMedia(context: Context): ReaderResult<MediaItem>? {
        return withContext(Dispatchers.IO) {
            if (!hasAudioPermission(context)) {
                return@withContext null
            }

            val result = Reader.readFromMediaStore(
                context,
                readerConfiguration
            )

            // 有层级结构的result.folderStructure.folderList[""].folderList
            // val folderList = result.folderStructure.folderList

            val convertedSongs = result.songList.fastMap {
                it.toYosMediaItem()
            }
            val songsByUri = convertedSongs.associateBy { it.uri }

            songSaver = convertedSongs

            result.shallowFolder.folderList.map {
                val name = it.key
                val path = it.value.songList.first().uri?.path?.substringBeforeLast("/")?:""
                val songs = it.value.songList.fastMap { thisSong ->
                    songsByUri[thisSong.uri] ?: thisSong.toYosMediaItem()
                }
                Folder(name, path, songs)
            }.let {
                folders = it
            }

            val playList = PlayListV1(
                playingMusicUris = MediaController.playingMusicList.value.orEmpty().mapNotNull { it.uri?.toString() },
                nextInQueueMusicUris = MediaController.nextInQueueMusicList.value.mapNotNull { it.uri?.toString() },
                historyMusicUris = MediaController.historyMusicList.value.mapNotNull { it.uri?.toString() },
                musicPlayingUri = MediaController.musicPlaying.value?.uri?.toString(),
                shuffleModeEnabled = MediaController.queueShuffleEnabled.value,
            )
            // Same writer as saveQueueState, so a queue save queued earlier can't land after this.
            MediaController.persist { updatePlayList(playList) }

            result
        }
    }
}

/** Songs per album name, keys and values in library order. */
internal fun groupSongsByAlbum(songs: List<YosMediaItem>): Map<String, List<YosMediaItem>> {
    val grouped = LinkedHashMap<String, MutableList<YosMediaItem>>()
    for (song in songs) {
        grouped.getOrPut(song.album ?: defaultAlbum) { ArrayList() }.add(song)
    }
    return grouped
}

/**
 * Songs per artist, keys in first-appearance order and each song listed once per artist,
 * matching `songs.flatMap(artistsOf).distinct()` and `songs.filter { artistsOf(it).contains(name) }`.
 */
internal fun groupSongsByArtist(
    songs: List<YosMediaItem>,
    artistsOf: (YosMediaItem) -> List<String>,
): Map<String, List<YosMediaItem>> {
    val grouped = LinkedHashMap<String, MutableList<YosMediaItem>>()
    for (song in songs) {
        for (artist in artistsOf(song).distinct()) {
            grouped.getOrPut(artist) { ArrayList() }.add(song)
        }
    }
    return grouped
}
