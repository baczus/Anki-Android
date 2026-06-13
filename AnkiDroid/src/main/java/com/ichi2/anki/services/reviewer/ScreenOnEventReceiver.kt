/* **************************************************************************************
 * Copyright (c) 2024 AnkiDroid contributors                                             *
 *                                                                                      *
 * This program is free software; you can redistribute it and/or modify it under        *
 * the terms of the GNU General Public License as published by the Free Software        *
 * Foundation; either version 3 of the License, or (at your option) any later           *
 * version.                                                                             *
 *                                                                                      *
 * This program is distributed in the hope that it will be useful, but WITHOUT ANY      *
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A      *
 * PARTICULAR PURPOSE. See the GNU General Public License for more details.             *
 *                                                                                      *
 * You should have received a copy of the GNU General Public License along with         *
 * this program.  If not, see <http://www.gnu.org/licenses/>.                           *
 ****************************************************************************************/

package com.ichi2.anki.services.reviewer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.ichi2.anki.CollectionManager
import com.ichi2.anki.Reviewer
import timber.log.Timber

class ScreenOnEventReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_SCREEN_ON) return
        Timber.i("Screen on event received")

        try {
            val hasCards = CollectionManager.getColUnsafe().sched.deckDueTree().hasCardsReadyToStudy()
            if (hasCards) {
                Timber.i("Cards to study found, launching reviewer")
                val reviewerIntent = Intent(context, Reviewer::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    putExtra(Reviewer.AUTO_RUN_REVIEWER, true)
                }
                context.startActivity(reviewerIntent)
            } else {
                Timber.i("No cards to study")
            }
        } catch (e: Exception) {
            Timber.e(e, "Error checking cards to study on screen on")
        }
    }
}
