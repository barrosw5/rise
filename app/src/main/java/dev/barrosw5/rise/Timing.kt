package dev.barrosw5.rise

import android.os.SystemClock
import android.util.Log

// Writes how long `block` took to Logcat (filter by the tag "RiseTiming"). Used around the
// database calls, to see on the real phone where the time goes.
inline fun <T> timed(label: String, block: () -> T): T {
    val start = SystemClock.elapsedRealtime()
    try {
        return block()
    } finally {
        Log.d("RiseTiming", "$label: ${SystemClock.elapsedRealtime() - start} ms")
    }
}
