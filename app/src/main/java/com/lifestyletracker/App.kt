package com.lifestyletracker

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import com.lifestyletracker.ai.NoteWork
import com.lifestyletracker.data.AppDatabase
import com.lifestyletracker.data.Repo
import com.lifestyletracker.prompts.Notifications
import com.lifestyletracker.prompts.Scheduler
import com.lifestyletracker.ui.AppLock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class App : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Opened once, on first use. If it can't be opened, the screen explains why; nothing is erased. */
    private val opened: Result<Repo> by lazy { runCatching { Repo(this, AppDatabase.open(this)) } }
    val repo: Repo get() = opened.getOrThrow()

    override fun onCreate() {
        super.onCreate()
        if (getProcessName() != packageName) return // The AI process needs none of this.
        Notifications.createChannels(this)
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityStarted(a: Activity) = AppLock.onStarted()
            override fun onActivityStopped(a: Activity) = AppLock.onStopped()
            override fun onActivityCreated(a: Activity, b: Bundle?) = Unit
            override fun onActivityResumed(a: Activity) = Unit
            override fun onActivityPaused(a: Activity) = Unit
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) = Unit
            override fun onActivityDestroyed(a: Activity) = Unit
        })
        scope.launch {
            runCatching { Scheduler.rescheduleAll(this@App) }
            // Goes on with notes that were left waiting, for example after a restart.
            runCatching { NoteWork.kick(this@App); NoteWork.cleanDaily(this@App) }
        }
    }
}

val Context.app: App get() = applicationContext as App
