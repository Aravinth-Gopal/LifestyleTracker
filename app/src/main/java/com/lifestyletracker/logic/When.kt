package com.lifestyletracker.logic

import com.lifestyletracker.data.Repeat
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/**
 * What a phrase such as "tomorrow at 5" can mean. The likeliest meaning comes first.
 * With [sure] false the user has to pick, because guessing could be plainly wrong.
 */
data class Moment(val options: List<Long>, val sure: Boolean, val hasTime: Boolean, val repeat: Repeat = Repeat.NONE)

/** Turns words about time into real dates. This is plain code on purpose: an AI makes mistakes with dates. */
object When {
    private val units = listOf("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve", "thirteen", "fourteen", "fifteen",
        "sixteen", "seventeen", "eighteen", "nineteen").withIndex().associate { it.value to it.index }
    private val tens = listOf("twenty", "thirty", "forty", "fifty").withIndex().associate { it.value to (it.index + 2) * 10 }
    private val days = listOf("mon", "tue", "wed", "thu", "fri", "sat", "sun")
    private val months = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
    private const val DAY = "(?:mon|tues?|wed(?:nes)?|thu(?:rs?)?|fri|sat(?:ur)?|sun)(?:day)?s?"
    private const val MONTH = "(?:jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|june?|july?|aug(?:ust)?|sep(?:t|tember)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)"

    /** "five thirty" becomes "5 30", "half past five" becomes "5:30". */
    fun digits(s: String): String {
        val w = s.lowercase().replace("a.m.", "am").replace("p.m.", "pm").replace("a.m", "am").replace("p.m", "pm").replace("o'clock", " ").replace("o’clock", " ").replace("oclock", " ")
            .replace(Regex("(?<=\\d)\\.(?=\\d{2}\\b)"), ":").replace(Regex("[,;!?]|\\.(?=\\s|$)"), " ").split(Regex("\\s+")).filter { it.isNotEmpty() }
        val out = mutableListOf<String>(); var i = 0
        while (i < w.size) {
            val t = tens[w[i]]; val u = units[w[i]]
            val next = w.getOrNull(i + 1)?.let { units[it] }?.takeIf { it in 1..9 }
            when { t != null && next != null -> { out += "${t + next}"; i++ }; t != null -> out += "$t"; u != null -> out += "$u"; else -> out += w[i] }
            i++
        }
        return out.joinToString(" ")
            .replace(Regex("\\bhalf past (\\d{1,2})\\b")) { "${it.groupValues[1]}:30" }
            .replace(Regex("\\bquarter past (\\d{1,2})\\b")) { "${it.groupValues[1]}:15" }
            .replace(Regex("\\bquarter to (\\d{1,2})\\b")) { val h = it.groupValues[1].toInt(); "${if (h == 1) 12 else h - 1}:45" }
            .replace(Regex("\\bbetween (\\d{1,2}(?::\\d{2})?(?: ?[ap]m)?) and (?=\\d)")) { "from ${it.groupValues[1]} to " }
            .replace(Regex("\\b(\\d{1,2}) ([0-5]\\d)\\b(?! ?(?:min|hour|hr|day|week|month|$MONTH))")) { if (it.groupValues[1].toInt() <= 23) "${it.groupValues[1]}:${it.groupValues[2]}" else it.value }
    }

    private const val NO_UNIT = "(?! ?(?:min|hour|hr|day|week|month|times|st\\b|nd\\b|rd\\b|th\\b|%|rs|rupee))"
    private val RANGE = Regex("\\b(?:from )?(\\d{1,2}(?::\\d{2})?)(?: ?(am|pm))? ?(?:to|till|until|-|–) ?(\\d{1,2}(?::\\d{2})?)(?: ?(am|pm))?\\b(?![-/\\d])$NO_UNIT")
    private class Range(val start: String, val minutes: Int, val place: IntRange)

