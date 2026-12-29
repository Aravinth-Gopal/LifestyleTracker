package com.lifestyletracker.logic

/** The weekly insight in sentences: written by plain code, or by the AI and then checked by plain code. */
object WeekWords {
    private fun name(m: Metric) = if (m == Metric.PLANNED) "planned time" else m.title.lowercase()
    private fun list(l: List<String>) = if (l.size < 2) l.joinToString("") else l.dropLast(1).joinToString(", ") + " and " + l.last()

    private fun brief(l: Line): String = "${name(l.metric)} (${Weeks.difference(l.metric, l.value, l.before!!)})"

    fun plain(w: Week): String {
        if (w.lines.isEmpty()) return "There is no data for this week."
        if (w.baseline) return "This is your first full week, so it's the starting point. The comparing starts when there is a second full week."
        val parts = listOfNotNull(
            w.of(Change.BETTER).takeIf { it.isNotEmpty() }?.let { "Better: " + list(it.map(::brief)) + "." },
            w.of(Change.WORSE).takeIf { it.isNotEmpty() }?.let { "Worse: " + list(it.map(::brief)) + "." },
            w.of(Change.DIFFERENT).takeIf { it.isNotEmpty() }?.let { "Changed: " + list(it.map(::brief)) + "." },
            w.of(Change.SAME).takeIf { it.isNotEmpty() }?.let { "About the same: " + list(it.map { l -> name(l.metric) }) + "." },
        )
        return if (parts.isEmpty()) "There isn't enough data in both weeks to compare them." else parts.joinToString("\n")
    }

    /** One line for the notification. */
    fun short(w: Week): String = if (w.baseline) "Your first full week. This is the starting point." else listOfNotNull(
        w.of(Change.BETTER).takeIf { it.isNotEmpty() }?.let { "Better: " + list(it.map { l -> name(l.metric) }) },
        w.of(Change.WORSE).takeIf { it.isNotEmpty() }?.let { "Worse: " + list(it.map { l -> name(l.metric) }) }).joinToString(". ").ifEmpty { "About the same as the week before" } + "."

    const val RULES = """You write a short look back at someone's week. You get finished facts. Put them into 3 to 5 short sentences, at most 80 words, and speak to the person as "you".

Rules:
- Use only the facts. Copy every number exactly as it is written, with its unit. Never calculate anything and never add a number.
- Do not go through everything. Name all that got worse, and at most three things that got better, the biggest first.
- Say clearly what got worse, just as clearly as what got better. Do not hide it and do not soften it.
- Things that are about the same get one short mention together, or none.
- Vary the sentences. Do not start them all with "You" or "Your", and avoid "However".
- Do not explain why something changed. Do not write "because", "due to" or "thanks to".
- No advice, no medical words, no headings, no lists, no exclamation marks.
- Tone: a sharp, warm assistant with a little dry wit. Challenge, but never shame."""

    val EXAMPLES = listOf(
        "Steps: 6,420 a day. 1,200 a day more than the week before. Better.\nSleep: 6 h 10 min a night. 25 min a night less than the week before. Worse.\nCaffeine: about 95 mg a day. 20 mg a day more than the week before.\nMood, energy: about the same as the week before." to
            "Your legs had a good week: 6,420 steps a day, 1,200 a day more than the week before. Your bed saw less of you, with 6 h 10 min of sleep a night, 25 min a night less. Caffeine went up by 20 mg a day, to about 95 mg. Mood and energy stayed about the same.",
        "Screen time: 5 h 12 min a day. 40 min a day more than the week before. Worse.\nPlanned time: 71% of check-ins planned. 8 points higher than the week before. Better." to
            "Your phone got more of you: 5 h 12 min of screen time a day, 40 min a day more than the week before. That is the part to look at. On the other side, 71% of your check-ins were planned, 8 points higher.",
    )

    /** The finished facts the AI may use. */
    fun facts(w: Week): String {
        val same = w.of(Change.SAME)
        return (w.lines.filter { it.before != null && it.change != Change.SAME }.map { l ->
            "${l.metric.title}: ${Weeks.value(l.metric, l.value)}. ${Weeks.difference(l.metric, l.value, l.before!!)} than the week before." +
                when (l.change) { Change.BETTER -> " Better."; Change.WORSE -> " Worse."; else -> "" }
        } + listOfNotNull(same.takeIf { it.isNotEmpty() }?.let { "${it.joinToString { l -> l.metric.title }}: about the same as the week before." })).joinToString("\n")
    }

