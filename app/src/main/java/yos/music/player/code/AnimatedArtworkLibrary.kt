package yos.music.player.code

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import yos.music.player.data.libraries.SettingsLibrary
import yos.music.player.data.libraries.YosMediaItem
import yos.music.player.data.libraries.artistsName
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

enum class AnimatedArtworkQuality(val key: String, val maxDimension: Int)
{
    LOW("low", 540),
    MEDIUM("medium", 720),
    HIGH("high", 1080);

    companion object
    {
        fun fromKey(key: String?): AnimatedArtworkQuality
        {
            return entries.firstOrNull { it.key.equals(key?.trim(), ignoreCase = true) } ?: MEDIUM
        }
    }
}

sealed interface AnimatedArtworkSource
{
    data class LocalFile(val file: File) : AnimatedArtworkSource
    data class Stream(val url: String, val isHls: Boolean, val cacheKey: String) : AnimatedArtworkSource
}

object AnimatedArtworkLibrary
{
    const val CacheLimitMinMb = 0
    const val CacheLimitMaxMb = 500
    const val CacheLimitStepMb = 25
    const val DefaultCacheLimitMb = 150

    private const val AnimatedArtworkDirectoryName = "anim"
    private const val TallArtworkSuffix = ".tall"
    private const val MaximumArtworkDirectoryLevels = 8
    private val artworkFileExtensions = setOf("mp4", "m4v", "mov")
    private val storageRootParents = setOf("/", "/storage", "/storage/emulated", "/mnt/media_rw", "/mnt/user/0")
    private const val AnimatedArtworkCacheDirectoryName = "animated_artwork"
    private const val AnimatedArtworkUrlCacheFileName = "animated_artwork_urls.json"
    private const val ArtworkSearchEndpoint = "https://artwork.m8tec.top/api/v1/artwork/search"
    private const val NetworkTimeoutMilliseconds = 15000
    private const val DefaultSampleBufferBytes = 1024 * 1024
    private const val MaximumPlaylistBytes = 1024 * 1024
    private const val MaximumArtworkBytes = 50L * 1024L * 1024L
    private const val MaximumExpectedStartOffsetMicroseconds = 500_000L
    private const val MaximumUrlCacheEntries = 500
    private const val BytesPerMegabyte = 1024L * 1024L

    private val bandwidthRegex = Regex("(?:^|[,:\\s])BANDWIDTH=(\\d+)")
    private val averageBandwidthRegex = Regex("(?:^|[,:\\s])AVERAGE-BANDWIDTH=(\\d+)")
    private val codecsRegex = Regex("CODECS=\"([^\"]+)\"")
    private val videoRangeRegex = Regex("(?:^|[,:\\s])VIDEO-RANGE=([A-Za-z0-9_-]+)", RegexOption.IGNORE_CASE)
    private val invalidFileNameCharacters = Regex("[\\\\/:*?\"<>|]")
    // Marks stay: Devanagari, Thai, Arabic and Hebrew write vowels as combining marks, so
    // dropping them would make different album names match.
    private val nonNameCharacters = Regex("[^\\p{L}\\p{M}\\p{N}]")
    private val hlsMapUriRegex = Regex("URI=\"([^\"]+)\"")
    private val resolutionRegex = Regex("RESOLUTION=(\\d+)x(\\d+)")
    private val artworkMutexes = ConcurrentHashMap<String, Mutex>()
    private val cacheEvictionMutex = Mutex()
    private val urlCacheMutex = Mutex()
    private val libraryScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val initialTrimDone = AtomicBoolean(false)
    private val hevcDimensionSupportCache = ConcurrentHashMap<Pair<Int, Boolean>, Boolean>()
    private var urlCacheLoaded = false
    private val urlCache = LinkedHashMap<String, CachedStreamEntry>()

    private fun deviceSupportsHevc(maxDimension: Int, main10: Boolean = false): Boolean
    {
        return hevcDimensionSupportCache.getOrPut(maxDimension to main10) {
            val requiredProfile = if (main10)
            {
                MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10
            }
            else
            {
                MediaCodecInfo.CodecProfileLevel.HEVCProfileMain
            }
            runCatching {
                MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { info ->
                    if (info.isEncoder) {return@any false}
                    val hevcType = info.supportedTypes.firstOrNull {
                        it.equals(MediaFormat.MIMETYPE_VIDEO_HEVC, ignoreCase = true)
                    } ?: return@any false
                    val capabilities = info.getCapabilitiesForType(hevcType)
                    val supportsSize = capabilities.videoCapabilities?.isSizeSupported(maxDimension, maxDimension) == true
                    val supportsProfile = if (main10)
                    {
                        capabilities.profileLevels.any { it.profile == requiredProfile }
                    }
                    else
                    {
                        capabilities.profileLevels.isEmpty() ||
                            capabilities.profileLevels.any { it.profile == requiredProfile }
                    }
                    supportsSize && supportsProfile
                }
            }.getOrDefault(false)
        }
    }

    private enum class HevcProfile
    {
        NONE,
        MAIN,
        MAIN_10,
        UNSUPPORTED
    }

    private data class StreamVariant(
        val url: String,
        val isAvc: Boolean,
        val hevcProfile: HevcProfile,
        val isHdr: Boolean,
        val maxDimension: Int,
        val pixelCount: Int,
        val bandwidth: Long
    )
    {
        val isHevc: Boolean
            get() = hevcProfile == HevcProfile.MAIN || hevcProfile == HevcProfile.MAIN_10
    }

    internal data class CachedStreamEntry(
        val url: String,
        val isHls: Boolean,
        val lastAccessedMs: Long
    )

    private data class ResolvedRemoteStream(
        val streamUrl: String,
        val isHls: Boolean,
        val mp4Url: String?,
        val isHevc: Boolean = false
    )

    private enum class DownloadResult
    {
        SUCCESS,
        MUX_FAILED,
        FAILED
    }