    /** "3 to 4 pm" starts at 3 pm and takes 60 minutes. "11 to 1 pm" starts at 11 am. */
    private fun range(text: String): Range? {
        val m = RANGE.find(text) ?: return null
        val (a, halfA, b, halfB) = m.destructured
        fun clock(x: String) = x.split(':').let { it[0].toInt() * 60 + (it.getOrNull(1)?.toInt() ?: 0) }
        val from = clock(a); val to = clock(b)
        if (from >= 24 * 60 || to > 24 * 60) return null
        fun full(x: Int, half: String) = x % 720 + if (half == "pm") 720 else 0
        val length = when {
            from >= 13 * 60 || to >= 13 * 60 -> Math.floorMod(to - from, 1440)
            halfA.isNotEmpty() && halfB.isNotEmpty() -> Math.floorMod(full(to, halfB) - full(from, halfA), 1440)
            else -> Math.floorMod(to - from, 720)
        }
        if (length !in 5..720) return null
        // With only the end marked, the start is the closest such time before it.
        val half = halfA.ifEmpty { if (to >= 13 * 60 && from < 13 * 60) (if (from < 720) "am" else "pm") else if (halfB.isEmpty() || from >= 13 * 60) "" else if (Math.floorMod(full(to, halfB) - length, 1440) >= 720) "pm" else "am" }
        return Range("$a $half".trim(), length, m.range)
    }

    private const val AND = "(?: and(?: again| then| also)?(?: at| on)? | ?& ?| then(?: at| on)? )"
    private const val TIME = "\\d{1,2}(?::\\d{2})?(?: ?(?:am|pm))?"
    private val DAY_LIST = Regex("\\b$DAY(?:(?:$AND| )$DAY)+\\b")
    private val TIME_LIST = Regex("(?<![\\d:/])$TIME(?:$AND$TIME)+\\b(?![:/\\d])$NO_UNIT(?! $MONTH)")

    /** Splits "every monday and wednesday at 6" and "at 9 am and 9 pm" into one phrase for each day and time, so that none gets lost. */
    fun several(words: String): List<String> {
        val t = digits(words)
        val perDay = DAY_LIST.find(t)?.let { m -> Regex("\\b$DAY\\b").findAll(m.value).map { t.replaceRange(m.range, it.value) }.toList() } ?: listOf(t)
        return perDay.flatMap { d ->
            val m = TIME_LIST.find(d) ?: return@flatMap listOf(d)
            val times = Regex(TIME).findAll(m.value).map { it.value }.toList()
            fun clock(x: String) = Regex("\\d+").findAll(x).map { it.value.toInt() }.toList().let { it[0] % 12 * 60 + (it.getOrNull(1) ?: 0) }
            val half = Regex("[ap]m").find(times.last())?.value
            // "6 and 7 pm" are both in the evening, "11 and 1 pm" are not.
            times.map { x -> d.replaceRange(m.range, if (half == null || x.endsWith("m")) x else x + " " + if (clock(x) <= clock(times.last())) half else if (half == "pm") "am" else "pm") }
        }.distinct().take(7)
    }

    /** How long something planned takes, as in "3 to 4 pm" or "for two hours". */
    fun length(words: String): Int? = range(digits(words))?.minutes ?: Regex("\\bfor (.+)").find(words.lowercase())?.let { minutes(it.groupValues[1]) }

    /** Minutes in "twenty minutes", "an hour" or "1 and a half hours". */
    fun minutes(words: String): Int? {
        val t = digits(words)
        if (Regex("half an hour|half hour").containsMatchIn(t) && !Regex("\\d").containsMatchIn(t)) return 30
        val h = Regex("\\b(\\d{1,2}|an?)(?:[.:](5|30))?( and a half)? ?(?:hours?|hrs?|h)\\b( and a half)?").find(t)
        val m = Regex("\\b(\\d{1,3}) ?(?:minutes?|mins?|m)\\b").find(t)
        val hours = h?.let { (it.groupValues[1].toIntOrNull() ?: 1) * 60 + if (it.groupValues[2].isNotEmpty() || it.groupValues[3].isNotEmpty() || it.groupValues[4].isNotEmpty()) 30 else 0 }
        return if (hours == null && m == null) null else ((hours ?: 0) + (m?.groupValues?.get(1)?.toInt() ?: 0)).takeIf { it in 1..1440 }
    }

