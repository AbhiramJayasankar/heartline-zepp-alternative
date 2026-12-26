package dev.heartline.app.health

import dev.heartline.data.HeartlineDatabase
import java.util.BitSet

/** A set of minutes since [first] (minutes since 1970), a bit each: weeks of them take a few kilobytes. */
class MinuteSet(private val first: Long) {
    private val bits = BitSet()
    fun add(minute: Long) { val i = minute - first; if (i in 0..5_000_000) bits.set(i.toInt()) }
    operator fun contains(minute: Long): Boolean { val i = minute - first; return i in 0..5_000_000 && bits.get(i.toInt()) }
    val size: Int get() = bits.cardinality()
    /** Stretches of the set in seconds, joined across gaps of up to [gapMin] minutes. */
    fun spans(gapMin: Int): List<Pair<Double, Double>> {
        val out = ArrayList<Pair<Double, Double>>(); var a = bits.nextSetBit(0)
        while (a >= 0) {
            var b = bits.nextClearBit(a)
            while (true) { val n = bits.nextSetBit(b); if (n < 0 || n - b > gapMin) break; b = bits.nextClearBit(n) }
            out += (first + a) * 60.0 to (first + b) * 60.0
            a = bits.nextSetBit(b)
        }
        return out
    }
}
class SleepMinutes(val asleep: MinuteSet, val awake: MinuteSet)

/** Which minutes from [from] to [to] (epoch seconds) were asleep and which awake with the watch on. */
suspend fun sleepMinutes(db: HeartlineDatabase, from: Double, to: Double): SleepMinutes {
    val first = (from / 60).toLong(); val asleep = MinuteSet(first); val awake = MinuteSet(first)
    // From a day earlier, so the watch's "same as before" minute codes resolve to a state.
    db.activity.scan(from - 86_400, to) { ts, state, _, _ -> if (ts >= from) { if (state.startsWith("sleep_")) asleep.add(ts / 60) else if (state == "idle" || state == "active") awake.add(ts / 60) } }
    return SleepMinutes(asleep, awake)
}
