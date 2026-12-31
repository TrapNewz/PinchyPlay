// Only for trying things out: with -PtryBreaks=2 the app acts as if YouTube refused the first
// two loads of a video, 15 and 30 seconds after they began. With -PtryRefused=1 it acts as if
// YouTube took it for a bot at every video, and doesn't ask for any. With -PtryTimes=1 it only
// writes the log, with the times since the tap: adb logcat -s PinchyPlay. Without them nothing of
// this is in the app.

package com.trapnewz.rusttube

import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource

@OptIn(UnstableApi::class)
object Trial {
    private var loads = 0

    val isRefused get() = BuildConfig.TRY_REFUSED > 0

    inline fun note(words: () -> String) {
        if (BuildConfig.TRY_BREAKS > 0 || BuildConfig.TRY_TIMES > 0) Log.i("PinchyPlay", words())
    }

    fun breaking(web: DataSource.Factory): DataSource.Factory {
        if (BuildConfig.TRY_BREAKS == 0) return web
        loads++
        if (loads > BuildConfig.TRY_BREAKS) return web
        val end = SystemClock.elapsedRealtime() + loads * 15_000L
        return DataSource.Factory { Breaking(web.createDataSource(), end) }
    }

    private class Breaking(private val web: DataSource, private val end: Long) : DataSource by web {
        override fun open(spec: DataSpec): Long {
            if (SystemClock.elapsedRealtime() > end) throw HttpDataSource.InvalidResponseCodeException(403, "Tried out", null, emptyMap(), spec, ByteArray(0))
            return web.open(spec)
        }
    }
}
