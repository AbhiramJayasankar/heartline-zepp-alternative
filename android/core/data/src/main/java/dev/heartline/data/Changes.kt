package dev.heartline.data

/**
 * Which times each write to a table touched, so that whoever shows a stretch of time reads again only when that stretch
 * changed, and only from where it changed. A sync writes the last few minutes; without this every open page and the 40-day
 * figures read all their rows again each time.
 */
internal class Changes {
    private class Write(val version: Long, val from: Double, val to: Double)
    private val writes = ArrayDeque<Write>()

    fun note(version: Long, span: ClosedFloatingPointRange<Double>) = synchronized(writes) {
        writes.addLast(Write(version, span.start, span.endInclusive))
        if (writes.size > KEPT) writes.removeFirst()
    }

    /** The earliest time in [from]..[to] written after version [seen]; null when nothing there was. */
    fun earliest(seen: Long, now: Long, from: Double, to: Double): Double? = synchronized(writes) {
        if (now == seen) return null
        // Older than what is kept: anything may have changed.
        if (writes.isEmpty() || writes.first().version > seen + 1) return from
        writes.filter { it.version > seen && it.from <= to && it.to >= from }.minOfOrNull { maxOf(it.from, from) }
    }

    companion object {
        val EVERYTHING = -Double.MAX_VALUE..Double.MAX_VALUE
        private const val KEPT = 512
    }
}

/** The span of times in [this], for [Changes]; null when empty. */
internal inline fun <T> List<T>.span(ts: (T) -> Number): ClosedFloatingPointRange<Double>? =
    if (isEmpty()) null else minOf { ts(it).toDouble() }..maxOf { ts(it).toDouble() }

/** How many of these rows, in time order, are before [time]. */
internal inline fun <T> List<T>.before(time: Double, ts: (T) -> Number): Int {
    var low = 0; var high = size
    while (low < high) { val mid = (low + high) ushr 1; if (ts(this[mid]).toDouble() < time) low = mid + 1 else high = mid }
    return low
}