    /**
     * [now] is the moment the note was made. [dayStartMin] is when the user's day starts: before that, "tomorrow" could mean two days.
     * [defaultMin] is used for a day without a time. With [past] the phrase is about something that already happened.
     */
    fun read(words: String, now: Long, zone: ZoneId, dayStartMin: Int, defaultMin: Int, past: Boolean = false): Moment =
        meaning(words, now, zone, dayStartMin, defaultMin, past).let { m -> if (m.repeat != Repeat.WEEKDAYS) m else m.options.map { workday(it, zone) }.distinct().let { l -> m.copy(options = l, sure = m.sure || l.size == 1) } }

    /** The same time on that day, or on Monday if the day is in a weekend. */
    fun workday(at: Long, zone: ZoneId): Long {
        var t = Instant.ofEpochMilli(at).atZone(zone)
        while (t.dayOfWeek >= DayOfWeek.SATURDAY) t = t.plusDays(1)
        return t.toInstant().toEpochMilli()
    }

    private fun meaning(words: String, now: Long, zone: ZoneId, dayStartMin: Int, defaultMin: Int, past: Boolean): Moment {
        var t = " " + digits(words) + " "
        range(t)?.let { t = t.replaceRange(it.place, it.start) }
        val here = LocalDateTime.ofInstant(Instant.ofEpochMilli(now), zone)
        fun ms(d: LocalDateTime) = d.atZone(zone).toInstant().toEpochMilli()
        fun take(r: Regex): MatchResult? = r.find(t)?.also { t = t.replaceRange(it.range, " ") }
        val nothing = Moment(emptyList(), sure = true, hasTime = false)

        // How far away: "in 20 minutes", "an hour ago"
        take(Regex(" (?:in|after) (half an|an?|\\d{1,3})(?: and a half)? ?(minutes?|mins?|hours?|hrs?)\\b"))?.let { m ->
            val half = "half" in m.value; val n = m.groupValues[1].toIntOrNull()
            val min = if (m.groupValues[2].startsWith("m")) n ?: 1 else if (m.groupValues[1] == "half an") 30 else (n ?: 1) * 60 + if (half) 30 else 0
            return Moment(listOf(now + min * 60_000L), sure = true, hasTime = true)
        }
        if (past) take(Regex(" (half an|an?|\\d{1,3}) (minutes?|mins?|hours?|hrs?) (?:ago|back)\\b"))?.let { m ->
            val n = m.groupValues[1].toIntOrNull() ?: 1
            return Moment(listOf(now - (if (m.groupValues[2].startsWith("m")) n else if (m.groupValues[1] == "half an") 30 else n * 60) * 60_000L), sure = true, hasTime = true)
        }

        // Repeating
        var repeat = Repeat.NONE
        if (!past) {
            if (take(Regex(" (?:(?:every|each) (?:week ?day|working day)|(?:every |each |on )?(?:week ?days|working days)|(?:every |from )?mon(?:day)?s? ?(?:to|till|through|-) ?fri(?:day)?s?)\\b")) != null) repeat = Repeat.WEEKDAYS
            else if (take(Regex(" (?:every ?day|daily|each day|every single day)\\b")) != null) repeat = Repeat.DAILY
            else if (Regex(" (?:every|each) (?=morning|afternoon|evening|night)").find(t)?.also { t = t.replaceRange(it.range, " ") } != null) repeat = Repeat.DAILY
            else if (Regex(" (?:every|each) (?=(?:$DAY|weekend)\\b)").find(t)?.also { t = t.replaceRange(it.range, " ") } != null || take(Regex(" (?:every week|weekly|each week)\\b")) != null
                || Regex(" (?:mon|tues|wednes|thurs|fri|satur|sun)days\\b").containsMatchIn(t)) repeat = Repeat.WEEKLY
        }

        // Which day
        val smallHours = here.toLocalTime() < DayClock.time(dayStartMin) && dayStartMin < 12 * 60
        val myToday = if (smallHours) here.toLocalDate().minusDays(1) else here.toLocalDate()
        val before = Regex(" before (?:the |this |next )?(?:$DAY\\b|\\d{1,2}(?:st|nd|rd|th)|$MONTH)").containsMatchIn(t)
        var twoDays = false
        var otherWeek = false
        fun month(s: String) = months.indexOf(s.take(3)) + 1
        fun dayOf(y: Int, m: Int, d: Int) = runCatching { LocalDate.of(y, m, d) }.getOrNull()
        val today = here.toLocalDate()
        fun nextYearIfOver(d: LocalDate) = if (past) (if (d > today) d.minusYears(1) else d) else if (d < today) d.plusYears(1) else d
        var date: LocalDate? = null
        if (take(Regex(" (?:the )?day after tomorrow\\b")) != null) date = myToday.plusDays(2).also { twoDays = smallHours }
        else if (take(Regex(" (?:tomorrow|tmrw|tmr|tomo)\\b")) != null) date = myToday.plusDays(1).also { twoDays = smallHours }
        else if (take(Regex(" (?:day before yesterday)\\b")) != null) date = myToday.minusDays(2)
        else if (take(Regex(" (?:yesterday|last night)\\b"))?.also { if ("night" in it.value) t += "night " } != null) date = myToday.minusDays(1)
        else if (take(Regex(" today\\b")) != null) date = (if (past) myToday else today).also { twoDays = false }
        else if (Regex(" tonight\\b").containsMatchIn(t)) date = if (smallHours) today else myToday
        else take(Regex(" in (a|\\d{1,3}) (days?|weeks?|months?)\\b"))?.let { m ->
            val n = m.groupValues[1].toLongOrNull() ?: 1
            date = when (m.groupValues[2][0]) { 'd' -> today.plusDays(n); 'w' -> today.plusWeeks(n); else -> today.plusMonths(n) }
        } ?: take(Regex(" (?:the )?(\\d{1,2})(?:st|nd|rd|th)?(?: of)? ($MONTH)\\b"))?.let { m -> date = dayOf(today.year, month(m.groupValues[2]), m.groupValues[1].toInt())?.let(::nextYearIfOver) }
        ?: take(Regex(" ($MONTH)(?: the)? (\\d{1,2})(?:st|nd|rd|th)?(?![:\\d])\\b"))?.let { m -> date = dayOf(today.year, month(m.groupValues[1]), m.groupValues[2].toInt())?.let(::nextYearIfOver) }
        ?: take(Regex(" (\\d{1,2})/(\\d{1,2})(?:/\\d{2,4})?\\b"))?.let { m -> date = dayOf(today.year, m.groupValues[2].toInt(), m.groupValues[1].toInt())?.let(::nextYearIfOver) }
        ?: take(Regex(" (?:the )?(\\d{1,2})(?:st|nd|rd|th)\\b"))?.let { m ->
            val d = m.groupValues[1].toInt()
            date = if (past) (0L..2L).firstNotNullOfOrNull { n -> today.minusMonths(n).let { dayOf(it.year, it.monthValue, d) }?.takeIf { it <= today } }
            else (0L..2L).firstNotNullOfOrNull { n -> today.plusMonths(n).let { dayOf(it.year, it.monthValue, d) }?.takeIf { it >= today } }
        } ?: take(Regex(" (next |this |last |coming )?($DAY)\\b"))?.let { m ->
            val w = DayOfWeek.of(days.indexOf(m.groupValues[2].take(3)) + 1)
            date = if (past) myToday.with(TemporalAdjusters.previousOrSame(w)) else myToday.with(TemporalAdjusters.next(w)).let { if (it <= today && it != today) it.plusWeeks(1) else it }
            otherWeek = !past && m.groupValues[1].trim() == "next"
        } ?: if (take(Regex(" next week\\b")) != null) date = today.plusWeeks(1) else if (take(Regex(" next month\\b")) != null) date = today.plusMonths(1)
        else if (take(Regex(" (?:this |the )?weekend\\b")) != null) date = myToday.with(TemporalAdjusters.nextOrSame(DayOfWeek.SATURDAY))
        else if (take(Regex(" (?:the )?end of (?:the|this) month\\b")) != null) date = today.with(TemporalAdjusters.lastDayOfMonth()) else Unit
        if (before && date != null) date = date!!.minusDays(1).coerceAtLeast(today)
        val saidDay = date != null

        // What time
        val part = when {
            Regex(" morning\\b").containsMatchIn(t) -> 'm'; Regex(" (?:after)?noon\\b").containsMatchIn(t) && "afternoon" in t -> 'a'
            Regex(" evening\\b").containsMatchIn(t) -> 'e'; Regex(" (?:to)?night\\b").containsMatchIn(t) && "midnight" !in t -> 'n'; else -> null
        }
        val clear: LocalTime?; var unclear: Pair<Int, Int>? = null; var nextDay = false
        val exact = Regex("\\b(\\d{1,2})(?::(\\d{2}))? ?(am|pm)\\b").find(t)
        val plain = Regex("(?<![\\d:/])(\\d{1,2})(?::(\\d{2}))?(?![\\d:/])(?! ?(?:min|hour|hr|day|week|month|st\\b|nd\\b|rd\\b|th\\b|%|rs|rupee))").find(t)?.takeIf { it.groupValues[1].toInt() <= 23 }
        when {
            exact != null && exact.groupValues[1].toInt() in 1..12 -> clear = LocalTime.of(exact.groupValues[1].toInt() % 12 + if (exact.groupValues[3] == "pm") 12 else 0, exact.groupValues[2].toIntOrNull() ?: 0)
            "midnight" in t -> { clear = LocalTime.MIDNIGHT; nextDay = true }
            Regex(" noon\\b").containsMatchIn(t) -> clear = LocalTime.NOON
            plain != null -> {
                val h = plain.groupValues[1].toInt(); val m = plain.groupValues[2].toIntOrNull()?.takeIf { it < 60 } ?: 0
                when {
                    h == 0 || h > 12 -> clear = LocalTime.of(h, m)
                    part == 'm' -> clear = LocalTime.of(h % 12, m)
                    part == 'a' || part == 'e' -> clear = LocalTime.of(h % 12 + 12, m)
                    part == 'n' -> if (h in 5..11) clear = LocalTime.of(h + 12, m) else { clear = LocalTime.of(h % 12, m); nextDay = true }
                    else -> { clear = null; unclear = h to m }
                }
            }
            part != null -> clear = when (part) { 'm' -> LocalTime.of(9, 0); 'a' -> LocalTime.of(15, 0); 'e' -> LocalTime.of(19, 0); else -> LocalTime.of(21, 0) }
            else -> clear = null
        }

        if (past) {
            val day = date ?: myToday
            val all = if (unclear != null) listOf(unclear!!.first % 12, unclear!!.first % 12 + 12).map { day.atTime(it, unclear!!.second) }
            else listOfNotNull(clear?.let { (if (nextDay) day.plusDays(1) else day).atTime(it) })
            if (all.isEmpty()) return if (saidDay && day != myToday) Moment(listOf(ms(day.atTime(12, 0))), sure = true, hasTime = false) else Moment(listOf(now), sure = true, hasTime = false)
            // What already happened can't lie ahead, so take the latest moment that is over.
            val over = all.map(::ms).filter { it <= now }.maxOrNull() ?: all.map { ms(it.minusDays(1)) }.filter { it <= now }.maxOrNull() ?: now
            return Moment(listOf(over), sure = true, hasTime = true)
        }

        if (clear == null && unclear == null) {
            if (date == null) return if (repeat == Repeat.NONE) nothing else Moment(listOf(DayClock.next(defaultMin, now, zone)), sure = true, hasTime = false, repeat = repeat)
            fun at(d: LocalDate): Long = ms(d.atTime(DayClock.time(defaultMin))).let { v -> if (v > now) v else ms(here.plusHours(1).withMinute(0).withSecond(0).withNano(0).plusHours(if (here.minute > 0) 1 else 0)) }
            val list = (listOf(date!!) + (if (twoDays) listOf(date!!.plusDays(1)) else emptyList()) + (if (otherWeek) listOf(date!!.plusWeeks(1)) else emptyList())).map(::at)
            return Moment(list, sure = list.size == 1, hasTime = false, repeat = repeat)
        }
        fun times(d: LocalDate): List<LocalDateTime> = if (unclear != null) {
            val (h, m) = unclear!!
            // 1 to 6 and 12 almost always mean the afternoon.
            (if (h <= 6 || h == 12) listOf(h % 12 + 12, h % 12) else listOf(h % 12, h % 12 + 12)).map { d.atTime(it, m) }
        } else listOf((if (nextDay) d.plusDays(1) else d).atTime(clear))
        val list = (if (date != null) times(date!!) + (if (twoDays) times(date!!.plusDays(1)) else emptyList()) + (if (otherWeek) times(date!!.plusWeeks(1)) else emptyList())
        else (times(today) + times(today.plusDays(1))).let { l -> val f = l.filter { ms(it) > now }; if (unclear == null) f.take(1) else {
            // The next two moments the clock shows this time, the likelier one first.
            val soon = f.sorted().take(2); val h = unclear!!.first; if (h <= 6 || h == 12) soon.sortedByDescending { it.hour >= 12 } else soon } })
            .map(::ms).filter { it > now }.distinct()
        // The time is over today: then it is most likely meant for tomorrow, but the user should confirm.
        if (list.isEmpty()) return times(date!!.plusDays(1)).map(::ms).filter { it > now }.let { Moment(it.take(2), sure = false, hasTime = true, repeat = repeat) }
        val likely = unclear != null && (unclear!!.first <= 6 || unclear!!.first == 12) && !twoDays && !otherWeek
        // With two unclear things at once, first show the likelier half of the day for both dates.
        val shown = if (list.size > 2 && unclear != null) list.filterIndexed { i, _ -> i % 2 == 0 } + list.filterIndexed { i, _ -> i % 2 == 1 } else list
        return Moment(shown.take(4), sure = shown.size == 1 || likely, hasTime = true, repeat = repeat)
    }

    /** "from 2 to 3 in the afternoon" as a start and a length in minutes, if it is over already. */
    fun span(words: String, now: Long, zone: ZoneId, dayStartMin: Int): Pair<Long, Int>? {
        val t = digits(words); val r = range(t)?.takeIf { it.minutes <= 300 } ?: return null
        val part = Regex("^ (?:in the |this )?(?:morning|afternoon|evening)").find(t.substring(r.place.last + 1))?.value.orEmpty()
        return read(r.start + part, now - r.minutes * 60_000L, zone, dayStartMin, 0, past = true).options.first() to r.minutes
    }

    /** The next time a repeating reminder is due after [now]. */
    fun next(at: Long, repeat: Repeat, now: Long, zone: ZoneId): Long? {
        if (repeat == Repeat.NONE) return null
        var t = Instant.ofEpochMilli(at).atZone(zone)
        while (t.toInstant().toEpochMilli() <= now || (repeat == Repeat.WEEKDAYS && t.dayOfWeek >= DayOfWeek.SATURDAY)) t = if (repeat == Repeat.WEEKLY) t.plusWeeks(1) else t.plusDays(1)
        return t.toInstant().toEpochMilli()
    }
}
