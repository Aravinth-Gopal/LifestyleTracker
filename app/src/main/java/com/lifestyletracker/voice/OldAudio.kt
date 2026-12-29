package com.lifestyletracker.voice

import android.content.Context
import com.lifestyletracker.app
import com.lifestyletracker.data.AiStep
import com.lifestyletracker.data.VoiceNote
import com.lifestyletracker.logic.Speech

/** Deletes recordings after the number of days the user chose. Only the sound goes; every text stays. */
object OldAudio {
    /** Recordings that are old enough, and whose words are safely stored as text. */
    suspend fun due(c: Context, days: Int, now: Long = System.currentTimeMillis()): List<VoiceNote> {
        val dao = c.app.repo.dao
        val written = dao.allTranscripts().filter { it.text.isNotBlank() }.map { it.voiceId }.toSet() + dao.allNotes().mapNotNull { it.voiceId }
        return dao.allVoiceNotes().filter { it.step == AiStep.NONE && it.id in written && Speech.expired(it.createdAt, now, days) && VoiceFiles.file(c, it.id).exists() }
    }

    suspend fun clean(c: Context, now: Long = System.currentTimeMillis()): Int {
        val old = due(c, c.app.repo.settings().audioKeepDays, now)
        old.forEach { VoiceFiles.delete(c, it.id) }
        return old.size
    }
}
