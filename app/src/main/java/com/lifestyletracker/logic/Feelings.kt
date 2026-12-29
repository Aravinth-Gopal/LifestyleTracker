package com.lifestyletracker.logic

import com.lifestyletracker.data.AppSettings
import com.lifestyletracker.data.EnergyNeed
import com.lifestyletracker.data.TaskItem
import com.lifestyletracker.data.TaskStatus

/** What may help right now. Each one is an offer, never an order. */
enum class Tip(val label: String) {
    BIG_TASK("A task that needs you"), EASY_TASK("An easy task"), NAP("Nap"), WATER("Water"), TEA("Tea"), MUSIC("Music"),
    BREATHE("Breathe, 2 min"), WALK("Short walk"), WRITE("Write it down"),
}

enum class Mood(val label: String, val answer: String, private val words: List<String>) {
    CALM("Positive & calm", "Good place to be. Want to use it?", listOf("calm", "good", "great", "happy", "fine", "okay", "ok", "peace", "relaxed", "positive", "content", "grateful")),
    ENERGETIC("Energetic", "Good fuel. Spend it on something?", listOf("energetic", "energy", "excited", "motivated", "active", "pumped", "fresh", "focused")),
    ANXIOUS("Anxious", "Noted. One slow thing first?", listOf("anxious", "nervous", "worried", "worry", "stress", "stressed", "tense", "scared", "afraid", "panic", "overwhelmed", "restless", "angry", "irritated")),
    SAD("Sad", "That's allowed. Something gentle, or someone you trust to talk to?", listOf("sad", "low", "down", "lonely", "upset", "hurt", "crying", "bad", "unhappy", "miss")),
    TIRED("Tired", "Fair enough. What would help?", listOf("tired", "exhausted", "drained", "weak", "worn", "sick", "headache")),
    SLEEPY("Sleepy", "Eyelids winning? Pick one.", listOf("sleepy", "drowsy", "sleep", "yawning"));

    companion object {
        fun of(label: String): Mood? = entries.firstOrNull { it.label == label }
        /** A guess from typed words. "Not good" and mixed feelings are left open rather than guessed wrong. */
        fun guess(typed: String): Mood? {
            of(typed)?.let { return it }
            val said = Regex("[\\p{L}']+").findAll(typed.lowercase()).map { it.value }.toList()
            if (said.any { it == "not" || it == "no" || it == "never" || it.endsWith("n't") || it.endsWith("nt") && it in setOf("dont", "isnt", "cant") }) return null
            return entries.filter { m -> said.any { it in m.words } }.singleOrNull()
        }
    }
}

object Tips {
    /** At most four, best first. Leaves out what is switched off, and tea when it is late enough to cost sleep. */
    fun forMood(m: Mood?, s: AppSettings, minuteOfDay: Int, tasks: List<TaskItem>, now: Long): List<Tip> {
        val late = minuteOfDay >= s.lateCaffeineMin || minuteOfDay < s.dayStartMin
        val wanted = when (m) {
            Mood.CALM -> listOf(Tip.BIG_TASK, Tip.EASY_TASK, Tip.WRITE, Tip.MUSIC, Tip.WALK)
            Mood.ENERGETIC -> listOf(Tip.BIG_TASK, Tip.WALK, Tip.MUSIC, Tip.WATER)
            Mood.ANXIOUS -> listOf(Tip.BREATHE, Tip.WALK, Tip.WRITE, Tip.MUSIC)
            Mood.SAD -> listOf(Tip.MUSIC, Tip.WALK, Tip.WRITE, Tip.TEA)
            Mood.TIRED -> listOf(Tip.NAP, Tip.WATER, Tip.TEA, Tip.EASY_TASK, Tip.MUSIC)
            Mood.SLEEPY -> listOf(Tip.NAP, Tip.WATER, Tip.TEA, Tip.WALK)
            null -> listOf(Tip.WRITE, Tip.WATER, Tip.WALK, Tip.MUSIC)
        }
        return wanted.filter { when (it) {
            Tip.BIG_TASK -> s.tasksOn && big(tasks, now) != null
            Tip.EASY_TASK -> s.tasksOn && easy(tasks, now) != null
            Tip.NAP -> s.napsOn
            Tip.WATER -> s.foodOn
            Tip.TEA -> s.foodOn && !late
            Tip.WRITE -> s.notesOn
            else -> true
        } }.take(4)
    }

    private fun free(tasks: List<TaskItem>, now: Long) = tasks.filter { it.status == TaskStatus.OPEN && (it.hiddenUntil ?: 0) <= now && it.remindAt == null }
    fun big(tasks: List<TaskItem>, now: Long): TaskItem? = free(tasks, now).filter { !it.byMood || it.energyNeeded != EnergyNeed.LOW }.sortedWith(compareByDescending<TaskItem> { if (it.byMood) it.energyNeeded.ordinal else 0 }.thenBy { it.createdAt }).firstOrNull()
    fun easy(tasks: List<TaskItem>, now: Long): TaskItem? = free(tasks, now).filter { it.byMood && it.energyNeeded == EnergyNeed.LOW }.minByOrNull { it.createdAt }
}

/** Screen time compared with the user's own usual at the same time of day. */
object UsualUse {
    const val DAYS_NEEDED = 3
    private const val HOUR = 3_600_000L

    /** How much of a day's screen time came in the first [into] milliseconds of it. */
    fun upTo(hours: List<Long>, into: Long): Long {
        val full = (into / HOUR).toInt().coerceIn(0, hours.size)
        return hours.take(full).sum() + (hours.getOrNull(full) ?: 0) * (into % HOUR) / HOUR
    }

    /** More (+) or less (-) than the average of the days before, or null while there are too few of them. */
    fun difference(today: Long, before: List<List<Long>>, into: Long): Long? =
        if (before.size < DAYS_NEEDED) null else today - before.map { upTo(it, into) }.average().toLong()
}