    /**
     * Animated artwork for one album. [square] goes in the cover card or full-width portrait
     * backdrop and can be a local file, cached download, or remote stream. [tall] is a 9:16 video
     * shown full screen in portrait and only ever comes from a local `<album>.tall.mp4` file.
     */
    data class AnimatedArtwork(val square: AnimatedArtworkSource?, val tall: File?)

    internal data class LocalArtworkCandidates(val square: List<File>, val tall: List<File>)

    /**
     * [preferTall] is true where a `.tall` video would play instead of the square one. Then the
     * API isn't asked for a square video that would never be shown.
     */
    suspend fun resolveArtwork(
        context: Context,
        music: YosMediaItem,
        preferTall: Boolean = false
    ): AnimatedArtwork? = withContext(Dispatchers.IO)
    {
        if (!SettingsLibrary.AnimatedAlbumCovers) {return@withContext null}

        ensureInitialCacheTrim(context)

        val albumName = music.album?.trim()?.takeIf { it.isNotEmpty() } ?: return@withContext null
        val localCandidates = localArtworkCandidates(music, albumName)
        val localSquareFile = localCandidates.square.firstOrNull { isPlayableVideoFile(it) }
        val localTallFile = if (preferTall)
        {
            localCandidates.tall.firstOrNull { isPlayableVideoFile(it) }
        }
        else
        {
            null
        }

        combineArtworkSources(
            localSquareFile = localSquareFile,
            localTallFile = localTallFile,
            preferTall = preferTall
        ) {
            resolveRemoteOrCachedSquareArtwork(context, music, albumName)
        }
    }

    internal suspend fun combineArtworkSources(
        localSquareFile: File?,
        localTallFile: File?,
        preferTall: Boolean,
        resolveRemoteOrCached: suspend () -> AnimatedArtworkSource?
    ): AnimatedArtwork?
    {
        // The nearest anim folder wins, so a per-album square video overrides a library-wide tall one.
        val tallArtworkFile = localTallFile
            ?.takeUnless { localSquareFile != null && isInFartherAnimFolder(it, localSquareFile) }
        val squareArtworkSource = when
        {
            localSquareFile != null -> AnimatedArtworkSource.LocalFile(localSquareFile)
            preferTall && tallArtworkFile != null -> null
            else -> resolveRemoteOrCached()
        }

        return if (squareArtworkSource == null && tallArtworkFile == null) {null}
        else {AnimatedArtwork(squareArtworkSource, tallArtworkFile)}
    }

    private suspend fun resolveRemoteOrCachedSquareArtwork(
        context: Context,
        music: YosMediaItem,
        albumName: String
    ): AnimatedArtworkSource?
    {
        val quality = AnimatedArtworkQuality.fromKey(SettingsLibrary.AnimatedAlbumCoverQuality)
        val cacheLimitMb = SettingsLibrary.AnimatedAlbumCoverCacheLimitMb.coerceIn(CacheLimitMinMb, CacheLimitMaxMb)
        val artistName = resolveArtistKey(music)
        val identityHash = cacheIdentityHash(artistName, albumName, quality)

        if (cacheLimitMb <= 0)
        {
            if (!SettingsLibrary.AnimatedAlbumCoversUseApi) {return null}
            if (SettingsLibrary.isAnimatedAlbumCoverBlacklisted(albumName)) {return null}

            val artworkMutex = artworkMutexes.getOrPut("stream:$identityHash") { Mutex() }
            return artworkMutex.withLock {
                getCachedStreamEntry(context, identityHash)?.let { entry ->
                    return@withLock AnimatedArtworkSource.Stream(entry.url, entry.isHls, identityHash)
                }

                val searchUrl = buildSearchUrl(music, albumName) ?: return@withLock null
                val hlsUrl = fetchArtworkHlsUrl(searchUrl) ?: return@withLock null
                val resolved = resolveRemoteStream(hlsUrl, quality, resolveMp4 = false) ?: return@withLock null

                putCachedStreamEntry(
                    context = context,
                    cacheKey = identityHash,
                    entry = CachedStreamEntry(
                        url = resolved.streamUrl,
                        isHls = resolved.isHls,
                        lastAccessedMs = System.currentTimeMillis()
                    )
                )
                AnimatedArtworkSource.Stream(resolved.streamUrl, resolved.isHls, identityHash)
            }
        }

        val cachedArtworkFile = animatedArtworkCacheFile(cacheDirectory(context), artistName, albumName, quality)
        val artworkMutex = artworkMutexes.getOrPut(cachedArtworkFile.absolutePath) { Mutex() }

        return artworkMutex.withLock {
            val existingArtwork = cacheEvictionMutex.withLock {
                if (cachedArtworkFile.exists())
                {
                    if (
                        cachedArtworkFile.isFile &&
                        cachedArtworkFile.length() > 0L &&
                        normalizeCachedMp4File(cachedArtworkFile) &&
                        cachedArtworkFile.isFile &&
                        cachedArtworkFile.length() > 0L
                    )
                    {
                        cachedArtworkFile.setLastModified(System.currentTimeMillis())
                        return@withLock AnimatedArtworkSource.LocalFile(cachedArtworkFile)
                    }

                    cachedArtworkFile.delete()
                }
                null
            }
            if (existingArtwork != null) {return@withLock existingArtwork}

            if (!SettingsLibrary.AnimatedAlbumCoversUseApi) {return@withLock null}
            if (SettingsLibrary.isAnimatedAlbumCoverBlacklisted(albumName)) {return@withLock null}

            val searchUrl = buildSearchUrl(music, albumName) ?: return@withLock null
            val hlsUrl = fetchArtworkHlsUrl(searchUrl) ?: return@withLock null
            val resolved = resolveRemoteStream(hlsUrl, quality, resolveMp4 = true, allowHevc = true) ?: return@withLock null
            val mp4Url = resolved.mp4Url ?: return@withLock null
            val maxCacheBytes = cacheLimitMb.toLong() * BytesPerMegabyte
            val maxDownloadBytes = minOf(MaximumArtworkBytes, maxCacheBytes)

            val downloadResult = downloadFile(mp4Url, cachedArtworkFile, maxDownloadBytes)
            if (downloadResult == DownloadResult.SUCCESS)
            {
                return@withLock AnimatedArtworkSource.LocalFile(cachedArtworkFile)
            }

            if (downloadResult == DownloadResult.MUX_FAILED && resolved.isHevc)
            {
                val avcFallback = resolveRemoteStream(hlsUrl, quality, resolveMp4 = true, allowHevc = false)
                val fallbackMp4Url = avcFallback?.mp4Url
                if (fallbackMp4Url != null && fallbackMp4Url != mp4Url &&
                    downloadFile(fallbackMp4Url, cachedArtworkFile, maxDownloadBytes) == DownloadResult.SUCCESS
                )
                {
                    return@withLock AnimatedArtworkSource.LocalFile(cachedArtworkFile)
                }
            }

            null
        }
    }

