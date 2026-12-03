// Concord: the app used to sync only when someone tapped "Read Apple Music library". A library that
// drifts for days is not what two-way means, so every app open tops the library up — quietly. The
// automatic pass is a WorkManager job, not the foreground service the refresh button starts: no
// notification, no banner, nothing on screen to say it is happening. Only a manual refresh reports.
// The interval refresh (AppleRefreshSchedule) is the same quiet worker on a schedule.
package com.mochyy.mochymusic.applesync

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.mochyy.mochymusic.utils.dataStore
import com.mochyy.mochymusic.utils.get
import com.mochyy.mochymusic.applesync.di.ApplePlaylistEntryPoint
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

object AppleAutoSync {

    /** On by default; the switch on the Import & sync page reads the same key. */
    val Key = booleanPreferencesKey("appleSyncOnOpen")

    suspend fun enabled(context: Context): Boolean =
        runCatching { context.dataStore.get(Key) }.getOrNull() ?: true

    suspend fun setEnabled(context: Context, on: Boolean) {
        context.dataStore.edit { it[Key] = on }
    }

    /** The one job an app open may enqueue; a second open joins it rather than queueing another. */
    private const val OpenWorkName = "apple_sync_on_open"

    /** A launch reads at most once every half hour, however often the app is reopened. */
    private const val CooldownMs = 30L * 60 * 1000

    /**
     * Called once per app open. A launch is the trigger, not an interval: it queues the quiet
     * worker, which reads Apple and imports the answer with nothing on screen. A signed-out app
     * does nothing, the same as the manual button.
     */
    fun maybeStart(context: Context) {
        val app = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            val entry = runCatching {
                EntryPointAccessors.fromApplication(app, ApplePlaylistEntryPoint::class.java)
            }.getOrNull() ?: return@launch
            val signedIn = runCatching { entry.tokens().read() }.getOrNull() != null
            if (!signedIn) return@launch
            val enabled = runCatching { app.dataStore.get(Key) }.getOrNull() ?: true
            if (!enabled) return@launch

            val lastRead = AppleRefreshSchedule.lastReadAt(app)
            val lastFailed = AppleRefreshSchedule.lastFailedAt(app)
            val lastAttempt = maxOf(lastRead, lastFailed)
            if (lastAttempt > 0 && System.currentTimeMillis() - lastAttempt < CooldownMs) return@launch

            val request = OneTimeWorkRequestBuilder<AppleRefreshWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .setRequiresBatteryNotLow(true)
                        .build(),
                )
                .build()
            runCatching {
                WorkManager.getInstance(app)
                    .enqueueUniqueWork(OpenWorkName, ExistingWorkPolicy.KEEP, request)
            }
        }
    }
}
