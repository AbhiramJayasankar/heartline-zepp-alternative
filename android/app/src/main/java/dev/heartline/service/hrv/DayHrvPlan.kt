package dev.heartline.service.hrv

/**
 * When to try the next daytime HRV check.
 *
 * After a clean reading nothing runs for the chosen interval ([afterClean]). Then checks run, each as soon as the watch
 * has counted no steps for [STEP_QUIET_S], until one is clean. A check that fails while you stayed put is tried again
 * straight away: some wrist movement is normal when sitting, and the next one may get enough clean beats. One you
 * walked during (the watch counted steps) backs off 2, then 4 minutes. After [TRIES] in a row without a clean one, it
 * gives up for [GIVE_UP_S], an hour (since 0.7.2: seven tries back to back kept the watch recording through a run-walk).
 * A check you stop waits the hour too ([afterStop]).
 *
 * A check that ends after its first 20 s because the wrist wasn't still ([DayCheckGate]) is a scout, not a try: it
 * waits [SCOUT_RETRY_S] and doesn't count towards [TRIES] ([afterMoving]). A desk day of typing then costs a 20 s
 * scout every 10 minutes instead of three 2-minute checks back to back and an hour's pause.
 */
data class DayHrvPlan(val nextAt: Long = 0L, val walkingFails: Int = 0, val stillFails: Int = 0, val tries: Int = 0, val gaveUp: Boolean = false,
                      val scouting: Boolean = false) {
    fun afterClean(at: Long, everyS: Long) = DayHrvPlan(nextAt = at + everyS)

    /** A check that wasn't clean, ending at [at]; [walked] when the watch counted steps during it. */
    fun afterFail(at: Long, walked: Boolean, @Suppress("UNUSED_PARAMETER") everyS: Long): DayHrvPlan = when {
        tries + 1 >= TRIES -> DayHrvPlan(nextAt = at + GIVE_UP_S, gaveUp = true)
        walked -> (walkingFails + 1).let { n -> copy(nextAt = at + backoff(n), walkingFails = n, tries = tries + 1, gaveUp = false, scouting = false) }
        else -> copy(nextAt = at, walkingFails = 0, stillFails = stillFails + 1, tries = tries + 1, gaveUp = false, scouting = false)
    }

    /** A check that ended after its scout at [at] because the wrist was moving: the next one in [SCOUT_RETRY_S]. */
    fun afterMoving(at: Long) = copy(nextAt = at + SCOUT_RETRY_S, walkingFails = 0, gaveUp = false, scouting = true)

    /** A check you stopped, at [at]: none for an hour. */
    fun afterStop(at: Long) = DayHrvPlan(nextAt = at + GIVE_UP_S, gaveUp = true)

    /** Waiting out a back-off after walking (as opposed to the interval after a clean reading or giving up). */
    val backingOff: Boolean get() = walkingFails > 0

    /** The plan as text, kept so that a reconnect or an app update doesn't start the tries again ([resume]). */
    fun encode(): String = listOf(nextAt, walkingFails, stillFails, tries, if (gaveUp) 1 else 0, if (scouting) 1 else 0).joinToString(",")

    companion object {
        /** The watch must have counted no new steps for this long before a check starts. */
        const val STEP_QUIET_S = 60L
        /** Checks that may fail in a row before it waits [GIVE_UP_S]. */
        const val TRIES = 3
        const val GIVE_UP_S = 3600L
        const val MAX_BACKOFF_S = 16 * 60L
        /** After a scout that found the wrist moving (8 to 10 minutes was the spacing the research suggested). */
        const val SCOUT_RETRY_S = 600L

        /**
         * The plan to carry on with at [now]: the [stored] one while it is between failed checks or waiting after them,
         * otherwise the interval after the last clean reading ([lastClean], null for none in the last day). Each
         * connection makes a new engine, and one that began afresh ran three more checks on every reconnect, through
         * the hour it should have waited (22 Dec 2026: five in 15 minutes, with the watch lying on a desk).
         */
        fun resume(stored: String?, lastClean: Long?, everyS: Long, now: Long): DayHrvPlan {
            val n = stored?.split(',')?.map { it.toLongOrNull() }.orEmpty()
            val p = if (n.size == 6 && n.all { it != null }) DayHrvPlan(n[0]!!, n[1]!!.toInt(), n[2]!!.toInt(), n[3]!!.toInt(), n[4] == 1L, n[5] == 1L) else null
            // No wait after a failed check is longer than an hour, so one further off is from a clock that was wrong.
            // One that ended over an hour ago belongs to a run of tries that is long over.
            val current = p != null && (p.gaveUp || p.scouting || p.tries > 0) && p.nextAt - now in -GIVE_UP_S..GIVE_UP_S
            return if (current) p!! else DayHrvPlan(nextAt = lastClean?.let { it + everyS } ?: 0L)
        }

        /** The n-th back-off: 2, 4, 8, then 16 minutes. */
        fun backoff(n: Int): Long = minOf(MAX_BACKOFF_S, 120L shl (n - 1).coerceIn(0, 8))
    }
}
