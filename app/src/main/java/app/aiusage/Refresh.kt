package app.aiusage

import android.content.Context
import android.text.format.DateFormat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

object Refresh {
    private val mutex = Mutex()

    suspend fun all(c: Context) = mutex.withLock {
        for (s in Service.entries) {
            val prev = Store.load(c, s)
            val fresh = runCatching { Fetcher.fetch(c, s) }.getOrElse {
                ServiceUsage(prev?.signedIn ?: false, error = it.message ?: "Error", updatedAt = System.currentTimeMillis())
            }
            // On a failed refresh keep showing the last good numbers, with the error attached.
            val merged = if (fresh.error != null && fresh.signedIn && prev != null && prev.windows.isNotEmpty()) {
                prev.copy(error = fresh.error)
            } else fresh
            val withBilling = if (merged.signedIn && merged.nextPayment == null && prev?.signedIn == true)
                merged.copy(nextPayment = prev.nextPayment, costUsd = prev.costUsd) else merged
            Store.save(c, s, withBilling)
        }
        Store.setLastRefresh(c, System.currentTimeMillis())
        UsageWidget.updateAll(c)
    }
}

class RefreshWorker(c: Context, p: WorkerParameters) : CoroutineWorker(c, p) {
    override suspend fun doWork(): Result {
        Refresh.all(applicationContext)
        return Result.success()
    }
}

object Scheduler {
    private fun constraints() = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    fun ensurePeriodic(c: Context) {
        val req = PeriodicWorkRequestBuilder<RefreshWorker>(15, TimeUnit.MINUTES)
            .setConstraints(constraints())
            .build()
        WorkManager.getInstance(c).enqueueUniquePeriodicWork("refresh", ExistingPeriodicWorkPolicy.KEEP, req)
    }

    fun refreshNow(c: Context) {
        val req = OneTimeWorkRequestBuilder<RefreshWorker>().setConstraints(constraints()).build()
        WorkManager.getInstance(c).enqueueUniqueWork("refresh-now", ExistingWorkPolicy.REPLACE, req)
    }
}

object Fmt {
    fun pct(p: Double) = "${p.roundToInt().coerceAtLeast(0)}%"

    /** "2h 14m", "38m", or "Thu 09:00" when more than a day away. */
    fun resets(c: Context, at: Long?, now: Long = System.currentTimeMillis()): String? {
        at ?: return null
        val d = at - now
        if (d <= 0) return "now"
        val m = d / 60_000
        val h = m / 60
        return when {
            h >= 24 -> SimpleDateFormat("EEE", Locale.getDefault()).format(Date(at)) + " " + clock(c, at)
            h >= 1 -> "${h}h ${m % 60}m"
            else -> "${m.coerceAtLeast(1)}m"
        }
    }

    fun resetPhrase(r: String) = when {
        r == "now" -> "Resets now"
        r.first().isDigit() -> "Resets in $r"
        else -> "Resets $r"
    }

    fun clock(c: Context, t: Long): String = DateFormat.getTimeFormat(c).format(Date(t))

    fun ago(c: Context, t: Long, now: Long = System.currentTimeMillis()): String {
        if (t <= 0) return "Never updated"
        val m = (now - t) / 60_000
        return when {
            m < 1 -> "Updated just now"
            m < 60 -> "Updated $m min ago"
            else -> "Updated " + clock(c, t)
        }
    }

    fun shortLabel(l: String) = when {
        l == "5-hour" -> "5 hr"
        l == "Weekly" -> "Week"
        l.startsWith("Weekly · ") -> l.removePrefix("Weekly · ")
        else -> l
    }
}
