package com.lifestyletracker.phone

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.IBinder
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import com.lifestyletracker.app
import com.lifestyletracker.data.AppSettings
import com.lifestyletracker.logic.DayClock
import com.lifestyletracker.logic.ForegroundTracker
import com.lifestyletracker.logic.SessionRules
import com.lifestyletracker.prompts.Notifications
import com.lifestyletracker.voice.VoiceActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.ZoneId

/** Watches the chosen apps and shows the bubble. It only works while the screen is on. */
class PhoneService : Service(), Overlays.Actions {
    private lateinit var scope: CoroutineScope
    private lateinit var overlays: Overlays
    private lateinit var audio: AudioManager
    private var settings: AppSettings? = null
    private var loop: Job? = null
    private var cardTimer: Job? = null
    private var rules = SessionRules()
    private var tracker = newTracker()
    private var lastEvent = 0L
    private var askedApp: String? = null
    private var fullScreen = false
    @Volatile private var ready = false
    private val gameCache = HashMap<String, Boolean>()

    private val modeListener = AudioManager.OnModeChangedListener { updateWindows() }
    private val screen = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (i.action == Intent.ACTION_SCREEN_ON) startLoop()
            else { loop?.cancel(); loop = null; clearQuestion() }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = this
        scope = MainScope()
        overlays = Overlays(this, this)
        audio = getSystemService(AudioManager::class.java)
        goForeground()
        audio.addOnModeChangedListener(mainExecutor, modeListener)
        registerReceiver(screen, IntentFilter(Intent.ACTION_SCREEN_ON).apply { addAction(Intent.ACTION_SCREEN_OFF) }, RECEIVER_NOT_EXPORTED)
        scope.launch {
            val flow = try { app.repo.settingsFlow } catch (e: Exception) { stopSelf(); return@launch } // The app itself explains database trouble.
            flow.collect { s ->
                val first = settings == null
                settings = s
                if (!wanted(this@PhoneService, s)) { stopSelf(); return@collect }
                overlays.theme = s.theme
                Notifications.manager(this@PhoneService).notify(Notifications.ID_PHONE, Notifications.phoneRunning(this@PhoneService, s))
                if (first) { withContext(Dispatchers.IO) { catchUp(s) }; ready = true }
                updateWindows()
                startLoop()
            }
        }
    }

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        // Every start request must be answered with a notification, also when the service already runs.
        goForeground()
        return START_STICKY
    }

    /** Android may refuse this when it restarts the service by itself. Then the next app start tries again. */
    private fun goForeground() {
        try { startForeground(Notifications.ID_PHONE, Notifications.phoneRunning(this, settings), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) }
        catch (e: Exception) { Log.w("LifestyleTracker", "Phone watch refused: ${e.javaClass.simpleName}"); stopSelf() }
    }

    private fun newTracker() = ForegroundTracker(PhoneUsage.seeThrough, onUse = { pkg, from, to ->
        settings?.let { s -> if (pkg in s.watched) rules.use(pkg, from, to, s.sessionAskMin * MIN, s.sessionEndMin * MIN) }
    })

    /** After a restart of this service: pick up sessions that were already going on, without asking right away. */
    private fun catchUp(s: AppSettings) {
        val now = System.currentTimeMillis()
        rules = SessionRules(); tracker = newTracker(); lastEvent = now - 2 * 60 * MIN
        read(now)
        s.watched.filter { rules.isDue(it) }.forEach { rules.asked(it, s.sessionAskMin * MIN) }
    }

    private fun read(now: Long) {
        PhoneUsage.events(this, lastEvent + 1, now).forEach { tracker.accept(it); lastEvent = maxOf(lastEvent, it.at) }
        tracker.flush(now)
    }

    private fun needsPolling(s: AppSettings) = PhoneUsage.allowed(this) && (s.sessionsOn || (s.bubbleShown && s.bubbleHideInGames))

    private fun startLoop() {
        if (loop?.isActive == true || !getSystemService(PowerManager::class.java).isInteractive) return
        loop = scope.launch {
            while (true) {
                val s = settings
                if (s != null && ready) {
                    if (!wanted(this@PhoneService, s)) { stopSelf(); break }
                    if (needsPolling(s)) {
                        withContext(Dispatchers.IO) { read(System.currentTimeMillis()) }
                        considerAsking(s)
                    }
                    updateWindows()
                }
                delay(POLL)
            }
        }
    }

    private fun inCall() = audio.mode != AudioManager.MODE_NORMAL

    private fun considerAsking(s: AppSettings) {
        val now = tracker.current
        if (askedApp != null && now != askedApp) clearQuestion()
        if (!s.sessionsOn || now == null || now !in s.watched || askedApp != null) return
        val quiet = !s.sessionInQuietHours && DayClock.isWithin(DayClock.minuteOfDay(System.currentTimeMillis(), ZoneId.systemDefault()), s.quietStartMin, s.quietEndMin)
        if (quiet || overlays.noteOpen || inCall() || s.pausedUntil > System.currentTimeMillis() || !rules.isDue(now)) return
        val minutes = rules.usedMs(now) / MIN
        rules.asked(now, s.sessionAskMin * MIN)
        askedApp = now
        val name = PhoneUsage.label(this, now)
        val shown = Settings.canDrawOverlays(this) && overlays.showCard(name, minutes, useful = { answerUseful(now) }, closeApp = { goHome() }, carryOn = { answerCarryOn(now) })
        if (!shown) Notifications.askUseful(this, now, name, minutes)
        cardTimer = scope.launch { delay(CARD_STAYS); clearQuestion() }
    }

    fun answerUseful(pkg: String) { rules.useful(pkg); clearQuestion() }
    fun answerCarryOn(pkg: String) { settings?.let { rules.carryOn(pkg, it.sessionRepeatMin * MIN) }; clearQuestion() }

    fun clearQuestion() {
        cardTimer?.cancel(); cardTimer = null
        askedApp = null
        overlays.hideCard()
        Notifications.manager(this).cancel(Notifications.ID_ASK)
    }

    /** Android doesn't let one app shut another. Going to the home screen is as close as it gets. */
    private fun goHome() { clearQuestion(); startActivity(homeIntent()) }

    private fun updateWindows() {
        val s = settings ?: return
        val on = s.bubbleShown && Settings.canDrawOverlays(this)
        overlays.voiceOn = s.voiceOn
        overlays.watchFullScreen(on && s.bubbleHideInFullScreen)
        if (!s.bubbleHideInFullScreen) fullScreen = false
        if (inCall()) overlays.hideCard()
        val game = s.bubbleHideInGames && tracker.current?.let { pkg -> gameCache.getOrPut(pkg) { PhoneUsage.isGame(this, pkg) } } == true
        if (on && !fullScreen && !inCall() && !game) overlays.showBubble(s.bubbleX, s.bubbleY) else overlays.hideBubble()
    }

    override fun saveNote(text: String) {
        app.scope.launch {
            app.repo.saveTyped(text)
            withContext(Dispatchers.Main) { Toast.makeText(app, "Saved.", Toast.LENGTH_SHORT).show() }
        }
    }

    override fun recordVoice() { startActivity(Intent(this, VoiceActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }

    override fun bubbleMoved(x: Int, y: Int) { app.scope.launch { app.repo.updateSettings { it.copy(bubbleX = x, bubbleY = y) } } }

    override fun bubbleHidden() {
        Toast.makeText(this, "Hidden. Bring it back on the app's Phone use page.", Toast.LENGTH_LONG).show()
        app.scope.launch { app.repo.updateSettings { it.copy(bubbleHidden = true) } }
    }

    override fun fullScreenChanged(fullScreen: Boolean) {
        if (this.fullScreen != fullScreen) { this.fullScreen = fullScreen; updateWindows() }
    }

    override fun onDestroy() {
        running = null
        unregisterReceiver(screen)
        audio.removeOnModeChangedListener(modeListener)
        clearQuestion()
        overlays.removeAll()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val MIN = 60_000L
        private const val POLL = 5_000L
        private const val CARD_STAYS = 60_000L

        var running: PhoneService? = null
            private set

        fun homeIntent(): Intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        fun wanted(c: Context, s: AppSettings) = (s.sessionsOn && s.watched.isNotEmpty() && PhoneUsage.allowed(c)) ||
            (s.bubbleShown && Settings.canDrawOverlays(c))

        /** Starts or stops the service to match the settings and permissions. */
        suspend fun sync(c: Context) {
            val intent = Intent(c, PhoneService::class.java)
            if (!wanted(c, c.app.repo.settings())) { withContext(Dispatchers.Main) { running?.stopSelf() }; return }
            if (running != null) return
            try { c.startForegroundService(intent) }
            catch (e: Exception) { Log.w("LifestyleTracker", "Phone watch can't start now: ${e.javaClass.simpleName}") }
        }
    }
}
