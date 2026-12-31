package com.lifestyletracker.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lifestyletracker.R
import com.lifestyletracker.app
import com.lifestyletracker.nap.AlarmActivity
import com.lifestyletracker.nap.NapController

enum class Screen(val label: String, val icon: Int) {
    NOTES("Notes", R.drawable.ic_note),
    TASKS("Tasks", R.drawable.ic_task),
    HOME("Home", R.drawable.ic_home),
    TODAY("Today", R.drawable.ic_today),
    SETTINGS("Settings", R.drawable.ic_settings),
    FOOD("Food and drinks", R.drawable.ic_coffee),
    NAP("Nap", R.drawable.ic_moon),
    CHECK_INS("All check-ins", R.drawable.ic_check),
    PHONE("Phone use", R.drawable.ic_today),
    HEALTH("Health", R.drawable.ic_steps),
    BATTERY("Battery setup", R.drawable.ic_settings),
    VOICE("Voice and AI", R.drawable.ic_mic),
    INSIGHT("Your week", R.drawable.ic_today),
    GOALS("Goals", R.drawable.ic_goal),
}

class MainActivity : ComponentActivity() {
    /** Set when a notification asks for a page. It still opens behind the app lock. */
    private var openPage by mutableStateOf<Screen?>(null)
    /** "photo" or "task", when a widget button asks for a new one. */
    private var addNew by mutableStateOf<String?>(null)

    private fun pageFor(i: Intent) = when {
        i.getBooleanExtra(PHONE_USE, false) -> Screen.PHONE
        i.getBooleanExtra(HEALTH, false) -> Screen.HEALTH
        i.getBooleanExtra(TASKS, false) -> Screen.TASKS
        i.getBooleanExtra(NOTES, false) -> Screen.NOTES
        i.getBooleanExtra(WEEK, false) -> Screen.INSIGHT
        i.hasExtra(PAGE) -> Screen.entries.firstOrNull { it.name == i.getStringExtra(PAGE) }
        else -> null
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        pageFor(intent)?.let { openPage = it }
        addNew = intent.getStringExtra(NEW)
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        enableEdgeToEdge()
        setRecentsScreenshotEnabled(false)
        if (b == null) { openPage = pageFor(intent); addNew = intent.getStringExtra(NEW) }
        setContent {
            var problem by remember { mutableStateOf<String?>(null) }
            var ready by remember { mutableStateOf(false) }
            var fresh by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) {
                try { val s = app.repo.settings(); fresh = !s.welcomeDone && !s.batteryGuideDone && !app.repo.dao.inUse(); ready = true }
                catch (e: Exception) { problem = e.message ?: e.javaClass.simpleName }
            }
            when {
                problem != null -> AppTheme(null) { Message("Your data can't be opened", "$problem\n\nPlease don't uninstall the app or clear its data. Restart the phone and try again.") }
                ready -> Main(fresh)
                else -> AppTheme(null) { }
            }
        }
    }

    @androidx.compose.runtime.Composable
    private fun Main(fresh: Boolean) {
        val s = rememberSettings()
        val ringing by NapController.ringing.collectAsStateWithLifecycle()
        LaunchedEffect(ringing) { ringing?.let { startActivity(AlarmActivity.intent(this@MainActivity, it)) } }
        AppTheme(s) {
            if (s == null) return@AppTheme
            if (fresh && !s.welcomeDone) { Welcome(s); return@AppTheme }
            SideEffect { AppLock.lockAfterMs = s.lockAfterMin * 60_000L }
            val locked = s.appLockOn && !AppLock.unlocked && AppLock.phoneHasLock(this)
            if (locked) {
                LifecycleResumeEffect(Unit) { AppLock.unlock(this@MainActivity); onPauseOrDispose { } }
                Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp), Arrangement.spacedBy(16.dp, Alignment.CenterVertically)) {
                    Question("Locked")
                    Quiet("Your notes and history stay behind your fingerprint or PIN.")
                    Button(onClick = { AppLock.unlock(this@MainActivity) }, modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp)) { Text("Unlock") }
                }
                return@AppTheme
            }
            var screen by rememberSaveable { mutableStateOf(Screen.HOME) }
            var group by rememberSaveable { mutableStateOf<Group?>(null) }
            // Where a gear was tapped, so that Back returns there.
            var cameFrom by rememberSaveable { mutableStateOf<Screen?>(null) }
            LaunchedEffect(openPage) { openPage?.let { screen = it; openPage = null } }
            fun gear(g: Group) { cameFrom = screen; group = g; screen = Screen.SETTINGS }
            BackHandler(enabled = screen != Screen.HOME) {
                screen = when (screen) { Screen.SETTINGS -> cameFrom ?: Screen.HOME; Screen.BATTERY, Screen.VOICE -> Screen.SETTINGS; Screen.CHECK_INS, Screen.INSIGHT -> Screen.TODAY; else -> Screen.HOME }
                cameFrom = null
            }
            Scaffold(bottomBar = {
                NavigationBar {
                    listOf(Screen.NOTES, Screen.TASKS, Screen.HOME, Screen.TODAY, Screen.SETTINGS)
                        .filter { (it != Screen.TASKS || s.tasksOn) && (it != Screen.NOTES || s.notesOn) }
                        .forEach { item ->
                            val size by animateFloatAsState(if (screen == item) 1.3f else 1f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMediumLow), label = "tab")
                            NavigationBarItem(selected = screen == item, onClick = { cameFrom = null; screen = item },
                                icon = { Icon(painterResource(item.icon), null, Modifier.graphicsLayer { scaleX = size; scaleY = size }) }, label = { Text(item.label, maxLines = 1) })
                        }
                }
            }) { pad ->
                Column(Modifier.fillMaxSize().padding(pad).consumeWindowInsets(pad).imePadding()) {
                    when (screen) {
                        Screen.HOME -> HomeScreen(s, { screen = it }, ::gear)
                        Screen.TODAY -> TodayScreen(s) { screen = it }
                        Screen.TASKS -> TasksScreen(s, addNew == "task", { addNew = null }) { gear(Group.TASKS) }
                        Screen.NOTES -> NotesScreen(s, addNew == "photo", { addNew = null }) { gear(Group.NOTES) }
                        Screen.SETTINGS -> SettingsScreen(s, group, { group = it }) { screen = it }
                        Screen.FOOD -> FoodScreen(s) { gear(Group.FOOD) }
                        Screen.NAP -> NapScreen(s, { gear(Group.NAPS) }) { screen = Screen.HOME }
                        Screen.CHECK_INS -> CheckInsScreen()
                        Screen.PHONE -> PhoneScreen(s) { gear(Group.PHONE) }
                        Screen.HEALTH -> HealthScreen(s) { gear(Group.HEALTH) }
                        Screen.GOALS -> GoalsScreen(s) { gear(Group.GOALS) }
                        Screen.VOICE -> VoiceScreen(s) { gear(Group.NOTES) }
                        Screen.INSIGHT -> InsightScreen(s, { gear(Group.WEEK) }) { screen = it }
                        Screen.BATTERY -> BatteryScreen { screen = Screen.HOME }
                    }
                }
            }
        }
    }

    @androidx.compose.runtime.Composable
    private fun Message(title: String, text: String) = Column(Modifier.safeDrawingPadding().padding(24.dp), Arrangement.spacedBy(12.dp)) {
        Question(title); Text(text)
    }

    companion object {
        const val PHONE_USE = "phone-use"
        const val HEALTH = "health"
        const val TASKS = "tasks"
        const val NOTES = "notes"
        const val WEEK = "week"
        const val PAGE = "page"
        const val NEW = "new"
    }
}
