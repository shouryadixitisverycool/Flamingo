package yos.music.player

import android.app.Application
import android.net.Uri
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.funny.data_saver.core.DataSaverConverter.registerTypeConverters
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.TypeAdapter
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import com.google.gson.stream.JsonWriter
import com.tencent.mmkv.MMKV
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import yos.music.player.data.libraries.FavPlayListLibrary
import yos.music.player.data.libraries.Folder
import yos.music.player.data.libraries.MusicLibrary
import yos.music.player.data.libraries.PlayList
import yos.music.player.data.libraries.PlayListLibrary
import yos.music.player.data.libraries.SettingsLibrary
import yos.music.player.data.libraries.YosMediaItem
import yos.music.player.data.libraries.YosStringWrapper
import kotlin.system.exitProcess

object AppGson {
    internal fun create(uriParser: (String) -> Uri? = { Uri.parse(it) }): Gson {
        val mediaItemAdapter = YosMediaItemTypeAdapter(uriParser)
        return GsonBuilder()
            .registerTypeAdapter(Uri::class.java, UriTypeAdapter(uriParser))
            .registerTypeAdapter(YosMediaItem::class.java, mediaItemAdapter)
            .registerTypeAdapter(Folder::class.java, FolderTypeAdapter(mediaItemAdapter))
            .registerTypeAdapter(PlayList::class.java, PlayListTypeAdapter(uriParser))
            .registerTypeAdapter(YosStringWrapper::class.java, YosStringWrapperTypeAdapter())
            .create()
    }

    val instance: Gson by lazy { create() }
}

class YosBasicApplication : Application(), ImageLoaderFactory {
    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.25)
                    .strongReferencesEnabled(true)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache"))
                    .maxSizePercent(0.03)
                    .build()
            }
            .allowRgb565(true)
            .crossfade(false)
            .respectCacheHeaders(false)
            .build()
    }

    override fun onCreate() {

        Thread.setDefaultUncaughtExceptionHandler { _, e ->
            e.printStackTrace()
            CrashActivity.startActivity(this, e.stackTraceToString())
            android.os.Process.killProcess(android.os.Process.myPid())
            exitProcess(1)
        }

        // 初始化 MMKV
        MMKV.initialize(this)

        registerTypeConverters(
            save = { bean -> AppGson.instance.toJson(bean) },
            restore = { str -> AppGson.instance.fromJson(str, Folder::class.java) }
        )

        registerTypeConverters(
            save = { bean -> AppGson.instance.toJson(bean) },
            restore = { str -> AppGson.instance.fromJson(str, PlayList::class.java) }
        )

        registerTypeConverters(
            save = { bean -> AppGson.instance.toJson(bean) },
            restore = { str -> AppGson.instance.fromJson(str, IntArray::class.java) }
        )

        registerTypeConverters(
            save = { bean -> AppGson.instance.toJson(bean) },
            restore = { str -> AppGson.instance.fromJson(str, YosMediaItem::class.java) }
        )

        registerTypeConverters(
            save = { bean -> AppGson.instance.toJson(bean) },
            restore = { str -> AppGson.instance.fromJson(str, YosStringWrapper::class.java) }
        )

        super.onCreate()

        prewarmLibraries()
    }

    private fun prewarmLibraries() {
        Thread({
            runCatching { SettingsLibrary.ArtistSplitSeparators }
            runCatching { MusicLibrary.songs }
            runCatching { FavPlayListLibrary.favPlayList }
            runCatching { PlayListLibrary.playList }
        }, "flamingo-prewarm").start()
    }
}


class UriTypeAdapter(
    private val uriParser: (String) -> Uri? = { Uri.parse(it) }
) : TypeAdapter<Uri>() {
    override fun write(out: JsonWriter, value: Uri?) {
        if (value == null) {
            out.nullValue()
        } else {
            out.value(value.toString())
        }
    }

    override fun read(`in`: JsonReader): Uri? {
        if (`in`.peek() == JsonToken.NULL) {
            `in`.nextNull()
            return null
        }
        return uriParser(`in`.nextString())
    }
}

