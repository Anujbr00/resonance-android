package app.resonance.data

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

object ScrobbleWork {
    fun enqueue(context: Context, username: String) {
        val request = OneTimeWorkRequestBuilder<ScrobbleWorker>()
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            "resonance-scrobble-queue-$username",
            ExistingWorkPolicy.APPEND_OR_REPLACE,
            request
        )
    }
}
