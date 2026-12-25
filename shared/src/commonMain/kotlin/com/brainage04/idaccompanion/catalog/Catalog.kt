package com.brainage04.idaccompanion.catalog

import androidx.compose.runtime.Immutable

/**
 * Packed catalog written by `scripts/pack_catalog.py`. All integers are big-endian.
 *
 * ```
 * u32 magic "IDAC"   u16 format (1)   u16 gameVersion
 * u16 poolCount      poolCount x { u16 byteLength, UTF-8 bytes }       pool[0] is ""
 * u16 entryCount     entryCount x {
 *     u8 kind  i32 id  u8 classMask
 *     u8 stringFieldCount  x { u8 key, u16 poolIndex }
 *     u8 intFieldCount     x { u8 key, i32 value }
 * }
 * ```
 */
private const val MAGIC = 0x49444143
private const val FORMAT = 1
private const val ABSENT_INT = Int.MIN_VALUE
private const val MAX_KEY = 32

enum class EntryKind { Course, Car, Music }

/** String field keys. Kept in step with the `F_*` constants in `pack_catalog.py`. */
object StrKey {
    const val TITLE = 1
    const val TITLE_JA = 2
    const val HAYSTACK = 3
    const val MAKER = 4
    const val DRIVE = 5
    const val TRANSMISSION = 6
    const val BASE_STYLE = 7
    const val CHARACTERS_JA = 8
    const val CHARACTERS_EN = 9
    const val COLORS = 10
    const val LOCATION_EN = 11
    const val WEATHER = 12
    const val DIRECTION = 13
    const val DESCRIPTION = 14
    const val ARTIST = 15
    const val LYRICIST = 16
    const val COMPOSER = 17
    const val VERSION = 18
    const val SECTIONS = 19
    const val STYLE_IDS = 20
    const val COLOR_HEX = 21
    const val TITLE_NORM = 22
}

/** Int field keys. Kept in step with the `I_*` constants in `pack_catalog.py`. */
object IntKey {
    const val LENGTH_M = 1
    const val DIFFICULTY = 2
    const val ORDER = 3
    const val OPPOSITE_COURSE = 4
}

/** Route classes in bit order, as in the packed `classMask`: style id `shr 16` is the index. */
object RouteClass {
    val codes = listOf("DH", "AR", "HC")
    fun bit(code: String): Int = 1 shl codes.indexOf(code).also { require(it >= 0) { "unknown class $code" } }
    fun codesIn(mask: Int): List<String> = codes.filter { mask and bit(it) != 0 }
}

class CatalogFormatException(message: String) : Exception(message)

class Catalog private constructor(
    val gameVersion: Int,
    private val pool: Array<String>,
    val size: Int,
    private val kinds: ByteArray,
    private val ids: IntArray,
    private val masks: ByteArray,
    private val strColumns: Array<IntArray?>,
    private val intColumns: Array<IntArray?>,
) {
    private val byKey: Map<Long, Int> = HashMap<Long, Int>(size * 2).also { map ->
        for (i in 0 until size) map[keyOf(EntryKind.entries[kinds[i].toInt()], ids[i])] = i
    }

    /** Every entry in catalog order. Built once. */
    val entries: List<CatalogEntry> = List(size) { CatalogEntry(this, it) }

    fun kind(index: Int): EntryKind = EntryKind.entries[kinds[index].toInt()]
    fun id(index: Int): Int = ids[index]
    fun classMask(index: Int): Int = masks[index].toInt()
    fun text(index: Int, key: Int): String = pool[strColumns[key]?.get(index) ?: 0]
    fun number(index: Int, key: Int): Int? = intColumns[key]?.get(index)?.takeIf { it != ABSENT_INT }

    fun find(kind: EntryKind, id: Int): CatalogEntry? = byKey[keyOf(kind, id)]?.let { entries[it] }

    /** Finds an entry by [CatalogEntry.key], the `kind ordinal:id` text. */
    fun findByKey(key: String): CatalogEntry? {
        val (kind, id) = key.split(':', limit = 2)
        return find(EntryKind.entries[kind.toInt()], id.toInt())
    }

    companion object {
        private fun keyOf(kind: EntryKind, id: Int): Long = (kind.ordinal.toLong() shl 32) or (id.toLong() and 0xFFFFFFFFL)

        fun parse(bytes: ByteArray): Catalog {
            val reader = Reader(bytes)
            if (reader.u32() != MAGIC) throw CatalogFormatException("not an IDAC catalog")
            val format = reader.u16()
            if (format != FORMAT) throw CatalogFormatException("unsupported catalog format $format")
            val gameVersion = reader.u16()
            val pool = Array(reader.u16()) { reader.utf8(reader.u16()) }
            val count = reader.u16()
            val kinds = ByteArray(count)
            val ids = IntArray(count)
            val masks = ByteArray(count)
            val strColumns = arrayOfNulls<IntArray>(MAX_KEY)
            val intColumns = arrayOfNulls<IntArray>(MAX_KEY)
            for (i in 0 until count) {
                kinds[i] = reader.u8().toByte()
                ids[i] = reader.i32()
                masks[i] = reader.u8().toByte()
                repeat(reader.u8()) {
                    val key = reader.u8()
                    val column = strColumns[key] ?: IntArray(count).also { strColumns[key] = it }
                    column[i] = reader.u16()
                }
                repeat(reader.u8()) {
                    val key = reader.u8()
                    val column = intColumns[key] ?: IntArray(count) { ABSENT_INT }.also { intColumns[key] = it }
                    column[i] = reader.i32()
                }
            }
            if (!reader.atEnd) throw CatalogFormatException("trailing bytes after the last entry")
            return Catalog(gameVersion, pool, count, kinds, ids, masks, strColumns, intColumns)
        }
    }

    private class Reader(private val bytes: ByteArray) {
        private var position = 0
        val atEnd get() = position == bytes.size

        fun u8(): Int = bytes[position++].toInt() and 0xFF
        fun u16(): Int = (u8() shl 8) or u8()
        fun i32(): Int = (u8() shl 24) or (u8() shl 16) or (u8() shl 8) or u8()
        fun u32(): Int = i32()
        fun utf8(length: Int): String = bytes.decodeToString(position, position + length).also { position += length }
    }
}

/** A row of the [Catalog]. Fields read straight from the packed columns. */
@Immutable
class CatalogEntry internal constructor(private val catalog: Catalog, val index: Int) {
    val kind: EntryKind get() = catalog.kind(index)
    val id: Int get() = catalog.id(index)
    val classCodes: List<String> get() = RouteClass.codesIn(catalog.classMask(index))
    val title: String get() = text(StrKey.TITLE)
    val titleJa: String get() = text(StrKey.TITLE_JA)

    /** Stable list key across catalog kinds. */
    val key: String get() = "${kind.ordinal}:$id"

    fun text(key: Int): String = catalog.text(index, key)
    fun number(key: Int): Int? = catalog.number(index, key)
    fun classMask(): Int = catalog.classMask(index)

    override fun equals(other: Any?): Boolean = other is CatalogEntry && other.catalog === catalog && other.index == index
    override fun hashCode(): Int = index
}
