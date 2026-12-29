package com.lifestyletracker.logic

import com.lifestyletracker.data.EnergyNeed
import com.lifestyletracker.data.Intake
import com.lifestyletracker.data.IntakeType
import com.lifestyletracker.data.Nap
import com.lifestyletracker.data.TaskItem
import com.lifestyletracker.data.TaskStatus

/** One follow-up question per check-in, chosen from the answers. */
object FollowUps {
    val review = listOf(
        "What went better today than you expected?",
        "What would you do differently tomorrow?",
        "What did today cost you, and was it worth it?",
        "What deserves the first hour tomorrow?",
    )

    fun options(energy: Int, mood: Int, planned: Boolean): List<String> = when {
        energy <= 2 && !planned -> listOf(
            "What are you avoiding right now?",
            "Is this rest, or is it hiding?",
        )
        energy <= 2 -> listOf(
            "Worth finishing now, or is this just stubbornness?",
            "What could you drop without anyone noticing?",
        )
        mood <= 2 -> listOf(
            "What would make the next hour a little lighter?",
            "What is bothering you most? One line will do.",
        )
        energy >= 4 && !planned -> listOf(
            "Good fuel, no destination. What deserves it?",
            "What would you be annoyed about not starting today?",
        )
        energy >= 4 -> listOf(
            "What would make this next hour count?",
            "You're on form. Is this the hardest thing on your list, or just the nicest?",
        )
        !planned -> listOf(
            "Did you choose this, or did it choose you?",
            "What was the plan before this happened?",
        )
        else -> listOf(
            "What's the next small step?",
            "What would \"done\" look like here?",
        )
    }

    /** [turn] rotates through the wording so it doesn't feel like a form. */
    fun pick(energy: Int, mood: Int, planned: Boolean, isReview: Boolean, turn: Int): String {
        val list = if (isReview) review else options(energy, mood, planned)
        return list[Math.floorMod(turn, list.size)]
    }
}

object TaskPicker {
    /** The open task that best suits a high-energy moment: most demanding first, then oldest. */
    fun pick(tasks: List<TaskItem>, now: Long): TaskItem? = tasks
        .filter { it.status == TaskStatus.OPEN && (it.hiddenUntil ?: 0) <= now && it.remindAt == null }
        .sortedWith(compareByDescending<TaskItem> { it.energyNeeded.ordinal }.thenBy { it.createdAt })
        .firstOrNull()

    fun label(e: EnergyNeed) = when (e) {
        EnergyNeed.LOW -> "Low energy"
        EnergyNeed.MEDIUM -> "Medium energy"
        EnergyNeed.HIGH -> "High energy"
    }
}

object Drinks {
    fun caffeineEstimate(list: List<Intake>): Int = list.sumOf { it.caffeineMgEstimate ?: 0 }
    fun count(list: List<Intake>, type: IntakeType): Int = list.count { it.type == type }
}

data class NapSummary(val minutes: Int, val count: Int, val averageChange: Double)

object NapStats {
    /** Only naps with an energy score both before and after can be compared. */
    fun byLength(naps: List<Nap>): List<NapSummary> = naps
        .filter { it.energyBefore != null && it.energyAfter != null }
        .groupBy { it.plannedMin }
        .map { (min, list) -> NapSummary(min, list.size, list.map { it.energyAfter!! - it.energyBefore!! }.average()) }
        .sortedBy { it.minutes }
}

object Tags {
    private val hash = Regex("#([\\p{L}\\p{M}\\p{N}_-]+)")

    /** Combines tags typed in the tag box with #hashtags written inside the note. */
    fun collect(text: String, typed: String): String =
        (typed.split(' ', ',', '\n').map { it.trim().trimStart('#') } + hash.findAll(text).map { it.groupValues[1] })
            .map { it.lowercase() }.filter { it.isNotBlank() }.distinct().joinToString(" ")
}