    fun invalidateCachedStreamUrlAsync(context: Context, cacheKey: String): Job
    {
        val appContext = context.applicationContext
        return libraryScope.launch {
            urlCacheMutex.withLock {
                ensureUrlCacheLoaded(appContext)
                if (urlCache.remove(cacheKey) != null)
                {
                    writeUrlCacheFile(urlCacheFile(appContext), urlCache)
                }
            }
        }
    }

    fun isCachedArtworkFile(context: Context, file: File): Boolean
    {
        return isFileInDirectory(file, cacheDirectory(context.applicationContext))
    }

    internal fun isFileInDirectory(file: File, directory: File): Boolean
    {
        val canonicalParent = runCatching { file.canonicalFile.parentFile }.getOrNull() ?: return false
        val canonicalDir = runCatching { directory.canonicalFile }.getOrNull() ?: return false
        return canonicalParent == canonicalDir
    }

    fun invalidateCachedArtworkFileAsync(context: Context, file: File): Job
    {
        val appContext = context.applicationContext
        return libraryScope.launch {
            val cacheDir = cacheDirectory(appContext)
            if (!isFileInDirectory(file, cacheDir)) {return@launch}
            val artworkMutex = artworkMutexes.getOrPut(file.absolutePath) { Mutex() }
            artworkMutex.withLock {
                cacheEvictionMutex.withLock {
                    if (isFileInDirectory(file, cacheDir) && isCachedVideoFile(file))
                    {
                        file.delete()
                    }
                }
            }
        }
    }

    private suspend fun ensureInitialCacheTrim(context: Context)
    {
        if (!initialTrimDone.compareAndSet(false, true)) {return}
        val limitMb = SettingsLibrary.AnimatedAlbumCoverCacheLimitMb.coerceIn(CacheLimitMinMb, CacheLimitMaxMb)
        trimCacheToLimit(context, limitMb)
    }

    suspend fun trimCacheToLimit(context: Context, maxSizeMb: Int): Int
    {
        initialTrimDone.set(true)
        val appContext = context.applicationContext
        val maxBytes = maxSizeMb.coerceAtLeast(0).toLong() * BytesPerMegabyte
        return libraryScope.async {
            cacheEvictionMutex.withLock {
                evictCacheToLimit(cacheDirectory(appContext), maxBytes)
            }
        }.await()
    }

    suspend fun deleteCachedArtworkFiles(context: Context): Int = withContext(Dispatchers.IO)
    {
        initialTrimDone.set(true)
        val deletedVideos = cacheEvictionMutex.withLock {
            val directory = cacheDirectory(context)
            var deletedCount = 0
            directory.listFiles()?.forEach { file ->
                val isVideo = isCachedVideoFile(file)
                if (file.delete() && isVideo)
                {
                    deletedCount++
                }
            }
            deletedCount
        }

        urlCacheMutex.withLock {
            urlCache.clear()
            urlCacheLoaded = true
            urlCacheFile(context).delete()
        }

        deletedVideos
    }

    suspend fun cachedArtworkFilesSizeBytes(context: Context): Long = withContext(Dispatchers.IO)
    {
        ensureInitialCacheTrim(context)
        cacheDirectory(context)
            .listFiles()
            ?.filter { isCachedVideoFile(it) }
            ?.sumOf { it.length() }
            ?: 0L
    }

    private fun resolveArtistKey(music: YosMediaItem): String
    {
        return music.albumArtists?.trim()?.takeIf { it.isNotEmpty() }
            ?: music.artistsName?.trim().orEmpty()
    }

    private fun localArtworkCandidates(music: YosMediaItem, albumName: String): LocalArtworkCandidates
    {
        val empty = LocalArtworkCandidates(emptyList(), emptyList())
        val songPath = music.uri?.path ?: return empty
        val songDirectory = File(songPath).parentFile ?: return empty
        if (!songDirectory.isDirectory) {return empty}

        return findLocalArtworkCandidates(songDirectory, albumName)
    }

    /**
     * Looks for `anim/<album>.mp4` and `anim/<album>.tall.mp4` next to the song and in every
     * parent folder up to the storage root, nearest first. The v2.1.0 notes put `anim` in the
     * library folder while the old lookup only checked the song's own folder, so songs kept in
     * per-artist or per-album subfolders never matched (#23).
     */
    internal fun findLocalArtworkCandidates(songDirectory: File, albumName: String): LocalArtworkCandidates
    {
        val square = mutableListOf<File>()
        val tall = mutableListOf<File>()

        animatedArtworkDirectories(songDirectory).forEach { artworkDirectory ->
            val artworkFiles = artworkDirectory.listFiles()?.filter { it.isFile } ?: return@forEach
            square += matchingArtworkFiles(artworkFiles, albumName, tall = false)
            tall += matchingArtworkFiles(artworkFiles, albumName, tall = true)
        }

        return LocalArtworkCandidates(square, tall)
    }

