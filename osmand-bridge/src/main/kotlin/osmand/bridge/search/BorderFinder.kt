package osmand.bridge.search

import gnu.trove.list.array.TIntArrayList
import net.osmand.ResultMatcher
import net.osmand.binary.BinaryMapDataObject
import net.osmand.binary.BinaryMapIndexReader
import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.abs
import kotlin.math.ceil

/** Какая граница: значение `admin_level` в OSM. Порядок — от главной. */
enum class BorderKind(val adminLevel: String) { COUNTRY("2"), REGION("4") }

/** Кусок границы: точки в 31-битной сетке. */
class BorderLine(val kind: BorderKind, val x31: IntArray, val y31: IntArray)

/** Границы стран и регионов из файлов `.obf` — те же линии OSM, что рисует карта. */
class BorderFinder : Closeable {
    private var readers: List<BinaryMapIndexReader> = emptyList()

    @Synchronized
    fun setMaps(files: List<File>) {
        close()
        readers = files.mapNotNull { f -> runCatching { BinaryMapIndexReader(RandomAccessFile(f, "r"), f) }.getOrNull() }
            .filter { r -> r.mapIndexes.isNotEmpty().also { if (!it) runCatching { r.close() } } }
    }

    private fun kind(types: IntArray?, o: BinaryMapDataObject): BorderKind? = types?.asSequence()?.mapNotNull { t ->
        o.mapIndex?.decodeType(t)?.takeIf { it.tag == "admin_level" }?.let { p -> BorderKind.entries.firstOrNull { it.adminLevel == p.value } }
    }?.firstOrNull()

    /**
     * Границы [kinds] в прямоугольнике (31-битная сетка) с подробностью масштаба [zoom]; null — прервано.
     * Одна и та же граница есть в картах по обе её стороны — берётся один раз; из карты мира (там она
     * грубее) — только там, где подробной нет. Куски сшиты в длинные линии ([joinBorders]).
     */
    @Synchronized
    fun find(left: Int, top: Int, right: Int, bottom: Int, zoom: Int, kinds: Set<BorderKind>, cancelled: () -> Boolean = { false }): List<BorderLine>? {
        val levels = kinds.map { it.adminLevel }.toSet()
        val accept = BinaryMapIndexReader.SearchFilter { types: TIntArrayList, index ->
            (0 until types.size()).any { i -> index.decodeType(types[i])?.let { it.tag == "admin_level" && it.value in levels } == true }
        }
        val out = ArrayList<BorderLine>()
        val rough = ArrayList<BorderLine>()
        var into = out
        val seen = HashSet<List<Int>>()
        val matcher = object : ResultMatcher<BinaryMapDataObject> {
            override fun publish(o: BinaryMapDataObject): Boolean {
                val n = o.pointsLength
                val k = kind(o.types, o) ?: kind(o.additionalTypes, o) ?: return false
                if (n < 2 || k !in kinds) return false
                val xs = IntArray(n) { o.getPoint31XTile(it) }; val ys = IntArray(n) { o.getPoint31YTile(it) }
                val fromStart = xs[0] < xs[n - 1] || xs[0] == xs[n - 1] && ys[0] <= ys[n - 1]
                val (h1, h2) = if (fromStart) xs.contentHashCode() to ys.contentHashCode() else xs.reversedArray().contentHashCode() to ys.reversedArray().contentHashCode()
                if (seen.add(listOf(k.ordinal, n, h1, h2))) into += BorderLine(k, xs, ys)
                return false
            }
            override fun isCancelled() = cancelled()
        }
        for (r in readers) {
            if (cancelled()) return null
            into = if (r.isBasemap) rough else out
            runCatching { r.searchMapIndex(BinaryMapIndexReader.buildSearchRequest(left, right, top, bottom, zoom, accept, matcher)) }
                .onFailure { System.err.println("границы, ${r.file.name}: $it") }
        }
        if (cancelled()) return null
        return joinBorders(out + withoutNear(rough, out, 31 - zoom - 3), 1 shl (31 - zoom - 8).coerceAtLeast(0))
    }

