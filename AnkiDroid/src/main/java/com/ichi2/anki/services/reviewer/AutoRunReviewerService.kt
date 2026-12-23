// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.services.reviewer

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.PendingIntentCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import com.ichi2.anki.CollectionManager.withCol
import com.ichi2.anki.IntentHandler
import com.ichi2.anki.NotificationChannel
import com.ichi2.anki.R
import com.ichi2.anki.Reviewer
import com.ichi2.anki.common.android.AnkiBroadcastReceiver
import com.ichi2.anki.common.preferences.sharedPrefs
import com.ichi2.anki.common.storage.CollectionHelper
import com.ichi2.anki.common.storage.StorageDecision
import com.ichi2.anki.common.storage.grantedStoragePermissions
import com.ichi2.anki.libanki.Collection
import com.ichi2.anki.notifications.NotificationId
import com.ichi2.anki.settings.Prefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber
import kotlin.time.Duration.Companion.seconds

/**
 * Opens the study screen when the device wakes up, if there are cards to study.
 *
 * [Intent.ACTION_SCREEN_ON] is only delivered to receivers registered at runtime, so a foreground
 * service is needed to keep the process (and therefore the receiver) alive.
 */
class AutoRunReviewerService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var launchJob: Job? = null

    private val screenReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(
                context: Context,
                intent: Intent,
            ) {
                launchJob?.cancel()
                if (intent.action == Intent.ACTION_SCREEN_ON) {
                    launchJob = scope.launch { openReviewerIfCardsDue() }
                }
            }
        }

    override fun onBind(intent: Intent): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val filter =
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
            }
        ContextCompat.registerReceiver(this, screenReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        try {
            showForegroundNotification()
        } catch (e: IllegalStateException) {
            // ForegroundServiceStartNotAllowedException: restarted by the system from the background
            Timber.w(e, "could not enter the foreground")
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        unregisterReceiver(screenReceiver)
        scope.cancel()
        super.onDestroy()
    }

    private fun showForegroundNotification() {
        val openApp = Intent(this, IntentHandler::class.java).setAction(Intent.ACTION_MAIN)
        val notification =
            NotificationCompat
                .Builder(this, NotificationChannel.AUTO_RUN_REVIEWER.id)
                .setSmallIcon(R.drawable.ic_star_notify)
                .setContentTitle(getString(R.string.auto_run_reviewer_title))
                .setContentIntent(PendingIntentCompat.getActivity(this, 0, openApp, 0, false))
                .setOngoing(true)
                .build()
        val type =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            } else {
                0
            }
        ServiceCompat.startForeground(this, NotificationId.AUTO_RUN_REVIEWER, notification, type)
    }

    private suspend fun openReviewerIfCardsDue() {
        if (isInCall()) {
            Timber.i("not opening the reviewer: call in progress")
            return
        }
        if (CollectionHelper.storageDecision(sharedPrefs()) != StorageDecision.Decided || !grantedStoragePermissions(this)) {
            Timber.w("not opening the reviewer: collection is inaccessible")
            return
        }
        val hasCards =
            try {
                // the collection may be busy (e.g. syncing): do not interrupt the user much later
                withTimeoutOrNull(COLLECTION_TIMEOUT) { withCol { selectDeckWithCardsToStudy() } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "failed to check for due cards")
                null
            }
        if (hasCards != true) {
            Timber.i("not opening the reviewer: cards due = %s", hasCards)
            return
        }
        // the state may have changed while the collection was loading
        if (getSystemService<PowerManager>()?.isInteractive != true || isInCall()) return

        Timber.i("device woke up with cards due: opening reviewer")
        startActivity(
            Reviewer
                .getIntent(this)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(EXTRA_SHOW_WHEN_LOCKED, true),
        )
    }

    /** Whether a call is ringing or active. The proximity sensor also toggles the screen in a call */
    private fun isInCall(): Boolean = getSystemService<AudioManager>()?.mode != AudioManager.MODE_NORMAL

    companion object {
        private val COLLECTION_TIMEOUT = 5.seconds

        /** Starts or stops the service, based on [Prefs.autoRunReviewer] */
        fun update(context: Context) {
            val intent = Intent(context, AutoRunReviewerService::class.java)
            if (!Prefs.autoRunReviewer) {
                context.stopService(intent)
                return
            }
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (e: IllegalStateException) {
                // ForegroundServiceStartNotAllowedException
                Timber.w(e, "could not start AutoRunReviewerService")
            }
        }
    }
}

/** Restarts [AutoRunReviewerService] after a reboot or an app update */
class AutoRunReviewerRestartReceiver : AnkiBroadcastReceiver() {
    override fun onReceiveBroadcast(
        context: Context,
        intent: Intent,
    ) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        if (Prefs.autoRunReviewer) AutoRunReviewerService.update(context)
    }
}

/**
 * Ensures the selected deck has cards to study, keeping the current selection if possible.
 *
 * @return `false` if there is nothing to study in any deck
 */
internal fun Collection.selectDeckWithCardsToStudy(): Boolean {
    val tree = sched.deckDueTree()
    if (tree.find(decks.selected())?.hasCardsReadyToStudy() == true) return true
    val deck = tree.firstOrNull { it.hasCardsReadyToStudy() } ?: return false
    decks.select(deck.did)
    return true
}
