package com.lifestyletracker.nap

import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
import com.lifestyletracker.app
import com.lifestyletracker.data.Nap
import com.lifestyletracker.prompts.Notifications
import com.lifestyletracker.prompts.Scheduler
import kotlinx.coroutines.flow.MutableStateFlow

object NapController {
    /** The id of the nap whose alarm is ringing now, or null. */
    val ringing = MutableStateFlow<String?>(null)

    /** Starts a nap. [trackUri] null means silence. */
    suspend fun start(c: Context, minutes: Int, trackUri: String?, energyBefore: Int?): Nap {
        end(c)
        val now = System.currentTimeMillis()
        val nap = Nap(startedAt = now, plannedMin = minutes, alarmAt = now + minutes * 60_000L,
            withMusic = trackUri != null, energyBefore = energyBefore)
        c.app.repo.dao.save(nap)
        // The alarm is set first and doesn't depend on the music in any way.
        Scheduler.nap(c, nap.id, nap.alarmAt)
        if (c.app.repo.settings().napQuiet) quiet(c)
        if (trackUri != null) {
            val s = c.app.repo.updateSettings { it.copy(lastTrackUri = trackUri) }
            NapService.playMusic(c, trackUri, nap.alarmAt, s.napFadeSec)
        }
        return nap
    }

    /** Stops the alarm or ends the nap early. Returns the nap that was running. */
    suspend fun end(c: Context): Nap? {
        Scheduler.cancelNap(c)
        NapService.stop(c)
        loud(c)
        ringing.value = null
        val nap = c.app.repo.dao.activeNap() ?: return null
        val ended = nap.copy(endedAt = System.currentTimeMillis())
        c.app.repo.dao.save(ended)
        return ended
    }

    suspend fun snooze(c: Context) {
        val nap = c.app.repo.dao.activeNap() ?: return
        val at = System.currentTimeMillis() + c.app.repo.settings().snoozeMin * 60_000L
        NapService.stop(c)
        ringing.value = null
        c.app.repo.dao.save(nap.copy(alarmAt = at))
        Scheduler.nap(c, nap.id, at)
        if (c.app.repo.settings().napQuiet) quiet(c)
    }

    private fun memory(c: Context) = c.getSharedPreferences("nap", Context.MODE_PRIVATE)
    /** The alarm sound the user chose, or null for the phone's own. Kept outside the database, because the alarm mustn't wait for it. */
    fun sound(c: Context): android.net.Uri? = memory(c).getString("sound", null)?.let(android.net.Uri::parse)
    fun setSound(c: Context, uri: android.net.Uri?) { memory(c).edit().putString("sound", uri?.toString()).commit() }
    fun canBeQuiet(c: Context) = Notifications.manager(c).isNotificationPolicyAccessGranted

    /** Do Not Disturb that lets only alarms through. If it is on already, it belongs to the user and stays untouched. */
    private fun quiet(c: Context) {
        val m = Notifications.manager(c)
        if (!m.isNotificationPolicyAccessGranted || m.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL) return
        runCatching { m.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALARMS) }.onSuccess { memory(c).edit().putBoolean("quiet", true).commit() }
    }

    /** Switches off only what [quiet] switched on. Safe to call at any time. */
    fun loud(c: Context) {
        if (!memory(c).getBoolean("quiet", false)) return
        runCatching { Notifications.manager(c).setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL) }.onSuccess { memory(c).edit().putBoolean("quiet", false).commit() }
    }

    /** After a restart: a nap whose alarm time passed while the phone was off is closed, and the user is told. */
    suspend fun closeMissedNap(c: Context) {
        val nap = c.app.repo.dao.activeNap() ?: return loud(c)
        if (nap.alarmAt > System.currentTimeMillis()) return
        loud(c)
        c.app.repo.dao.save(nap.copy(endedAt = nap.alarmAt))
        Notifications.napMissed(c)
    }

    /** Things that could stop the alarm from being heard, in plain words. */
    fun warnings(c: Context): List<String> = buildList {
        val audio = c.getSystemService(AudioManager::class.java)
        if (audio.getStreamVolume(AudioManager.STREAM_ALARM) <= audio.getStreamMinVolume(AudioManager.STREAM_ALARM))
            add("Your alarm volume is at its lowest. Turn it up, or you may sleep through this.")
        when (Notifications.manager(c).currentInterruptionFilter) {
            NotificationManager.INTERRUPTION_FILTER_NONE ->
                add("Do Not Disturb is blocking all sound, including alarms.")
            NotificationManager.INTERRUPTION_FILTER_PRIORITY ->
                add("Do Not Disturb is on. Check that it allows alarms.")
        }
        if (!Notifications.allowed(c)) add("Notifications are off. The alarm will still sound, but you'll have to open the app to stop it.")
        else if (!Notifications.manager(c).canUseFullScreenIntent()) add("Full-screen alarms are off, so the alarm shows as a notification only.")
    }

    fun raiseAlarmVolume(c: Context) {
        val audio = c.getSystemService(AudioManager::class.java)
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_ALARM)
        audio.setStreamVolume(AudioManager.STREAM_ALARM, (max * 7 + 9) / 10, 0)
    }
}
