package yos.music.player.data.libraries

import com.github.promeg.pinyinhelper.Pinyin

/**
 * Pinyin of the first character, used as a list sort key. An empty title, or an artist tag
 * of only spaces (which splits to ""), gives "" instead of throwing on [0].
 */
fun String.pinyinSortKey(): String = firstOrNull()?.let { Pinyin.toPinyin(it) }.orEmpty()

/** Sort key of the song's first artist. */
val YosMediaItem.artistSortKey: String
    get() = (artistsList ?: defaultArtists).firstOrNull().orEmpty().pinyinSortKey()

val YosMediaItem.artistsList: List<String>?
    get() = this.artists?.toMultipleArtists()

val YosMediaItem.artistsName: String?
    get() = this.artistsList?.toArtistsString()