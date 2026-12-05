package yos.music.player.ui.theme

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File

class SfntInfoTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun read_acceptsStaticTrueTypeAndOpenTypeHeaders() {
        val ttf = writeFont("static.ttf", buildSfnt(0x00010000, tables = listOf("head" to ByteArray(4))))
        val otf = writeFont("static.otf", buildSfnt(0x4F54544F, tables = listOf("CFF " to ByteArray(4))))
        val apple = writeFont("apple.ttf", buildSfnt(0x74727565, tables = listOf("head" to ByteArray(4))))

        assertFalse(SfntInfo.read(ttf)!!.hasWeightAxis)
        assertFalse(SfntInfo.read(otf)!!.hasWeightAxis)
        assertFalse(SfntInfo.read(apple)!!.hasWeightAxis)
    }

    @Test
    fun read_detectsWeightAxisInFvarTable() {
        val withWght = writeFont(
            "var-wght.ttf",
            buildSfnt(0x00010000, tables = listOf("fvar" to buildFvar("wdth", "wght")))
        )
        val withoutWght = writeFont(
            "var-wdth.ttf",
            buildSfnt(0x00010000, tables = listOf("fvar" to buildFvar("wdth", "opsz")))
        )

        assertTrue(SfntInfo.read(withWght)!!.hasWeightAxis)
        assertFalse(SfntInfo.read(withoutWght)!!.hasWeightAxis)
    }

    @Test
    fun read_inspectsFirstFontInTrueTypeCollection() {
        val inner = buildSfnt(0x00010000, tables = listOf("fvar" to buildFvar("wght")), baseOffset = 16)
        val ttc = ByteArrayOutputStream().apply {
            DataOutputStream(this).use { out ->
                out.writeBytes("ttcf")
                out.writeShort(1)
                out.writeShort(0)
                out.writeInt(1)
                out.writeInt(16)
                out.write(inner)
            }
        }.toByteArray()

        val info = SfntInfo.read(writeFont("collection.ttc", ttc))
        assertNotNull(info)
        assertTrue(info!!.hasWeightAxis)
    }

    @Test
    fun read_rejectsNonFontsAndCorruptHeaders() {
        val text = writeFont("not-a-font.txt", "hello world".toByteArray())
        val empty = writeFont("empty.ttf", ByteArray(0))
        val zeroTables = writeFont("zero-tables.ttf", buildSfnt(0x00010000, tables = emptyList()))
        val emptyTtc = writeFont("empty.ttc", ByteArrayOutputStream().apply {
            DataOutputStream(this).use { out ->
                out.writeBytes("ttcf")
                out.writeShort(1)
                out.writeShort(0)
                out.writeInt(0)
            }
        }.toByteArray())

        assertNull(SfntInfo.read(text))
        assertNull(SfntInfo.read(empty))
        assertNull(SfntInfo.read(zeroTables))
        assertNull(SfntInfo.read(emptyTtc))
    }

    @Test
    fun read_malformedFvarFallsBackToStaticFont() {
        // fvar points past EOF, so axis parsing fails, but the sfnt header itself is valid.
        val malformedFvar = writeFont(
            "bad-fvar.ttf",
            buildSfnt(0x00010000, tables = listOf("fvar" to ByteArray(2)))
        )

        val info = SfntInfo.read(malformedFvar)
        assertNotNull(info)
        assertFalse(info!!.hasWeightAxis)
    }

    @Test
    fun containsArabic_matchesArabicBlocksAndSkipsLatinOrCjk() {
        assertTrue(LyricFonts.containsArabic("الليل هادئ"))
        assertTrue(LyricFonts.containsArabic("سأبقى هنا Tonight حتى الصباح"))
        assertTrue(LyricFonts.containsArabic("\u08A0")) // Arabic Extended-A
        assertTrue(LyricFonts.containsArabic("\uFE8E")) // Arabic Presentation Forms-B
        assertFalse(LyricFonts.containsArabic("Paper lanterns drifting over the bay"))
        assertFalse(LyricFonts.containsArabic("夜の星が光る"))
        assertFalse(LyricFonts.containsArabic(""))
    }

    @Test
    fun read_bundledNotoSansArabicHasWeightAxis() {
        val bundled = File("src/main/res/font/noto_sans_arabic.ttf").takeIf { it.exists() }
            ?: File("app/src/main/res/font/noto_sans_arabic.ttf")
        assertTrue("Bundled Arabic font should exist at ${bundled.path}", bundled.exists())

        val info = SfntInfo.read(bundled)
        assertNotNull(info)
        assertTrue(info!!.hasWeightAxis)
    }

    private fun writeFont(name: String, bytes: ByteArray): File =
        tempFolder.newFile(name).apply { writeBytes(bytes) }

    private fun buildSfnt(
        sfntVersion: Int,
        tables: List<Pair<String, ByteArray>>,
        baseOffset: Int = 0
    ): ByteArray {
        val headerSize = 12 + tables.size * 16
        var offset = baseOffset + headerSize
        return ByteArrayOutputStream().apply {
            DataOutputStream(this).use { out ->
                out.writeInt(sfntVersion)
                out.writeShort(tables.size)
                out.writeShort(0)
                out.writeShort(0)
                out.writeShort(0)
                for ((tag, data) in tables) {
                    out.writeBytes(tag)
                    out.writeInt(0) // checksum
                    out.writeInt(offset)
                    out.writeInt(data.size)
                    offset += data.size
                }
                for ((_, data) in tables) {
                    out.write(data)
                }
            }
        }.toByteArray()
    }

    private fun buildFvar(vararg axisTags: String): ByteArray =
        ByteArrayOutputStream().apply {
            DataOutputStream(this).use { out ->
                out.writeShort(1) // majorVersion
                out.writeShort(0) // minorVersion
                out.writeShort(16) // axesArrayOffset
                out.writeShort(2) // reserved
                out.writeShort(axisTags.size) // axisCount
                out.writeShort(20) // axisSize
                out.writeShort(0) // instanceCount
                out.writeShort(4) // instanceSize
                for (tag in axisTags) {
                    out.writeBytes(tag)
                    out.write(ByteArray(16)) // min/default/max/flags/nameID
                }
            }
        }.toByteArray()
}