class YosStringWrapperTypeAdapter : TypeAdapter<YosStringWrapper>() {
    override fun write(out: JsonWriter, value: YosStringWrapper?) {
        if (value == null) {
            out.nullValue()
            return
        }
        out.beginObject()
        out.name("value").value(value.value)
        out.endObject()
    }

    override fun read(`in`: JsonReader): YosStringWrapper? {
        if (`in`.peek() == JsonToken.NULL) {
            `in`.nextNull()
            return null
        }
        var value = ""
        `in`.beginObject()
        while (`in`.hasNext()) {
            when (`in`.nextName()) {
                "value" -> value = if (`in`.peek() == JsonToken.NULL) { `in`.nextNull(); "" } else `in`.nextString()
                else -> `in`.skipValue()
            }
        }
        `in`.endObject()
        return YosStringWrapper(value)
    }
}

class YosMediaItemTypeAdapter(
    private val uriParser: (String) -> Uri? = { Uri.parse(it) }
) : TypeAdapter<YosMediaItem>() {
    private fun writeStringIfNotNull(out: JsonWriter, name: String, value: String?) {
        if (value != null) {
            out.name(name).value(value)
        }
    }

    private fun writeIntIfNotNull(out: JsonWriter, name: String, value: Int?) {
        if (value != null) {
            out.name(name).value(value)
        }
    }

    private fun writeLongIfNotNull(out: JsonWriter, name: String, value: Long?) {
        if (value != null) {
            out.name(name).value(value)
        }
    }

    private fun readNullableString(`in`: JsonReader): String? {
        return if (`in`.peek() == JsonToken.NULL) {
            `in`.nextNull()
            null
        } else {
            `in`.nextString()
        }
    }

    private fun readNullableInt(`in`: JsonReader): Int? {
        return if (`in`.peek() == JsonToken.NULL) {
            `in`.nextNull()
            null
        } else {
            `in`.nextInt()
        }
    }

    private fun readNullableLong(`in`: JsonReader): Long? {
        return if (`in`.peek() == JsonToken.NULL) {
            `in`.nextNull()
            null
        } else {
            `in`.nextLong()
        }
    }

    override fun write(out: JsonWriter, value: YosMediaItem?) {
        if (value == null) {
            out.nullValue()
            return
        }
        out.beginObject()
        if (value.uri != null) out.name("uri").value(value.uri.toString())
        writeStringIfNotNull(out, "mediaId", value.mediaId)
        writeStringIfNotNull(out, "mimeType", value.mimeType)
        writeStringIfNotNull(out, "title", value.title)
        writeStringIfNotNull(out, "writer", value.writer)
        writeStringIfNotNull(out, "compilation", value.compilation)
        writeStringIfNotNull(out, "composer", value.composer)
        writeStringIfNotNull(out, "artists", value.artists)
        writeStringIfNotNull(out, "album", value.album)
        writeStringIfNotNull(out, "albumArtists", value.albumArtists)
        if (value.thumb != null) out.name("thumb").value(value.thumb.toString())
        writeIntIfNotNull(out, "trackNumber", value.trackNumber)
        writeIntIfNotNull(out, "discNumber", value.discNumber)
        writeStringIfNotNull(out, "genre", value.genre)
        writeIntIfNotNull(out, "recordingDay", value.recordingDay)
        writeIntIfNotNull(out, "recordingMonth", value.recordingMonth)
        writeIntIfNotNull(out, "recordingYear", value.recordingYear)
        writeIntIfNotNull(out, "releaseYear", value.releaseYear)
        writeLongIfNotNull(out, "artistId", value.artistId)
        writeLongIfNotNull(out, "albumId", value.albumId)
        writeLongIfNotNull(out, "genreId", value.genreId)
        writeStringIfNotNull(out, "author", value.author)
        writeLongIfNotNull(out, "addDate", value.addDate)
        out.name("duration").value(value.duration)
        writeLongIfNotNull(out, "modifiedDate", value.modifiedDate)
        writeIntIfNotNull(out, "cdTrackNumber", value.cdTrackNumber)
        out.endObject()
    }

    override fun read(`in`: JsonReader): YosMediaItem? {
        if (`in`.peek() == JsonToken.NULL) {
            `in`.nextNull()
            return null
        }
        var uri: Uri? = null
        var mediaId: String? = null
        var mimeType: String? = null
        var title: String? = null
        var writer: String? = null
        var compilation: String? = null
        var composer: String? = null
        var artists: String? = null
        var album: String? = null
        var albumArtists: String? = null
        var thumb: Uri? = null
        var trackNumber: Int? = null
        var discNumber: Int? = null
        var genre: String? = null
        var recordingDay: Int? = null
        var recordingMonth: Int? = null
        var recordingYear: Int? = null
        var releaseYear: Int? = null
        var artistId: Long? = null
        var albumId: Long? = null
        var genreId: Long? = null
        var author: String? = null
        var addDate: Long? = null
        var duration = 0L
        var modifiedDate: Long? = null
        var cdTrackNumber: Int? = null

        `in`.beginObject()
        while (`in`.hasNext()) {
            when (`in`.nextName()) {
                "uri" -> uri = readNullableString(`in`)?.let(uriParser)
                "mediaId" -> mediaId = readNullableString(`in`)
                "mimeType" -> mimeType = readNullableString(`in`)
                "title" -> title = readNullableString(`in`)
                "writer" -> writer = readNullableString(`in`)
                "compilation" -> compilation = readNullableString(`in`)
                "composer" -> composer = readNullableString(`in`)
                "artists" -> artists = readNullableString(`in`)
                "album" -> album = readNullableString(`in`)
                "albumArtists" -> albumArtists = readNullableString(`in`)
                "thumb" -> thumb = readNullableString(`in`)?.let(uriParser)
                "trackNumber" -> trackNumber = readNullableInt(`in`)
                "discNumber" -> discNumber = readNullableInt(`in`)
                "genre" -> genre = readNullableString(`in`)
                "recordingDay" -> recordingDay = readNullableInt(`in`)
                "recordingMonth" -> recordingMonth = readNullableInt(`in`)
                "recordingYear" -> recordingYear = readNullableInt(`in`)
                "releaseYear" -> releaseYear = readNullableInt(`in`)
                "artistId" -> artistId = readNullableLong(`in`)
                "albumId" -> albumId = readNullableLong(`in`)
                "genreId" -> genreId = readNullableLong(`in`)
                "author" -> author = readNullableString(`in`)
                "addDate" -> addDate = readNullableLong(`in`)
                "duration" -> duration = readNullableLong(`in`) ?: 0L
                "modifiedDate" -> modifiedDate = readNullableLong(`in`)
                "cdTrackNumber" -> cdTrackNumber = readNullableInt(`in`)
                else -> `in`.skipValue()
            }
        }
        `in`.endObject()

        return YosMediaItem(
            uri = uri,
            mediaId = mediaId,
            mimeType = mimeType,
            title = title,
            writer = writer,
            compilation = compilation,
            composer = composer,
            artists = artists,
            album = album,
            albumArtists = albumArtists,
            thumb = thumb,
            trackNumber = trackNumber,
            discNumber = discNumber,
            genre = genre,
            recordingDay = recordingDay,
            recordingMonth = recordingMonth,
            recordingYear = recordingYear,
            releaseYear = releaseYear,
            artistId = artistId,
            albumId = albumId,
            genreId = genreId,
            author = author,
            addDate = addDate,
            duration = duration,
            modifiedDate = modifiedDate,
            cdTrackNumber = cdTrackNumber,
        )
    }
}

