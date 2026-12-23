// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.services.reviewer

import android.content.Intent
import android.media.AudioManager
import androidx.core.content.getSystemService
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ichi2.anki.RobolectricTest
import com.ichi2.anki.libanki.DeckId
import org.hamcrest.MatcherAssert.assertThat
import org.hamcrest.Matchers.equalTo
import org.hamcrest.Matchers.notNullValue
import org.hamcrest.Matchers.nullValue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf

@RunWith(AndroidJUnit4::class)
class AutoRunReviewerServiceTest : RobolectricTest() {
    @Test
    fun `selected deck is kept if it has cards`() {
        addDeckWithCard("A")
        val b = addDeckWithCard("B")
        col.decks.select(b)

        assertThat(col.selectDeckWithCardsToStudy(), equalTo(true))
        assertThat(col.decks.selected(), equalTo(b))
    }

    @Test
    fun `deck with cards is selected if the current one is empty`() {
        val empty = addDeck("A")
        val b = addDeckWithCard("B")
        col.decks.select(empty)

        assertThat(col.selectDeckWithCardsToStudy(), equalTo(true))
        assertThat(col.decks.selected(), equalTo(b))
    }

    @Test
    fun `selection is unchanged if there is nothing to study`() {
        val empty = addDeck("A")
        col.decks.select(empty)

        assertThat(col.selectDeckWithCardsToStudy(), equalTo(false))
        assertThat(col.decks.selected(), equalTo(empty))
    }

    @Test
    fun `screen on opens the reviewer over the lock screen`() {
        addDeckWithCard("A")

        val started = activityStartedOnWake()

        assertThat(started, notNullValue())
        assertThat(started!!.getBooleanExtra(EXTRA_SHOW_WHEN_LOCKED, false), equalTo(true))
    }

    @Test
    fun `screen on does nothing without cards`() {
        assertThat(activityStartedOnWake(), nullValue())
    }

    @Test
    fun `screen on does nothing during a call`() {
        addDeckWithCard("A")
        targetContext.getSystemService<AudioManager>()!!.mode = AudioManager.MODE_RINGTONE

        assertThat(activityStartedOnWake(), nullValue())
    }

    private fun addDeckWithCard(name: String): DeckId {
        val deckId = addDeck(name)
        addBasicNote(name, "back").firstCard().update { did = deckId }
        return deckId
    }

    private fun activityStartedOnWake(): Intent? {
        val controller = Robolectric.buildService(AutoRunReviewerService::class.java).create().startCommand(0, 0)
        try {
            targetContext.sendBroadcast(Intent(Intent.ACTION_SCREEN_ON))
            advanceRobolectricLooper()
            return shadowOf(controller.get()).nextStartedActivity
        } finally {
            controller.destroy()
        }
    }
}
