package yos.music.player.ui.theme

import android.content.Context
import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontStyle
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import yos.music.player.R
import yos.music.player.data.libraries.SettingsLibrary
import java.io.File
import java.io.RandomAccessFile
import android.graphics.fonts.FontFamily as PlatformFontFamily
import androidx.compose.ui.text.font.Typeface as ComposeTypeface

/**
 * Fonts for the lyrics view.
 *
 * The rest of the app uses the system font, and lyrics do too unless the user picks a font file
 * in Lyric Display settings. Arabic is the exception: stock Android only has Noto Naskh Arabic in
 * Regular and Bold, which looks out of place next to heavy sans-serif lyrics. On Android 10+ the
 * lyrics font gets a fallback chain of [the picked font] -> [Arabic font] -> system sans-serif, so
 * each glyph comes from the first font that has it.
 */
object LyricFonts {
    private const val TAG = "LyricFonts"
    private const val DIR = "lyric_fonts"

    // Larger files are almost certainly not fonts. SF Pro's variable TTF is about 25 MB.
    private const val MAX_FONT_BYTES = 64L * 1024 * 1024

    const val ARABIC_BUILTIN = "Builtin"
    const val ARABIC_SYSTEM = "System"
    const val ARABIC_CUSTOM = "Custom"

    enum class Slot(val fileName: String) { Primary("primary"), Arabic("arabic") }

    @Suppress("StaticFieldLeak") // application context
    private var appContext by mutableStateOf<Context?>(null)

    private val fileLock = Mutex()

    // Bumped when a font file is replaced, since the setting may keep the same display name.
    private var fileRevision by mutableIntStateOf(0)

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    private val families by derivedStateOf {
        fileRevision
        val context = appContext
        val primary = if (context != null && SettingsLibrary.LyricFontName.isNotEmpty()) {
            fontFile(context, Slot.Primary).takeIf { it.exists() }
        } else null
        val arabic = when (SettingsLibrary.LyricArabicFont) {
            ARABIC_SYSTEM -> ArabicSource.System
            ARABIC_CUSTOM -> context?.let { fontFile(it, Slot.Arabic) }?.takeIf { it.exists() }
                ?.let { ArabicSource.File(it) } ?: ArabicSource.System
            else -> ArabicSource.Builtin
        }
        Families(context, primary, arabic)
    }

    /**
     * The lyrics font family at [weight]. Cached, so repeated calls return an equal object.
     *
     * When no custom primary font is set, CustomFallbackBuilder puts custom families ahead of the
     * system sans-serif fallback, which would apply the Arabic font's vertical metrics (and any
     * non-Arabic glyphs in a custom Arabic font) to Latin lines too. Passing
     * [includeArabicFallback] = false for lines without Arabic characters keeps them on
     * [FontFamily.Default].
     */
    fun family(weight: FontWeight, includeArabicFallback: Boolean = true): FontFamily {
        val current = families
        if (!includeArabicFallback && !current.hasPrimary) return FontFamily.Default
        return current.get(weight.weight)
    }

    /** Returns true if [text] contains any Arabic-script character. */
    fun containsArabic(text: CharSequence): Boolean {
        for (i in 0 until text.length) {
            val code = text[i].code
            if (code in 0x0600..0x06FF ||
                code in 0x0750..0x077F ||
                code in 0x08A0..0x08FF ||
                code in 0xFB50..0xFDFF ||
                code in 0xFE70..0xFEFF
            ) {
                return true
            }
        }
        return false
    }

    /** Whether [slot] currently has a custom font file loaded on disk. */
    fun hasCustomFont(slot: Slot): Boolean = when (slot) {
        Slot.Primary -> families.hasPrimary
        Slot.Arabic -> families.hasCustomArabic
    }

    /** Whether the Arabic font choice has any effect on this device. */
    val supportsArabicFallback: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    private fun fontFile(context: Context, slot: Slot) =
        File(File(context.filesDir, DIR), slot.fileName)