    internal fun animatedArtworkDirectories(songDirectory: File): List<File>
    {
        val artworkDirectories = mutableListOf<File>()
        var directory: File? = songDirectory.absoluteFile

        while (directory != null && directory.path != "/" && artworkDirectories.size < MaximumArtworkDirectoryLevels)
        {
            artworkDirectories += File(directory, AnimatedArtworkDirectoryName)
            if (isStorageRoot(directory)) {break}
            directory = directory.parentFile
        }

        return artworkDirectories
    }

    /**
     * True when [artworkFile] sits in an `anim` folder further up the tree than [otherArtworkFile].
     * All candidate folders lie on one path from the song up to the storage root, so the shorter
     * folder path is the farther one.
     */
    internal fun isInFartherAnimFolder(artworkFile: File, otherArtworkFile: File): Boolean
    {
        val folderPath = artworkFile.absoluteFile.parent ?: return false
        val otherFolderPath = otherArtworkFile.absoluteFile.parent ?: return false
        return folderPath.length < otherFolderPath.length
    }

    private fun isStorageRoot(directory: File): Boolean
    {
        val parentPath = directory.parentFile?.path ?: return true
        return parentPath in storageRootParents
    }

    /**
     * Returns files in one `anim` folder that belong to [albumName], best match first.
     *
     * An exact name (ignoring case and Unicode normalization) wins. After that, names match if
     * they agree once everything but letters, combining marks and digits is dropped. Android won't allow
     * `\ / : * ? " < > |` in file names, so a user with the album "Sunset Drive: Vol. 1" may
     * save "Sunset Drive_ Vol. 1.mp4", "Sunset Drive Vol. 1.mp4" or "Sunset Drive - Vol. 1.mp4".
     */
    internal fun matchingArtworkFiles(artworkFiles: List<File>, albumName: String, tall: Boolean): List<File>
    {
        val exactNames = setOf(
            exactArtworkNameKey(albumName),
            exactArtworkNameKey(animatedArtworkFileName(albumName).substringBeforeLast('.'))
        )
        val looseName = looseArtworkNameKey(albumName)

        return artworkFiles
            .mapNotNull { artworkFile ->
                val extension = artworkFile.extension.lowercase(Locale.ROOT)
                if (extension !in artworkFileExtensions) {return@mapNotNull null}

                val baseName = artworkFile.name.dropLast(extension.length + 1)
                val isTallFile = baseName.endsWith(TallArtworkSuffix, ignoreCase = true)
                if (tall && !isTallFile) {return@mapNotNull null}

                // A `.tall` file only counts as a square cover when its whole name is the album's,
                // as for an album called "Stand.Tall".
                val artworkAlbumName = if (tall) {baseName.dropLast(TallArtworkSuffix.length)} else {baseName}
                val score = when
                {
                    exactArtworkNameKey(artworkAlbumName) in exactNames -> 2
                    isTallFile && !tall -> return@mapNotNull null
                    looseName.isNotEmpty() && looseArtworkNameKey(artworkAlbumName) == looseName -> 1
                    else -> return@mapNotNull null
                }

                score to artworkFile
            }
            .sortedWith(compareByDescending<Pair<Int, File>> { it.first }.thenBy { it.second.name })
            .map { it.second }
    }

    private fun exactArtworkNameKey(name: String): String
    {
        return Normalizer.normalize(name.trim(), Normalizer.Form.NFC).lowercase(Locale.ROOT)
    }

    internal fun looseArtworkNameKey(name: String): String
    {
        return Normalizer.normalize(name, Normalizer.Form.NFKC)
            .lowercase(Locale.ROOT)
            .replace(nonNameCharacters, "")
    }

    private fun isPlayableVideoFile(artworkFile: File): Boolean
    {
        return artworkFile.isFile && artworkFile.length() > 0L && firstVideoSampleTimeUs(artworkFile) != null
    }

    private fun isCachedVideoFile(file: File): Boolean
    {
        return file.isFile && !file.name.startsWith(".") && file.name.endsWith(".mp4", ignoreCase = true)
    }

    private fun cacheDirectory(context: Context): File
    {
        return File(context.cacheDir, AnimatedArtworkCacheDirectoryName)
    }

    private fun urlCacheFile(context: Context): File
    {
        return File(context.cacheDir, AnimatedArtworkUrlCacheFileName)
    }

    internal fun cacheIdentityHash(
        artistName: String,
        albumName: String,
        quality: AnimatedArtworkQuality = AnimatedArtworkQuality.MEDIUM
    ): String
    {
        val cacheIdentity = "${artistName.lowercase(Locale.ROOT)}\u0000${albumName.lowercase(Locale.ROOT)}\u0000${quality.key}"
        return MessageDigest.getInstance("SHA-256")
            .digest(cacheIdentity.toByteArray())
            .joinToString("") { "%02x".format(Locale.ROOT, it) }
    }

    internal fun animatedArtworkCacheFile(
        cacheDirectory: File,
        artistName: String,
        albumName: String,
        quality: AnimatedArtworkQuality = AnimatedArtworkQuality.MEDIUM
    ): File
    {
        val cacheHash = cacheIdentityHash(artistName, albumName, quality)
        return File(cacheDirectory, "${cacheHash}_${quality.key}.mp4")
    }

    internal fun animatedArtworkFileName(albumName: String): String
    {
        val safeAlbumName = albumName
            .trim()
            .replace(invalidFileNameCharacters, "_")
            .ifEmpty { "animated_artwork" }

        return "$safeAlbumName.mp4"
    }