    @Synchronized
    override fun close() { readers.forEach { runCatching { it.close() } }; readers = emptyList() }
}

/** Части линий [rough], рядом с которыми (клетка со стороной 2^[shift] и соседние) нет линии того же вида из [exact]. */
internal fun withoutNear(rough: List<BorderLine>, exact: List<BorderLine>, shift: Int): List<BorderLine> {
    if (rough.isEmpty() || exact.isEmpty()) return rough
    fun cell(x: Int, y: Int) = (x shr shift).toLong() shl 32 or (y shr shift).toLong()
    val taken = BorderKind.entries.associateWith { HashSet<Long>() }
    val size = 1.0 * (1 shl shift)
    for (l in exact) for (i in 1 until l.x31.size) {
        val dx = l.x31[i].toDouble() - l.x31[i - 1]; val dy = l.y31[i].toDouble() - l.y31[i - 1]
        val steps = ceil(maxOf(abs(dx), abs(dy)) / size).toInt().coerceIn(1, 10_000)
        for (k in 0..steps) taken.getValue(l.kind) += cell((l.x31[i - 1] + dx * k / steps).toInt(), (l.y31[i - 1] + dy * k / steps).toInt())
    }
    return rough.flatMap { l ->
        val busy = taken.getValue(l.kind)
        fun near(i: Int): Boolean {
            for (a in -1..1) for (b in -1..1) if (((l.x31[i] shr shift) + a).toLong() shl 32 or ((l.y31[i] shr shift) + b).toLong() in busy) return true
            return false
        }
        val parts = ArrayList<BorderLine>()
        var from = -1
        for (i in 0..l.x31.size) {
            val free = i < l.x31.size && !near(i)
            if (free && from < 0) from = i
            if (!free && from >= 0) { if (i - from > 1) parts += BorderLine(l.kind, l.x31.copyOfRange(from, i), l.y31.copyOfRange(from, i)); from = -1 }
        }
        parts
    }
}

/** Сшить куски одного вида в стыках, где сходятся ровно два конца; точки ближе [step] к предыдущей — убрать. */
internal fun joinBorders(lines: List<BorderLine>, step: Int): List<BorderLine> = lines.groupBy { it.kind }.flatMap { (kind, list) ->
    fun end(i: Int, last: Boolean) = list[i].let { l -> (if (last) l.x31.last() else l.x31[0]) to (if (last) l.y31.last() else l.y31[0]) }
    val ends = HashMap<Pair<Int, Int>, MutableList<Int>>()
    for (i in list.indices) for (last in listOf(false, true)) ends.getOrPut(end(i, last)) { ArrayList(2) } += i
    val used = BooleanArray(list.size)
    list.indices.mapNotNull { start ->
        if (used[start]) return@mapNotNull null
        used[start] = true
        val chain = ArrayDeque(listOf(start to true)) // кусок и «по ходу ли он»
        fun grow(forward: Boolean) {
            while (true) {
                val (i, along) = if (forward) chain.last() else chain.first()
                val at = end(i, forward == along)
                val next = ends.getValue(at).takeIf { it.size == 2 }?.firstOrNull { !used[it] } ?: return
                used[next] = true
                val startsHere = end(next, false) == at
                if (forward) chain.addLast(next to startsHere) else chain.addFirst(next to !startsHere)
            }
        }
        grow(true); grow(false)
        val xs = ArrayList<Int>(); val ys = ArrayList<Int>()
        for ((i, along) in chain) {
            val l = list[i]
            for (k in if (along) l.x31.indices else l.x31.indices.reversed()) {
                if (xs.isNotEmpty() && abs(l.x31[k].toLong() - xs.last()) < step && abs(l.y31[k].toLong() - ys.last()) < step) continue
                xs += l.x31[k]; ys += l.y31[k]
            }
        }
        // конец линии — точно на месте
        val (li, la) = chain.last(); val (ex, ey) = end(li, la)
        if (xs.last() != ex || ys.last() != ey) { xs += ex; ys += ey }
        if (xs.size < 2) null else BorderLine(kind, xs.toIntArray(), ys.toIntArray())
    }
}