    /**
     * Copies the font at [uri] into app storage for [slot] and updates the matching settings
     * atomically under [fileLock]. Returns its display name, or null if it can't be read or isn't
     * a font Android can load.
     */
    suspend fun importFont(context: Context, uri: Uri, slot: Slot): String? =
        fileLock.withLock {
            withContext(Dispatchers.IO) {
                val target = fontFile(context, slot)
                val temp = File(target.parentFile, "${slot.fileName}.tmp")
                try {
                    target.parentFile?.mkdirs()
                    val input = context.contentResolver.openInputStream(uri) ?: return@withContext null
                    val copied = input.use { stream ->
                        temp.outputStream().use { out -> copyAtMost(stream, out, MAX_FONT_BYTES) }
                    }
                    if (!copied || !isLoadableFont(temp)) {
                        temp.delete()
                        return@withContext null
                    }
                    val name = displayName(context, uri)?.takeIf { it.isNotBlank() }
                        ?: uri.lastPathSegment?.takeIf { it.isNotBlank() }
                        ?: slot.fileName
                    // Swap in a new inode instead of writing over the old file, which may still be
                    // memory-mapped by a typeface in use.
                    if (!temp.renameTo(target)) {
                        temp.delete()
                        return@withContext null
                    }
                    withContext(Dispatchers.Main + NonCancellable) {
                        when (slot) {
                            Slot.Primary -> SettingsLibrary.LyricFontName = name
                            Slot.Arabic -> {
                                SettingsLibrary.LyricArabicFontName = name
                                SettingsLibrary.LyricArabicFont = ARABIC_CUSTOM
                            }
                        }
                        fileRevision++
                    }
                    name
                } catch (e: CancellationException) {
                    temp.delete()
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Couldn't import font from $uri", e)
                    temp.delete()
                    null
                }
            }
        }

    /**
     * Deletes the font file for [slot] and resets the matching settings atomically under
     * [fileLock]. For [Slot.Arabic], [arabicMode] sets whether to fall back to [ARABIC_BUILTIN]
     * or [ARABIC_SYSTEM].
     */
    suspend fun clearFont(
        context: Context,
        slot: Slot,
        arabicMode: String = ARABIC_SYSTEM
    ) {
        fileLock.withLock {
            coroutineContext.ensureActive()
            withContext(NonCancellable) {
                withContext(Dispatchers.IO) { fontFile(context, slot).delete() }
                withContext(Dispatchers.Main) {
                    when (slot) {
                        Slot.Primary -> SettingsLibrary.LyricFontName = ""
                        Slot.Arabic -> {
                            SettingsLibrary.LyricArabicFont = arabicMode
                            SettingsLibrary.LyricArabicFontName = ""
                        }
                    }
                    fileRevision++
                }
            }
        }
    }

    private fun copyAtMost(
        input: java.io.InputStream,
        output: java.io.OutputStream,
        limit: Long
    ): Boolean {
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) return total > 0
            total += read
            if (total > limit) return false
            output.write(buffer, 0, read)
        }
    }

    private fun displayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
    }.getOrNull()

    private fun isLoadableFont(file: File): Boolean {
        if (SfntInfo.read(file) == null) return false
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                Font.Builder(file).build()
                true
            } else {
                // API 26+ returns Typeface.DEFAULT for a bad file; older versions throw.
                Typeface.createFromFile(file) != Typeface.DEFAULT
            }
        } catch (e: Exception) {
            false
        }
    }

    private sealed interface ArabicSource {
        data object Builtin : ArabicSource
        data object System : ArabicSource
        data class File(val file: java.io.File) : ArabicSource
    }

    private class Families(
        private val context: Context?,
        private val primary: File?,
        private val arabic: ArabicSource
    ) {
        private val cache = HashMap<Int, FontFamily>()
        val hasPrimary: Boolean get() = primary != null
        val hasCustomArabic: Boolean get() = arabic is ArabicSource.File
        private val primaryVariable by lazy { primary?.let { SfntInfo.read(it)?.hasWeightAxis } == true }
        private val arabicVariable by lazy {
            (arabic as? ArabicSource.File)?.file?.let { SfntInfo.read(it)?.hasWeightAxis } == true
        }

        fun get(weight: Int): FontFamily = synchronized(cache) {
            cache.getOrPut(weight) {
                try {
                    build(weight)
                } catch (e: Exception) {
                    Log.w(TAG, "Couldn't build lyrics font at weight $weight", e)
                    FontFamily.Default
                }
            }
        }

        private fun build(weight: Int): FontFamily {
            val typeface = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                fallbackChain(weight)
            } else {
                primary?.let { legacyTypeface(it, primaryVariable, weight) }
            }
            return typeface?.let { FontFamily(ComposeTypeface(it)) } ?: FontFamily.Default
        }

        @RequiresApi(Build.VERSION_CODES.Q)
        private fun fallbackChain(weight: Int): Typeface? {
            val chain = ArrayList<PlatformFontFamily>(2)
            primary?.let { chain += PlatformFontFamily.Builder(fileFont(it, primaryVariable, weight)).build() }
            arabicFont(weight)?.let { chain += PlatformFontFamily.Builder(it).build() }
            if (chain.isEmpty()) return null
            return Typeface.CustomFallbackBuilder(chain[0])
                .apply { for (i in 1 until chain.size) addCustomFallback(chain[i]) }
                .setSystemFallback("sans-serif")
                .setStyle(FontStyle(weight, FontStyle.FONT_SLANT_UPRIGHT))
                .build()
        }

        @RequiresApi(Build.VERSION_CODES.Q)
        private fun arabicFont(weight: Int): Font? = when (arabic) {
            ArabicSource.System -> null
            ArabicSource.Builtin -> context?.let {
                Font.Builder(it.resources, R.font.noto_sans_arabic)
                    .setFontVariationSettings("'wght' $weight")
                    .setWeight(weight)
                    .build()
            }
            is ArabicSource.File -> fileFont(arabic.file, arabicVariable, weight)
        }

        /**
         * A variable font is set to [weight] on its wght axis. A static font keeps the weight from
         * its own metadata, so Android fakes bold when a heavier weight is asked for.
         */
        @RequiresApi(Build.VERSION_CODES.Q)
        private fun fileFont(file: File, variable: Boolean, weight: Int): Font =
            Font.Builder(file).apply {
                if (variable) {
                    setFontVariationSettings("'wght' $weight")
                    setWeight(weight)
                }
            }.build()

        private fun legacyTypeface(file: File, variable: Boolean, weight: Int): Typeface {
            if (variable && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Typeface.Builder(file)
                    .setFontVariationSettings("'wght' $weight")
                    .setWeight(weight)
                    .build()
                    ?.let { return it }
            }
            val base = Typeface.createFromFile(file)
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                Typeface.create(base, weight, false)
            } else {
                Typeface.create(base, if (weight >= 600) Typeface.BOLD else Typeface.NORMAL)
            }
        }
    }
}