    internal fun evictCacheToLimit(
        cacheDirectory: File,
        maxBytes: Long,
        protectedFile: File? = null
    ): Int
    {
        val videoFiles = cacheDirectory.listFiles()
            ?.filter { isCachedVideoFile(it) }
            ?: return 0

        if (videoFiles.isEmpty()) {return 0}

        val protectedPath = protectedFile?.absolutePath
        if (maxBytes <= 0L)
        {
            var deletedCount = 0
            videoFiles.forEach { file ->
                if (file.absolutePath != protectedPath && file.delete())
                {
                    deletedCount++
                }
            }
            return deletedCount
        }

        var totalBytes = videoFiles.sumOf { it.length() }
        if (totalBytes <= maxBytes) {return 0}

        val evictableFiles = videoFiles
            .filter { it.absolutePath != protectedPath }
            .sortedWith(compareBy<File> { it.lastModified() }.thenBy { it.name })

        var deletedCount = 0
        for (file in evictableFiles)
        {
            if (totalBytes <= maxBytes) {break}
            val fileSize = file.length()
            if (file.delete())
            {
                totalBytes -= fileSize
                deletedCount++
            }
        }

        return deletedCount
    }

    private suspend fun getCachedStreamEntry(context: Context, cacheKey: String): CachedStreamEntry?
    {
        return urlCacheMutex.withLock {
            ensureUrlCacheLoaded(context)
            val existing = urlCache[cacheKey] ?: return@withLock null
            val updated = existing.copy(lastAccessedMs = System.currentTimeMillis())
            urlCache[cacheKey] = updated
            updated
        }
    }

    private suspend fun putCachedStreamEntry(context: Context, cacheKey: String, entry: CachedStreamEntry)
    {
        urlCacheMutex.withLock {
            ensureUrlCacheLoaded(context)
            urlCache[cacheKey] = entry
            pruneUrlCache(urlCache, MaximumUrlCacheEntries)
            writeUrlCacheFile(urlCacheFile(context), urlCache)
        }
    }

    private fun ensureUrlCacheLoaded(context: Context)
    {
        if (urlCacheLoaded) {return}
        urlCache.clear()
        urlCache.putAll(readUrlCacheFile(urlCacheFile(context)))
        urlCacheLoaded = true
    }

    internal fun readUrlCacheFile(file: File): LinkedHashMap<String, CachedStreamEntry>
    {
        val entries = LinkedHashMap<String, CachedStreamEntry>()
        if (!file.isFile) {return entries}

        runCatching {
            val root = JSONObject(file.readText(Charsets.UTF_8))
            val keys = root.keys()
            while (keys.hasNext())
            {
                val key = keys.next()
                val obj = root.optJSONObject(key) ?: continue
                val url = obj.optString("url").takeIf { it.isNotBlank() } ?: continue
                val isHls = obj.optBoolean("isHls", true)
                val lastAccessedMs = obj.optLong("lastAccessedMs", 0L)
                entries[key] = CachedStreamEntry(url = url, isHls = isHls, lastAccessedMs = lastAccessedMs)
            }
        }
        return entries
    }

    internal fun writeUrlCacheFile(file: File, entries: Map<String, CachedStreamEntry>)
    {
        runCatching {
            val parent = file.parentFile ?: return
            if (!parent.isDirectory && !parent.mkdirs()) {return}

            val root = JSONObject()
            entries.forEach { (key, entry) ->
                val obj = JSONObject()
                obj.put("url", entry.url)
                obj.put("isHls", entry.isHls)
                obj.put("lastAccessedMs", entry.lastAccessedMs)
                root.put(key, obj)
            }

            val tempFile = File(parent, ".${file.name}.tmp")
            tempFile.writeText(root.toString(), Charsets.UTF_8)
            if (!tempFile.renameTo(file))
            {
                file.writeText(root.toString(), Charsets.UTF_8)
                tempFile.delete()
            }
        }
    }

    internal fun pruneUrlCache(entries: MutableMap<String, CachedStreamEntry>, maxEntries: Int)
    {
        if (entries.size <= maxEntries) {return}
        val excess = entries.size - maxEntries
        entries.entries
            .sortedWith(compareBy<Map.Entry<String, CachedStreamEntry>> { it.value.lastAccessedMs }.thenBy { it.key })
            .take(excess)
            .map { it.key }
            .forEach { entries.remove(it) }
    }

    private fun buildSearchUrl(music: YosMediaItem, albumName: String): String?
    {
        val artistName = music.albumArtists?.trim()?.takeIf { it.isNotEmpty() }
            ?: music.artistsName?.trim()?.takeIf { it.isNotEmpty() }
            ?: return null

        val queryParameters = mutableListOf(
            "artist=${encodeUrlParameter(artistName)}",
            "album=${encodeUrlParameter(albumName)}"
        )
        music.title?.trim()?.takeIf { it.isNotEmpty() }?.let {
            queryParameters += "title=${encodeUrlParameter(it)}"
        }

        return "$ArtworkSearchEndpoint?${queryParameters.joinToString("&")}"
    }

    private fun encodeUrlParameter(value: String): String
    {
        return URLEncoder.encode(value, "UTF-8")
    }

    private suspend fun fetchArtworkHlsUrl(searchUrl: String): String?
    {
        return try
        {
            val responseText = readUrlText(searchUrl)
            JSONObject(responseText).optString("url").takeIf { it.isNotBlank() }
        }
        catch (cancellationException: CancellationException)
        {
            throw cancellationException
        }
        catch (_: Exception)
        {
            null
        }
    }