class FolderTypeAdapter(
    private val itemAdapter: YosMediaItemTypeAdapter = YosMediaItemTypeAdapter()
) : TypeAdapter<Folder>() {

    override fun write(out: JsonWriter, value: Folder?) {
        if (value == null) {
            out.nullValue()
            return
        }
        out.beginObject()
        out.name("name").value(value.name)
        out.name("path").value(value.path)
        out.name("songs")
        out.beginArray()
        for (song in value.songs) {
            itemAdapter.write(out, song)
        }
        out.endArray()
        out.endObject()
    }

    override fun read(`in`: JsonReader): Folder? {
        if (`in`.peek() == JsonToken.NULL) {
            `in`.nextNull()
            return null
        }
        var name = ""
        var path = ""
        var songs = emptyList<YosMediaItem>()
        `in`.beginObject()
        while (`in`.hasNext()) {
            when (`in`.nextName()) {
                "name" -> name = if (`in`.peek() == JsonToken.NULL) { `in`.nextNull(); "" } else `in`.nextString()
                "path" -> path = if (`in`.peek() == JsonToken.NULL) { `in`.nextNull(); "" } else `in`.nextString()
                "songs" -> {
                    if (`in`.peek() == JsonToken.NULL) {
                        `in`.nextNull()
                        songs = emptyList()
                    } else {
                        val list = ArrayList<YosMediaItem>()
                        `in`.beginArray()
                        while (`in`.hasNext()) {
                            itemAdapter.read(`in`)?.let { list.add(it) }
                        }
                        `in`.endArray()
                        songs = list
                    }
                }
                else -> `in`.skipValue()
            }
        }
        `in`.endObject()
        return Folder(name, path, songs)
    }
}

