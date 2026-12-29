package com.lifestyletracker.logic

/** What Android reports about apps and the screen, reduced to what we need. */
enum class UseKind { OPENED, PAUSED, SCREEN_OFF, UNLOCKED }
data class UseEvent(val at: Long, val kind: UseKind, val pkg: String = "", val screen: String = "")

data class AppTotal(val pkg: String, val ms: Long, val opens: Int)

/** Follows which app is in front. Used by the daily report and by the long-session questions. */
class ForegroundTracker(
    /** Permission pop-ups and similar. They cover an app for a moment but don't count as switching away. */
    private val seeThrough: Set<String> = emptySet(),
    private val onUse: (pkg: String, from: Long, to: Long) -> Unit = { _, _, _ -> },
    private val onOpen: (pkg: String, at: Long) -> Unit = { _, _ -> },
) {
    var current: String? = null
        private set
    private var currentScreen = ""
    private var since = 0L
    private var last: String? = null
    private var unlocked = false
    private var counted = false

    fun accept(e: UseEvent) {
        when (e.kind) {
            UseKind.OPENED -> {
                if (e.pkg in seeThrough) return
                if (current != e.pkg) {
                    stop(e.at)
                    current = e.pkg; since = e.at; counted = false
                }
                currentScreen = e.screen
                if (last != e.pkg || unlocked) { onOpen(e.pkg, e.at); counted = true }
                last = e.pkg; unlocked = false
            }
            // Moving between two pages of one app: the new page opens before or after the old one pauses.
            UseKind.PAUSED -> if (current == e.pkg && currentScreen == e.screen) stop(e.at)
            UseKind.SCREEN_OFF -> stop(e.at)
            // Android may report the app under the lock screen just before it reports the unlock itself.
            UseKind.UNLOCKED -> current.let { app ->
                if (app == null) unlocked = true
                else if (!counted) { onOpen(app, e.at); counted = true }
            }
        }
    }

    /** Counts the app that is still in front up to [now], without ending it. */
    fun flush(now: Long) {
        val pkg = current ?: return
        if (now > since) { onUse(pkg, since, now); since = now }
    }

    private fun stop(at: Long) { flush(at); current = null }
}

object DailyUsage {
    /** Time and opens per app between [from] and [to]. Events from before [from] only set the starting state. */
    fun totals(events: List<UseEvent>, from: Long, to: Long, seeThrough: Set<String>, leaveOut: Set<String>): List<AppTotal> {
        val ms = HashMap<String, Long>()
        val opens = HashMap<String, Int>()
        val t = ForegroundTracker(seeThrough,
            onUse = { p, a, b -> val part = minOf(b, to) - maxOf(a, from); if (part > 0) ms.merge(p, part, Long::plus) },
            onOpen = { p, at -> if (at in from until to) opens.merge(p, 1, Int::plus) })
        events.sortedBy { it.at }.forEach { if (it.at < to) t.accept(it) }
        t.flush(to)
        return (ms.keys + opens.keys).filter { it !in leaveOut }
            .map { AppTotal(it, ms[it] ?: 0, opens[it] ?: 0) }
            .sortedWith(compareByDescending<AppTotal> { it.ms }.thenByDescending { it.opens }.thenBy { it.pkg })
    }

    /** The same time over all apps, for each hour since [from]. */
    fun byHour(events: List<UseEvent>, from: Long, to: Long, seeThrough: Set<String>, leaveOut: Set<String>): List<Long> {
        val hour = 3_600_000L; val out = LongArray(24)
        val t = ForegroundTracker(seeThrough, onUse = { p, a, b -> if (p !in leaveOut) {
            var at = maxOf(a, from); val end = minOf(b, to)
            while (at < end) {
                val i = ((at - from) / hour).toInt(); val next = minOf(end, from + (i + 1) * hour)
                if (i < 24) out[i] += next - at
                at = next
            }
        } })
        events.sortedBy { it.at }.forEach { if (it.at < to) t.accept(it) }
        t.flush(to)
        return out.toList()
    }
}

/**
 * Decides when to ask "Are you doing something useful?".
 * Time is counted separately for each watched app, and only while it is in front.
 */
class SessionRules {
    private class Session(var used: Long = 0, var nextAsk: Long, var lastUse: Long, var useful: Boolean = false, var repeat: Long? = null)
    private val sessions = HashMap<String, Session>()

    fun use(pkg: String, from: Long, to: Long, askMs: Long, endMs: Long) {
        val old = sessions[pkg]
        val s = if (old == null || from - old.lastUse >= endMs) Session(nextAsk = askMs, lastUse = from).also { sessions[pkg] = it } else old
        s.used += to - from
        s.lastUse = to
    }

    /** True when it's time to ask about the app in front. */
    fun isDue(pkg: String): Boolean = sessions[pkg]?.let { !it.useful && it.used >= it.nextAsk } == true

    /** Call when the question is shown. The next one comes after another [askMs] of use, or sooner once the user has chosen to carry on. */
    fun asked(pkg: String, askMs: Long) { sessions[pkg]?.let { it.nextAsk = it.used + (it.repeat ?: askMs) } }

    /** "No", then "Carry on": from now on ask every [repeatMs] of use, until the session ends or the answer is Yes. */
    fun carryOn(pkg: String, repeatMs: Long) { sessions[pkg]?.let { it.repeat = repeatMs; it.nextAsk = it.used + repeatMs } }

    fun useful(pkg: String) { sessions[pkg]?.useful = true }
    fun usedMs(pkg: String): Long = sessions[pkg]?.used ?: 0
}