    private suspend fun resolveRemoteStream(
        hlsUrl: String,
        quality: AnimatedArtworkQuality,
        resolveMp4: Boolean,
        allowHevc: Boolean = true
    ): ResolvedRemoteStream?
    {
        return try
        {
            val masterPlaylistText = readUrlText(hlsUrl)
            // MediaMuxer added MP4 HEVC muxing in Android 7.0 (API 24); stream-only mode plays HLS directly.
            val canUseHevc = allowHevc &&
                deviceSupportsHevc(quality.maxDimension, main10 = false) &&
                (!resolveMp4 || Build.VERSION.SDK_INT >= Build.VERSION_CODES.N)
            val canUseHevc10Bit = canUseHevc &&
                deviceSupportsHevc(quality.maxDimension, main10 = true)
            val selectedVariant = pickBestStreamVariant(
                masterPlaylistText,
                hlsUrl,
                quality,
                preferHevc = canUseHevc,
                preferHevc10Bit = canUseHevc10Bit
            )

            if (selectedVariant == null)
            {
                val directMp4 = extractMappedMp4Url(masterPlaylistText, hlsUrl) ?: return null
                ResolvedRemoteStream(streamUrl = directMp4, isHls = false, mp4Url = directMp4, isHevc = false)
            }
            else if (!resolveMp4)
            {
                ResolvedRemoteStream(streamUrl = selectedVariant.url, isHls = true, mp4Url = null, isHevc = selectedVariant.isHevc)
            }
            else
            {
                val mp4Url = extractMappedMp4Url(readUrlText(selectedVariant.url), selectedVariant.url)
                ResolvedRemoteStream(streamUrl = selectedVariant.url, isHls = true, mp4Url = mp4Url, isHevc = selectedVariant.isHevc)
            }
        }
        catch (cancellationException: CancellationException)
        {
            throw cancellationException
        }
        catch (_: Exception)
        {
            null
        }
    }

    internal fun pickBestStreamUrl(
        masterPlaylistText: String,
        masterPlaylistUrl: String,
        quality: AnimatedArtworkQuality = AnimatedArtworkQuality.MEDIUM,
        preferHevc: Boolean = deviceSupportsHevc(quality.maxDimension, main10 = false),
        preferHevc10Bit: Boolean = preferHevc && deviceSupportsHevc(quality.maxDimension, main10 = true)
    ): String?
    {
        return pickBestStreamVariant(masterPlaylistText, masterPlaylistUrl, quality, preferHevc, preferHevc10Bit)?.url
    }

    private fun parseHevcProfile(codecs: String): HevcProfile
    {
        val hevcTokens = codecs
            .split(',')
            .map { it.trim() }
            .filter { token ->
                token.equals("hvc1", ignoreCase = true) ||
                    token.equals("hev1", ignoreCase = true) ||
                    token.startsWith("hvc1.", ignoreCase = true) ||
                    token.startsWith("hev1.", ignoreCase = true)
            }
        if (hevcTokens.isEmpty()) {return HevcProfile.NONE}

        var sawMain = false
        var sawMain10 = false
        for (token in hevcTokens)
        {
            val profileSegment = if ('.' in token)
            {
                token.substringAfter('.').substringBefore('.')
            }
            else
            {
                null
            }
            when (profileSegment)
            {
                null, "1" -> sawMain = true
                "2" -> sawMain10 = true
                else -> return HevcProfile.UNSUPPORTED
            }
        }

        return when
        {
            sawMain10 -> HevcProfile.MAIN_10
            sawMain -> HevcProfile.MAIN
            else -> HevcProfile.UNSUPPORTED
        }
    }

    private fun pickBestStreamVariant(
        masterPlaylistText: String,
        masterPlaylistUrl: String,
        quality: AnimatedArtworkQuality,
        preferHevc: Boolean,
        preferHevc10Bit: Boolean = preferHevc
    ): StreamVariant?
    {
        val playlistLines = masterPlaylistText.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        val streamVariants = mutableListOf<StreamVariant>()

        playlistLines.forEachIndexed { index, line ->
            if (!line.startsWith("#EXT-X-STREAM-INF")) {return@forEachIndexed}

            val streamPath = playlistLines.getOrNull(index + 1)?.takeIf { !it.startsWith("#") } ?: return@forEachIndexed
            val resolution = resolutionRegex.find(line)?.groupValues
            val width = resolution?.getOrNull(1)?.toIntOrNull() ?: 0
            val height = resolution?.getOrNull(2)?.toIntOrNull() ?: 0
            val maxDimension = maxOf(width, height)
            val pixelCount = width * height
            val bandwidth = averageBandwidthRegex.find(line)?.groupValues?.getOrNull(1)?.toLongOrNull()
                ?: bandwidthRegex.find(line)?.groupValues?.getOrNull(1)?.toLongOrNull()
                ?: 0L
            val codecs = codecsRegex.find(line)?.groupValues?.getOrNull(1).orEmpty()
            val videoRange = videoRangeRegex.find(line)?.groupValues?.getOrNull(1).orEmpty()

            val isHdr = videoRange.equals("PQ", ignoreCase = true) ||
                videoRange.equals("HLG", ignoreCase = true) ||
                codecs.contains("dvh1", ignoreCase = true) ||
                codecs.contains("dvhe", ignoreCase = true)
            val hevcProfile = parseHevcProfile(codecs)
            val isAvc = codecs.contains("avc1", ignoreCase = true)

            streamVariants += StreamVariant(
                url = absoluteUrl(masterPlaylistUrl, streamPath),
                isAvc = isAvc,
                hevcProfile = hevcProfile,
                isHdr = isHdr,
                maxDimension = maxDimension,
                pixelCount = pixelCount,
                bandwidth = bandwidth
            )
        }

        if (streamVariants.isEmpty()) {return null}

        val sdrVariants = streamVariants.filterNot { it.isHdr }
        if (sdrVariants.isEmpty()) {return null}

        val compatibleVariants = sdrVariants.filter { variant ->
            when (variant.hevcProfile)
            {
                HevcProfile.NONE -> true
                HevcProfile.MAIN -> preferHevc
                HevcProfile.MAIN_10 -> preferHevc && preferHevc10Bit
                HevcProfile.UNSUPPORTED -> false
            }
        }
        if (compatibleVariants.isEmpty()) {return null}

        val withinCap = compatibleVariants.filter { it.maxDimension in 1..quality.maxDimension }

        val targetResolutionPool = if (withinCap.isNotEmpty())
        {
            val bestPixels = withinCap.maxOf { it.pixelCount }
            withinCap.filter { it.pixelCount == bestPixels }
        }
        else
        {
            val knownResolution = compatibleVariants.filter { it.pixelCount > 0 }
            if (knownResolution.isNotEmpty())
            {
                val smallestPixels = knownResolution.minOf { it.pixelCount }
                knownResolution.filter { it.pixelCount == smallestPixels }
            }
            else
            {
                compatibleVariants
            }
        }

        val preferredCodecPool = selectPreferredCodecPool(targetResolutionPool, preferHevc)
        return preferredCodecPool
            .minByOrNull { effectiveBandwidth(it.bandwidth) }
    }