    private val names = mapOf(
        Metric.SCREEN to listOf("screen time", "screen", "screens", "phone"), Metric.OPENS to listOf("app opens", "opens", "opened"), Metric.MOOD to listOf("mood"), Metric.ENERGY to listOf("energy"),
        Metric.SLEEP to listOf("sleep", "slept", "bed", "night"), Metric.STEPS to listOf("steps", "legs", "walked", "walking"), Metric.CAFFEINE to listOf("caffeine", "coffee"),
        Metric.CONSISTENCY to listOf("consistency", "answered"), Metric.PLANNED to listOf("planned"), Metric.TASKS to listOf("tasks", "task"))
    private val up = setOf("more", "higher", "up", "rose", "risen", "increased", "climbed", "longer", "grew", "gained", "added")
    private val down = setOf("less", "fewer", "lower", "down", "dropped", "fell", "fallen", "decreased", "shorter", "slipped", "shrank", "lost", "cut")
    private val good = setOf("better", "improved", "improvement"); private val bad = setOf("worse", "worsened", "declined")
    private val reasons = Regex("\\b(because|due to|thanks to|caused?|causing|leads? to|led to|result of|resulted)\\b", RegexOption.IGNORE_CASE)
    private val number = Regex("\\d[\\d,]*(?:\\.\\d+)?")
    private fun numbers(s: String) = number.findAll(s).map { it.value.trimEnd(',').replace(",", "") }.toSet()

    /** Null when the text is right, otherwise what is wrong with it. An AI can turn a number or a direction around, so nothing is trusted. */
    fun problem(text: String, w: Week): String? {
        if (text.isBlank()) return "empty"
        if (text.split(Regex("\\s+")).size > 110) return "too long"
        reasons.find(text)?.let { return "gives a reason: ${it.value}" }
        val lines = w.lines.filter { it.before != null }.associateBy { it.metric }
        fun allowed(m: Metric): Set<String> = lines[m]?.let { numbers(Weeks.value(m, it.value) + " " + if (it.change == Change.SAME) "" else Weeks.difference(m, it.value, it.before!!)) }.orEmpty()
        val spelled = Neat.numbers(text.replace(number, " ")); val everything = lines.keys.flatMap(::allowed).toSet()
        (spelled - everything).firstOrNull()?.let { return "new number: $it" }
        for (sentence in text.split(Regex("(?<=[.!?])\\s+|\\n+"))) {
            var about = emptySet<Metric>()
            for (clause in sentence.split(Regex("(?<!\\d),|,(?!\\d{3})|;|:|\\s-\\s|—|\\b(?:but|while|though|although|yet)\\b"))) {
                val t = clause.lowercase(); val w2 = t.split(Regex("[^a-z]+")).toSet()
                // A part without its own subject goes on about the one before, as in "sleep was 6 h, 25 min less".
                names.filter { (_, l) -> l.any { Regex("\\b${Regex.escape(it)}\\b").containsMatchIn(t) } }.keys.takeIf { it.isNotEmpty() }?.let { about = it }
                val mine = about.mapNotNull { lines[it] }
                val n = numbers(clause)
                if (n.isNotEmpty() && (mine.isEmpty() || !mine.flatMap { allowed(it.metric) }.containsAll(n))) return "wrong number in: ${clause.trim()}"
                val rose = w2.any { it in up }; val fell = w2.any { it in down }
                if (mine.isEmpty()) continue
                if (about.size > mine.size && (rose || fell)) return "no comparison for: ${clause.trim()}"
                if (rose != fell) for (l in mine) if (l.change == Change.SAME || (l.value > l.before!!) != rose) return "wrong direction in: ${clause.trim()}"
                if (w2.any { it in good } && mine.any { it.change != Change.BETTER }) return "not better: ${clause.trim()}"
                if (w2.any { it in bad } && mine.any { it.change != Change.WORSE }) return "not worse: ${clause.trim()}"
            }
        }
        // Whatever got worse must be mentioned, or the text would only tell the nice half.
        leftOut(text, w).firstOrNull()?.let { return "leaves out what got worse: ${it.metric.title}" }
        return null
    }

    private fun leftOut(text: String, w: Week): List<Line> = text.lowercase().let { t -> w.of(Change.WORSE).filter { l -> names.getValue(l.metric).none { Regex("\\b${Regex.escape(it)}\\b").containsMatchIn(t) } } }

    /** Adds what got worse but was left out. */
    fun complete(text: String, w: Week): String = leftOut(text, w).let { l -> if (text.isBlank() || l.isEmpty()) text else "$text Also worse: ${list(l.map(::brief))}." }

    fun clean(answer: String) = Neat.clean(answer).replace("!", ".").replace(Regex("\\s*\\n+\\s*"), " ").trim()
}
