package dev.heartline.app

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.plus

/**
 * The first value at once, then at most one every [periodMs], always ending on the latest. Database tables announce
 * every write, and a sync or live heart rate writes many times a second; the screens only need the latest state.
 */
fun <T> Flow<T>.throttleLatest(periodMs: Long): Flow<T> = conflate().transform { emit(it); delay(periodMs) }

/**
 * The latest value of something worked out from the database, starting from [first]. All of it runs off the main thread,
 * starting included: the app keeps some sixty of these, and starting them there held up the first frame.
 */
fun <T> Flow<T>.kept(scope: CoroutineScope, first: T): StateFlow<T> = distinctUntilChanged().stateIn(scope + Dispatchers.Default, SharingStarted.Eagerly, first)

/** Set in the owner's builds (HeartlineApp): [perfLog] writes to the log. */
@Volatile internal var perfLogging = false

/** Logs how long a piece of work took (the owner's builds), when it took long enough to notice or [always]; `adb logcat -s HLPerf`. */
internal fun perfLog(what: String, startNanos: Long, always: Boolean = false) {
    val ms = (System.nanoTime() - startNanos) / 1_000_000
    if (perfLogging && (always || ms >= 10)) Log.d("HLPerf", "$what $ms ms")
}