    private fun selectPreferredCodecPool(variants: List<StreamVariant>, preferHevc: Boolean): List<StreamVariant>
    {
        if (preferHevc)
        {
            val hevc = variants.filter { it.isHevc }
            if (hevc.isNotEmpty()) {return hevc}
        }
        val avc = variants.filter { it.isAvc }
        if (avc.isNotEmpty()) {return avc}
        return variants
    }

    private fun effectiveBandwidth(bandwidth: Long): Long
    {
        return if (bandwidth > 0L) bandwidth else Long.MAX_VALUE
    }

    internal fun extractMappedMp4Url(mediaPlaylistText: String, mediaPlaylistUrl: String): String?
    {
        mediaPlaylistText.lineSequence().map { it.trim() }.forEach { line ->
            if (line.startsWith("#EXT-X-MAP"))
            {
                val mapUri = hlsMapUriRegex.find(line)?.groupValues?.getOrNull(1) ?: return@forEach
                if (mapUri.endsWith(".mp4", ignoreCase = true)) {return absoluteUrl(mediaPlaylistUrl, mapUri)}
            }
        }

        mediaPlaylistText.lineSequence().map { it.trim() }.forEach { line ->
            if (!line.startsWith("#") && line.endsWith(".mp4", ignoreCase = true))
            {
                return absoluteUrl(mediaPlaylistUrl, line)
            }
        }

        return null
    }

    private fun absoluteUrl(baseUrl: String, path: String): String
    {
        return URL(URL(baseUrl), path).toString()
    }

    private suspend fun readUrlText(url: String): String
    {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = NetworkTimeoutMilliseconds
        connection.readTimeout = NetworkTimeoutMilliseconds
        connection.requestMethod = "GET"

        try
        {
            val responseCode = connection.responseCode
            if (responseCode !in 200..299) {throw IllegalStateException("HTTP $responseCode")}

            return connection.inputStream.use { readUrlBytes(it, MaximumPlaylistBytes) }.toString(Charsets.UTF_8)
        }
        finally
        {
            connection.disconnect()
        }
    }

    internal suspend fun readUrlBytes(inputStream: InputStream, maximumBytes: Int): ByteArray
    {
        val outputStream = ByteArrayOutputStream(minOf(maximumBytes, DEFAULT_BUFFER_SIZE))
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var totalBytes = 0

        while (true)
        {
            currentCoroutineContext().ensureActive()
            val bytesRead = inputStream.read(buffer)
            if (bytesRead < 0) {break}
            totalBytes += bytesRead
            if (totalBytes > maximumBytes) {throw IOException("Response exceeds $maximumBytes bytes")}
            outputStream.write(buffer, 0, bytesRead)
        }

        return outputStream.toByteArray()
    }

    private suspend fun downloadFile(
        sourceUrl: String,
        destinationFile: File,
        maxDownloadBytes: Long
    ): DownloadResult
    {
        if (destinationFile.exists()) {return DownloadResult.FAILED}
        if (maxDownloadBytes <= 0L) {return DownloadResult.FAILED}

        val destinationDirectory = destinationFile.parentFile ?: return DownloadResult.FAILED
        if (!destinationDirectory.isDirectory && !destinationDirectory.mkdirs()) {return DownloadResult.FAILED}

        val temporaryFile = File(destinationDirectory, ".${destinationFile.name}.tmp")
        val normalizedTemporaryFile = File(destinationDirectory, ".${destinationFile.name}.normalized.tmp")
        var completed = false
        temporaryFile.delete()
        normalizedTemporaryFile.delete()

        var connection: HttpURLConnection? = null

        try
        {
            connection = URL(sourceUrl).openConnection() as HttpURLConnection
            connection.connectTimeout = NetworkTimeoutMilliseconds
            connection.readTimeout = NetworkTimeoutMilliseconds
            connection.requestMethod = "GET"

            val responseCode = connection.responseCode
            if (responseCode !in 200..299) {return DownloadResult.FAILED}
            val contentLength = connection.contentLength
            if (contentLength > 0 && contentLength.toLong() > maxDownloadBytes) {return DownloadResult.FAILED}

            connection.inputStream.use { inputStream ->
                temporaryFile.outputStream().use { outputStream ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    var totalBytes = 0L

                    while (true)
                    {
                        currentCoroutineContext().ensureActive()
                        val bytesRead = inputStream.read(buffer)
                        if (bytesRead < 0) {break}
                        totalBytes += bytesRead
                        if (totalBytes > maxDownloadBytes) {return DownloadResult.FAILED}
                        outputStream.write(buffer, 0, bytesRead)
                    }
                }
            }

            if (temporaryFile.length() == 0L) {return DownloadResult.FAILED}
            if (!normalizeMp4File(temporaryFile, normalizedTemporaryFile)) {return DownloadResult.MUX_FAILED}

            completed = cacheEvictionMutex.withLock {
                val currentMaxCacheBytes = SettingsLibrary.AnimatedAlbumCoverCacheLimitMb
                    .coerceIn(CacheLimitMinMb, CacheLimitMaxMb)
                    .toLong() * BytesPerMegabyte
                if (currentMaxCacheBytes <= 0L || normalizedTemporaryFile.length() > currentMaxCacheBytes)
                {
                    return@withLock false
                }
                if (destinationFile.exists()) {return@withLock false}
                val renamed = normalizedTemporaryFile.renameTo(destinationFile)
                if (renamed)
                {
                    destinationFile.setLastModified(System.currentTimeMillis())
                    evictCacheToLimit(destinationDirectory, currentMaxCacheBytes, protectedFile = destinationFile)
                }
                renamed
            }
            return if (completed) DownloadResult.SUCCESS else DownloadResult.FAILED
        }
        catch (cancellationException: CancellationException)
        {
            throw cancellationException
        }
        catch (_: Exception)
        {
            return DownloadResult.FAILED
        }
        finally
        {
            connection?.disconnect()
            temporaryFile.delete()
            if (!completed) {normalizedTemporaryFile.delete()}
        }
    }

