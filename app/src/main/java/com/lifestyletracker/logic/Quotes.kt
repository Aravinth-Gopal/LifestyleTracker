package com.lifestyletracker.logic

/** Short lines for the top of Home and Today. All are old enough to be free to use, and none is made up. */
object Quotes {
    private val lines = listOf(
        "We suffer more often in imagination than in reality." to "Seneca",
        "While we are postponing, life speeds by." to "Seneca",
        "Nothing, Lucilius, is ours, except time." to "Seneca",
        "The soul is dyed by the thoughts." to "Marcus Aurelius",
        "Well done is better than well said." to "Benjamin Franklin",
        "Little strokes fell great oaks." to "Benjamin Franklin",
        "Lost time is never found again." to "Benjamin Franklin",
        "He that can have patience can have what he will." to "Benjamin Franklin",
        "Great works are performed, not by strength, but by perseverance." to "Samuel Johnson",
        "Nothing great was ever achieved without enthusiasm." to "Ralph Waldo Emerson",
        "It is never too late to give up our prejudices." to "Henry David Thoreau",
        "How poor are they that have not patience!" to "William Shakespeare",
        "To climb steep hills requires slow pace at first." to "William Shakespeare",
        "Joy's soul lies in the doing." to "William Shakespeare",
        "Sweet are the uses of adversity." to "William Shakespeare",
        "If you shed tears when you miss the sun, you also miss the stars." to "Rabindranath Tagore",
        "Rest belongs to the work as the eyelids to the eyes." to "Rabindranath Tagore",
        "The butterfly counts not months but moments, and has time enough." to "Rabindranath Tagore",
        "Forever is composed of nows." to "Emily Dickinson",
        "I dwell in Possibility." to "Emily Dickinson",
        "I'm not afraid of storms, for I'm learning how to sail my ship." to "Louisa May Alcott",
        "What do we live for, if it is not to make life less difficult to each other?" to "George Eliot",
        "A thing of beauty is a joy for ever." to "John Keats",
        "Fall seven times, stand up eight." to "Japanese proverb",
        "Many hands make light work." to "Proverb",
        "A smooth sea never made a skilled sailor." to "Proverb",
        "Where there's a will, there's a way." to "Proverb",
        "Rome wasn't built in a day." to "Proverb",
    ).map { (text, who) -> "“$text” · $who" }

    /** Changes every 3 hours. [page] gives two pages different lines at the same time. */
    fun at(now: Long, own: List<String>, page: Int): String {
        val all = own.filter { it.isNotBlank() } + lines
        // Steps through the list in a mixed order, and shows every line once before any comes back.
        var step = 11; while (all.size > 1 && gcd(step, all.size) != 1) step++
        return all[Math.floorMod(now / (3 * 3_600_000L) * step + page * (all.size / 2), all.size.toLong()).toInt()]
    }
    private fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)
}
