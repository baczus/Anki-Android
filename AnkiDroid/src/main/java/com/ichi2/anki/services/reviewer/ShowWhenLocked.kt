// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.services.reviewer

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.view.WindowManager

/** Boolean extra: the study screen should be displayed on top of the lock screen */
const val EXTRA_SHOW_WHEN_LOCKED = "showWhenLocked"

/** Displays this activity on top of the lock screen if [intent] contains [EXTRA_SHOW_WHEN_LOCKED] */
fun Activity.showWhenLockedIfRequested(intent: Intent) {
    if (!intent.getBooleanExtra(EXTRA_SHOW_WHEN_LOCKED, false)) return
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
        setShowWhenLocked(true)
    } else {
        @Suppress("DEPRECATION")
        window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
    }
}
