package com.lifestyletracker.logic

import com.lifestyletracker.data.Goal
import com.lifestyletracker.data.GoalKind

/** The pictures a goal can have. The names are saved, so never rename them. */
enum class GoalIcon(val label: String, vararg val words: String) {
    FLAG("Flag"), FITNESS("Exercise", "exercis", "gym", "workout", "sport", "physio", "stretch", "yoga", "run", "train"), STEPS("Steps", "walk", "steps", "hike"), HEART("Heart", "heart", "love", "medit", "calm", "grateful", "health"),
    BOOK("Book", "read", "book", "study", "learn", "language", "course"), NOTE("Pencil", "write", "journal", "diary", "draw"), WATER("Water", "water", "drink"), FOOD("Food", "eat", "food", "cook", "fruit", "sugar", "veg"),
    MOON("Moon", "sleep", "bed", "rest"), PHONE("Phone", "phone", "screen", "instagram", "social media"), PEOPLE("People", "family", "friend", "call", "parents"), WALLET("Wallet", "save", "money", "budget", "spend"),
    STAR("Star"), MOOD("Smile", "smile", "happy"), CAMERA("Camera", "photo");

    companion object {
        /** A fitting picture for a new goal. */
        fun guess(title: String, kind: GoalKind): GoalIcon = when (kind) { GoalKind.STEPS -> STEPS; GoalKind.SLEEP -> MOON; GoalKind.SCREEN -> PHONE; GoalKind.WATER -> WATER
            else -> title.lowercase().let { t -> entries.firstOrNull { i -> i.words.any { Regex("\\b" + it).containsMatchIn(t) } } ?: FLAG } }
        fun of(g: Goal) = entries.firstOrNull { it.name == g.icon } ?: guess(g.title, g.kind)
    }
}

/** Where a goal belongs on the page today. */
enum class GoalPlace { OPEN, LATER, SKIPPED, DONE }

object GoalToday {
    /** [value] is today's, [week] this week's state, [planned] whether today is one of its days. */
    fun place(g: Goal, value: Int?, week: GoalWeek, planned: Boolean): GoalPlace = when {
        // Screen time can only be judged once the day is over.
        g.kind == GoalKind.SCREEN -> if (planned) GoalPlace.OPEN else GoalPlace.LATER
        Goals.met(g, value) == true && !g.weekly -> GoalPlace.DONE
        week.reached -> GoalPlace.DONE
        value != null && !Goals.auto(g.kind) -> GoalPlace.SKIPPED
        !planned -> GoalPlace.LATER
        else -> GoalPlace.OPEN
    }

    /** Done and all of today for the ring. Goals that rest today and screen time are left out. */
    fun ring(l: List<Pair<Goal, GoalPlace>>): Pair<Int, Int> = l.filter { it.first.kind != GoalKind.SCREEN && it.second != GoalPlace.LATER }.let { x -> x.count { it.second == GoalPlace.DONE } to x.size }
}
