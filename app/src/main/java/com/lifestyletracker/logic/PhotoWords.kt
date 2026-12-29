package com.lifestyletracker.logic

/** What Gemma is asked to do with a photo, and how its answer is tidied. */
object PhotoWords {
    const val PROMPT = "This is a photo from my notes. Write down what I may need from it later.\n" +
        "First line: in a few words, what this is.\n" +
        "Then copy all the text you can read, exactly as it is written, line by line, with all numbers, dates, times and prices.\n" +
        "Write [unclear] where you can't read something. Never guess.\n" +
        "If there is no text, describe what the photo shows in one or two sentences.\n" +
        "Write only this, with no introduction."
    /** Longest side in pixels. More than this only costs memory, because the model shrinks the photo anyway. */
    const val LONGEST = 2048
    /** The most detail that this model file offers for one picture. The full Gemma 4 goes up to 1120. In tests, 280 was enough for a full page of small print. */
    const val DETAIL = 280

    /** The new size of a photo so that its longest side fits. Small photos stay as they are. */
    fun fit(w: Int, h: Int): Pair<Int, Int> {
        val big = maxOf(w, h)
        if (big <= LONGEST) return w to h
        return (w.toLong() * LONGEST / big).toInt().coerceAtLeast(1) to (h.toLong() * LONGEST / big).toInt().coerceAtLeast(1)
    }

    /** Takes away the signs that models use for bold text and headings. */
    fun clean(s: String) = s.lines().joinToString("\n") { it.replace("**", "").replace(Regex("^#+ "), "").trimEnd() }
        .replace(Regex("^```\\w*$", RegexOption.MULTILINE), "").replace(Regex("\n{3,}"), "\n\n").trim()
}