/** The few facts about a font file that [LyricFonts] needs, read from its sfnt table directory. */
internal class SfntInfo private constructor(val hasWeightAxis: Boolean) {
    companion object {
        private const val TTC = 0x74746366 // 'ttcf'
        private const val TRUE_TYPE = 0x00010000
        private const val OPEN_TYPE = 0x4F54544F // 'OTTO'
        private const val APPLE_TRUE_TYPE = 0x74727565 // 'true'
        private const val FVAR = 0x66766172 // 'fvar'
        private const val WGHT = 0x77676874 // 'wght'

        /** Returns null if [file] isn't a TrueType, OpenType or TrueType collection font. */
        fun read(file: File): SfntInfo? = try {
            RandomAccessFile(file, "r").use { read(it) }
        } catch (e: Exception) {
            null
        }

        private fun read(raf: RandomAccessFile): SfntInfo? {
            var fontOffset = 0L
            var tag = raf.readInt()
            if (tag == TTC) {
                // Collection: Android loads the first font, so inspect that one.
                raf.seek(8)
                val numFonts = raf.readInt().toLong() and 0xFFFFFFFFL
                if (numFonts == 0L) return null
                fontOffset = raf.readInt().toLong() and 0xFFFFFFFFL
                raf.seek(fontOffset)
                tag = raf.readInt()
            }
            if (tag != TRUE_TYPE && tag != OPEN_TYPE && tag != APPLE_TRUE_TYPE) return null
            val numTables = raf.readUnsignedShort()
            if (numTables == 0 || numTables > 512) return null
            for (i in 0 until numTables) {
                raf.seek(fontOffset + 12 + i * 16L)
                if (raf.readInt() != FVAR) continue
                raf.skipBytes(4) // checksum
                val fvarOffset = raf.readInt().toLong() and 0xFFFFFFFFL
                val hasWeight = runCatching { fvarHasWeight(raf, fvarOffset) }.getOrDefault(false)
                return SfntInfo(hasWeightAxis = hasWeight)
            }
            return SfntInfo(hasWeightAxis = false)
        }

        private fun fvarHasWeight(raf: RandomAccessFile, offset: Long): Boolean {
            raf.seek(offset + 4) // majorVersion, minorVersion
            val axesArrayOffset = raf.readUnsignedShort()
            raf.skipBytes(2) // reserved
            val axisCount = raf.readUnsignedShort()
            val axisSize = raf.readUnsignedShort()
            if (axisCount > 64 || axisSize < 4) return false
            for (i in 0 until axisCount) {
                raf.seek(offset + axesArrayOffset + i.toLong() * axisSize)
                if (raf.readInt() == WGHT) return true
            }
            return false
        }
    }
}