    private suspend fun normalizeCachedMp4File(artworkFile: File): Boolean
    {
        val firstVideoSampleTimeUs = firstVideoSampleTimeUs(artworkFile) ?: return false
        if (firstVideoSampleTimeUs <= MaximumExpectedStartOffsetMicroseconds) {return true}

        val normalizedTemporaryFile = File(artworkFile.parentFile, ".${artworkFile.name}.normalized.tmp")
        val backupFile = File(artworkFile.parentFile, ".${artworkFile.name}.backup.tmp")
        normalizedTemporaryFile.delete()
        backupFile.delete()

        if (!normalizeMp4File(artworkFile, normalizedTemporaryFile)) {return artworkFile.isFile && artworkFile.length() > 0L}
        if (!artworkFile.renameTo(backupFile))
        {
            normalizedTemporaryFile.delete()
            return artworkFile.isFile && artworkFile.length() > 0L
        }

        if (!normalizedTemporaryFile.renameTo(artworkFile))
        {
            normalizedTemporaryFile.delete()
            backupFile.renameTo(artworkFile)
            return false
        }

        backupFile.delete()
        return true
    }

    private fun firstVideoSampleTimeUs(artworkFile: File): Long?
    {
        val extractor = MediaExtractor()

        try
        {
            extractor.setDataSource(artworkFile.absolutePath)

            for (trackIndex in 0 until extractor.trackCount)
            {
                val format = extractor.getTrackFormat(trackIndex)
                val mimeType = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (!mimeType.startsWith("video/")) {continue}

                extractor.selectTrack(trackIndex)
                return extractor.sampleTime.coerceAtLeast(0L)
            }

            return null
        }
        catch (_: Exception)
        {
            return null
        }
        finally
        {
            extractor.release()
        }
    }

    private suspend fun normalizeMp4File(sourceFile: File, destinationFile: File): Boolean
    {
        destinationFile.delete()

        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var wroteSample = false
        var stopSucceeded = true

        try
        {
            extractor.setDataSource(sourceFile.absolutePath)
            muxer = MediaMuxer(destinationFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            val muxerTrackIndexes = addSupportedTracks(extractor, muxer)
            if (muxerTrackIndexes.none { it >= 0 }) {return false}

            val trackStartTimesUs = LongArray(extractor.trackCount) { Long.MIN_VALUE }
            val sampleBuffer = ByteBuffer.allocate(maxSampleInputSize(extractor))
            val bufferInfo = MediaCodec.BufferInfo()

            muxer.start()
            muxerStarted = true

            while (true)
            {
                currentCoroutineContext().ensureActive()
                val sampleTrackIndex = extractor.sampleTrackIndex
                if (sampleTrackIndex < 0) {break}

                val muxerTrackIndex = muxerTrackIndexes[sampleTrackIndex]
                if (muxerTrackIndex < 0)
                {
                    extractor.advance()
                    continue
                }

                sampleBuffer.clear()
                val sampleSize = extractor.readSampleData(sampleBuffer, 0)
                if (sampleSize < 0) {break}

                val sampleTimeUs = extractor.sampleTime.coerceAtLeast(0L)
                if (trackStartTimesUs[sampleTrackIndex] == Long.MIN_VALUE)
                {
                    trackStartTimesUs[sampleTrackIndex] = sampleTimeUs
                }

                bufferInfo.set(
                    0,
                    sampleSize,
                    (sampleTimeUs - trackStartTimesUs[sampleTrackIndex]).coerceAtLeast(0L),
                    if (extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0)
                    {
                        MediaCodec.BUFFER_FLAG_KEY_FRAME
                    }
                    else
                    {
                        0
                    }
                )
                muxer.writeSampleData(muxerTrackIndex, sampleBuffer, bufferInfo)
                wroteSample = true

                extractor.advance()
            }
        }
        catch (cancellationException: CancellationException)
        {
            throw cancellationException
        }
        catch (_: Exception)
        {
            wroteSample = false
        }
        finally
        {
            extractor.release()
            if (muxerStarted)
            {
                stopSucceeded = runCatching { muxer?.stop() }.isSuccess
            }
            muxer?.release()
        }

        if (!wroteSample || !stopSucceeded || destinationFile.length() == 0L)
        {
            destinationFile.delete()
            return false
        }

        return true
    }

    private fun addSupportedTracks(extractor: MediaExtractor, muxer: MediaMuxer): IntArray
    {
        val muxerTrackIndexes = IntArray(extractor.trackCount) { -1 }

        for (trackIndex in 0 until extractor.trackCount)
        {
            val format = extractor.getTrackFormat(trackIndex)
            val mimeType = format.getString(MediaFormat.KEY_MIME) ?: continue
            if (!mimeType.startsWith("video/")) {continue}

            muxerTrackIndexes[trackIndex] = muxer.addTrack(format)
            extractor.selectTrack(trackIndex)
        }

        return muxerTrackIndexes
    }

    private fun maxSampleInputSize(extractor: MediaExtractor): Int
    {
        var maxSampleInputSize = DefaultSampleBufferBytes

        for (trackIndex in 0 until extractor.trackCount)
        {
            val format = extractor.getTrackFormat(trackIndex)
            if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE))
            {
                maxSampleInputSize = maxOf(
                    maxSampleInputSize,
                    format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).coerceAtMost(MaximumArtworkBytes.toInt())
                )
            }
        }

        return maxSampleInputSize
    }
}