class PlayListTypeAdapter(
    private val uriParser: (String) -> Uri? = { Uri.parse(it) }
) : TypeAdapter<PlayList>() {
    override fun write(out: JsonWriter, value: PlayList?) {
        if (value == null) {
            out.nullValue()
            return
        }
        out.beginObject()
        out.name("listID").value(value.listID)
        out.name("name").value(value.name)
        out.name("songDataList")
        out.beginArray()
        for (uri in value.songDataList) {
            out.value(uri.toString())
        }
        out.endArray()
        if (value.description != null) out.name("description").value(value.description)
        if (value.coverUri != null) out.name("coverUri").value(value.coverUri)
        out.name("isPinned").value(value.isPinned)
        if (value.pinOrder != null) out.name("pinOrder").value(value.pinOrder)
        out.endObject()
    }

    override fun read(`in`: JsonReader): PlayList? {
        if (`in`.peek() == JsonToken.NULL) {
            `in`.nextNull()
            return null
        }
        var listID = ""
        var name = ""
        var songDataList = emptyList<Uri>()
        var description: String? = null
        var coverUri: String? = null
        var isPinned = false
        var pinOrder: Int? = null
        `in`.beginObject()
        while (`in`.hasNext()) {
            when (`in`.nextName()) {
                "listID" -> listID = if (`in`.peek() == JsonToken.NULL) { `in`.nextNull(); "" } else `in`.nextString()
                "name" -> name = if (`in`.peek() == JsonToken.NULL) { `in`.nextNull(); "" } else `in`.nextString()
                "songDataList" -> {
                    if (`in`.peek() == JsonToken.NULL) {
                        `in`.nextNull()
                        songDataList = emptyList()
                    } else {
                        val list = ArrayList<Uri>()
                        `in`.beginArray()
                        while (`in`.hasNext()) {
                            if (`in`.peek() == JsonToken.NULL) {
                                `in`.nextNull()
                            } else {
                                uriParser(`in`.nextString())?.let { list.add(it) }
                            }
                        }
                        `in`.endArray()
                        songDataList = list
                    }
                }
                "description" -> description = if (`in`.peek() == JsonToken.NULL) { `in`.nextNull(); null } else `in`.nextString()
                "coverUri" -> coverUri = if (`in`.peek() == JsonToken.NULL) { `in`.nextNull(); null } else `in`.nextString()
                "isPinned" -> isPinned = if (`in`.peek() == JsonToken.NULL) { `in`.nextNull(); false } else `in`.nextBoolean()
                "pinOrder" -> pinOrder = if (`in`.peek() == JsonToken.NULL) { `in`.nextNull(); null } else `in`.nextInt()
                else -> `in`.skipValue()
            }
        }
        `in`.endObject()
        return PlayList(
            listID = listID,
            name = name,
            songDataList = songDataList,
            description = description,
            coverUri = coverUri,
            isPinned = isPinned,
            pinOrder = pinOrder,
        )
    }
}
