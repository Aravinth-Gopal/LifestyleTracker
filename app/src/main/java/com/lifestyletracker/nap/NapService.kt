package com.lifestyletracker.nap

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.CombinedVibration
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibratorManager
import android.util.Log
import com.lifestyletracker.R
import com.lifestyletracker.app
import com.lifestyletracker.prompts.Notifications
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Plays the nap music, and later the alarm. It runs while the screen is off. */
class NapService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var focus: AudioFocusRequest? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        when (i?.action) {
            MUSIC -> startMusic(Uri.parse(i.getStringExtra(TRACK)), i.getLongExtra(UNTIL, 0), i.getIntExtra(FADE, 30))
            RING -> startAlarm(i.getStringExtra(NAP_ID).orEmpty())
            else -> stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun startMusic(track: Uri, until: Long, fadeSec: Int) {
        val time = DateTimeFormatter.ofPattern("h:mm a").withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(until))
        startForeground(Notifications.ID_NAP, Notifications.napRunning(this, "The alarm rings at $time."),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        release()
        val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
        val failed = {
            release()
            Notifications.manager(this).notify(Notifications.ID_NAP,
                Notifications.napRunning(this, "The music couldn't play. The alarm still rings at $time."))
        }
        try {
            requestFocus(attributes, AudioManager.AUDIOFOCUS_GAIN)
            player = MediaPlayer().apply {
                setAudioAttributes(attributes)
                setWakeMode(this@NapService, PowerManager.PARTIAL_WAKE_LOCK)
                setDataSource(this@NapService, track)
                isLooping = true
                setOnPreparedListener { it.start() }
                setOnErrorListener { _, _, _ -> failed(); true }
                prepareAsync()
            }
            val fadeMs = fadeSec.coerceAtLeast(1) * 1000L
            handler.postDelayed({ fade(until, fadeMs) }, (until - fadeMs - System.currentTimeMillis()).coerceAtLeast(0))
        } catch (e: Exception) {
            Log.w("LifestyleTracker", "Nap music failed: ${e.javaClass.simpleName}")
            failed()
        }
    }

    private fun fade(until: Long, fadeMs: Long) {
        val left = until - System.currentTimeMillis()
        val p = player ?: return
        val volume = (left.toFloat() / fadeMs).coerceIn(0f, 1f)
        runCatching { p.setVolume(volume, volume) }
        if (left > 0) handler.postDelayed({ fade(until, fadeMs) }, 250) else release()
    }

    private fun startAlarm(napId: String) {
        NapController.ringing.value = napId
        startForeground(Notifications.ID_ALARM, Notifications.napAlarm(this, napId),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        Notifications.manager(this).cancel(Notifications.ID_NAP)
        release()
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "LifestyleTracker:alarm").apply { acquire(65 * 60_000L) }
        // USAGE_ALARM plays on the alarm volume, which silent mode doesn't mute.
        val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        requestFocus(attributes, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        val phoneSound = NapController.sound(this) ?: RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_ALARM)
        val builtIn = Uri.parse("android.resource://$packageName/${R.raw.alarm}")
        if (phoneSound == null || !playAlarm(phoneSound, attributes)) playAlarm(builtIn, attributes)
        vibrate()
        app.scope.launch {
            val minutes = runCatching { app.repo.settings().alarmRingMin }.getOrDefault(10)
            handler.postDelayed({ app.scope.launch { NapController.end(this@NapService) } }, minutes * 60_000L)
        }
    }

    private fun playAlarm(sound: Uri, attributes: AudioAttributes): Boolean {
        val p = MediaPlayer()
        return try {
            p.setAudioAttributes(attributes)
            p.setDataSource(this, sound)
            p.isLooping = true
            p.prepare()
            p.setVolume(0.3f, 0.3f)
            p.start()
            player = p
            louder(p, 0.3f)
            true
        } catch (e: Exception) {
            Log.w("LifestyleTracker", "Alarm sound failed: ${e.javaClass.simpleName}")
            p.release()
            false
        }
    }

    /** Starts gently and reaches full alarm volume in about 15 seconds. */
    private fun louder(p: MediaPlayer, volume: Float) {
        if (player !== p) return
        runCatching { p.setVolume(volume, volume) }
        if (volume < 1f) handler.postDelayed({ louder(p, (volume + 0.05f).coerceAtMost(1f)) }, 1_000)
    }

    private fun vibrate() = getSystemService(VibratorManager::class.java).vibrate(
        CombinedVibration.createParallel(VibrationEffect.createWaveform(longArrayOf(0, 600, 900), 0)),
        VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM),
    )

    private fun requestFocus(a: AudioAttributes, gain: Int) {
        focus = AudioFocusRequest.Builder(gain).setAudioAttributes(a).build()
            .also { getSystemService(AudioManager::class.java).requestAudioFocus(it) }
    }

    private fun release() {
        handler.removeCallbacksAndMessages(null)
        player?.let { runCatching { it.stop() }; it.release() }
        player = null
        focus?.let { getSystemService(AudioManager::class.java).abandonAudioFocusRequest(it) }
        focus = null
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
        getSystemService(VibratorManager::class.java).cancel()
    }

    override fun onDestroy() {
        release()
        super.onDestroy()
    }

    companion object {
        private const val MUSIC = "music"
        private const val RING = "ring"
        private const val TRACK = "track"
        private const val UNTIL = "until"
        private const val FADE = "fade"
        private const val NAP_ID = "nap"

        fun playMusic(c: Context, track: String, until: Long, fadeSec: Int) {
            c.startForegroundService(Intent(c, NapService::class.java).setAction(MUSIC)
                .putExtra(TRACK, track).putExtra(UNTIL, until).putExtra(FADE, fadeSec))
        }

        fun ring(c: Context, napId: String) {
            try {
                c.startForegroundService(Intent(c, NapService::class.java).setAction(RING).putExtra(NAP_ID, napId))
            } catch (e: Exception) {
                // Last resort: a notification that repeats the phone's own alarm sound until it is opened.
                Log.w("LifestyleTracker", "Alarm service refused: ${e.javaClass.simpleName}")
                NapController.ringing.value = napId
                Notifications.manager(c).notify(Notifications.ID_ALARM, Notifications.napAlarm(c, napId, backup = true))
            }
        }

        fun stop(c: Context) {
            c.stopService(Intent(c, NapService::class.java))
            Notifications.manager(c).cancel(Notifications.ID_ALARM)
        }
    }
}
