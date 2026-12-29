package com.lifestyletracker

import com.lifestyletracker.data.Repeat
import com.lifestyletracker.data.SuggestionKind.ACTIVITY
import com.lifestyletracker.data.SuggestionKind.EVENT
import com.lifestyletracker.data.SuggestionKind.NAP
import com.lifestyletracker.data.SuggestionKind.REMINDER
import com.lifestyletracker.data.SuggestionKind.TASK
import com.lifestyletracker.data.SuggestionKind.WAKE
import com.lifestyletracker.logic.Finds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

class FindsTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val now = LocalDateTime.parse("2026-12-28T14:00").atZone(zone).toInstant().toEpochMilli()
    private fun text(at: Long?) = at?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDateTime().toString() }
    private fun read(answer: String, note: String) = Finds.read(answer, note, "n", now, zone, 240, 600)

    @Test fun `the example gives the right suggestions`() {
        val (note, answer) = Finds.EXAMPLES[0]
        val f = read(answer, note)
        assertEquals(listOf(REMINDER, TASK, EVENT, ACTIVITY), f.map { it.kind }); assertEquals("2027-01-01T11:00,2027-01-01T23:00", f[2].choices().joinToString(",") { text(it)!! })
        assertEquals("Call Arun", f[0].title); assertEquals("2026-12-29T16:30", text(f[0].at))
        assertNull(f[1].at); assertEquals("2026-12-28T09:00", text(f[3].at)); assertEquals(2, f[3].energy); assertEquals(4, f[3].mood); assertNull(f[0].energy)
    }

    @Test fun `naps, waking up and repeating reminders`() {
        val (note, answer) = Finds.EXAMPLES[1]
        val f = read(answer, note)
        assertEquals(listOf(NAP, WAKE, REMINDER), f.map { it.kind })
        assertEquals(40, f[0].minutes); assertEquals(4, f[0].energy); assertNull(f[0].mood); assertEquals(now, f[0].at)
        assertEquals(Repeat.DAILY, f[2].repeat); assertEquals("2026-12-28T21:00", text(f[2].at))
    }

    @Test fun `the user's own example`() {
        val f = read("NAP | - | now\nFEEL | energy good, mood good | -", "Took a nap now, feeling good and energetic").single()
        assertEquals(NAP, f.kind); assertNull("the length must be asked", f.minutes); assertEquals(now, f.at); assertFalse(f.hasTime); assertEquals(4, f.energy); assertEquals(4, f.mood)
    }

    @Test fun `invented things and invented times are thrown away`() {
        assertEquals("said in words", "2026-12-29T17:00", text(read("REMIND | Call Ravi | tomorrow at 5 pm", "call ravi tomorrow at five pm").single().at)); assertNull(read("REMIND | Call Ravi | at 7 pm", "remind me to call ravi").single().at)
        assertTrue(read("TASK | Book a flight to Paris | tomorrow", "need to buy milk").isEmpty())
        val f = read("TASK | Buy milk | next friday at 6 pm", "need to buy milk").single()
        assertEquals(TASK, f.kind); assertNull(f.at); assertTrue(f.choices().isEmpty())
        assertTrue(read("NONE", "nice film").isEmpty()); assertTrue(read("Here is the list:", "nice film").isEmpty())
    }

    @Test fun `a day is a due date, a clock time is a reminder`() {
        assertEquals(TASK, read("TASK | Finish the tax thing | by friday", "finish the tax thing by friday").single().kind)
        assertEquals(REMINDER, read("TASK | Pay the bill | tomorrow at 5 pm", "pay the bill tomorrow at 5 pm").single().kind)
    }

    @Test fun `appointments go to the calendar`() {
        val f = read("REMIND | Dentist appointment | tomorrow at 5\nEVENT | Meeting with the client | friday from 3 to 4 pm\nEVENT | Karthik's wedding | on the 14th\nTASK | Lunch with Priya | tomorrow", "dentist appointment tomorrow at 5 meeting with the client friday from 3 to 4 pm karthik's wedding on the 14th lunch with priya tomorrow")
        assertEquals(listOf(EVENT, EVENT, EVENT, EVENT), f.map { it.kind })
        assertEquals("2026-12-29T17:00", text(f[0].at)); assertNull(f[0].minutes); assertEquals("2027-01-01T15:00", text(f[1].at)); assertEquals(60, f[1].minutes)
        assertEquals("2027-01-14T10:00", text(f[2].at)); assertFalse("a day without a time", f[2].hasTime)
    }

    @Test fun `doing something about an appointment is not an appointment`() {
        assertEquals(TASK, read("TASK | Book the dentist appointment | by friday", "book the dentist appointment by friday").single().kind)
        assertEquals(REMINDER, read("REMIND | Prepare for the meeting | tomorrow at 9 am", "prepare for the meeting tomorrow at 9 am").single().kind)
        assertEquals("they asked for a reminder", REMINDER, read("EVENT | Dentist | tomorrow at 5", "remind me about the dentist tomorrow at 5").single().kind)
        assertEquals("no day at all", TASK, read("EVENT | Meet the landlord | -", "need to meet the landlord").single().kind)
        val asks = read("EVENT | Annual day function | in summer", "annual day function in summer").single(); assertEquals(EVENT, asks.kind); assertNull(asks.at); assertTrue(asks.choices().isEmpty())
        assertTrue(read("EVENT | Trip to Goa | next week", "we might do a trip to goa next week").isEmpty())
    }

    @Test fun `alarms`() {
        val f = read("WAKE | Wake me up | at 6\nWAKE | Wake me up | at 6 30", "wake me up at 6 and again at 6 30"); assertEquals(listOf("2026-12-29T06:00", "2026-12-29T06:30"), f.map { text(it.at) })
        val medicine = read("WAKE | Alarm for medicine | at 5", "set an alarm for medicine at 5").single(); assertEquals("Medicine", medicine.title); assertEquals("2026-12-28T17:00", text(medicine.at)); assertEquals(2, medicine.choices().size)
        val plain = read("WAKE | Set alarm | at 5", "set an alarm at 5").single(); assertEquals("Alarm", plain.title); assertEquals("2026-12-28T17:00", text(plain.at))
        val noTime = read("WAKE | Wake me up | tomorrow morning", "wake me up tomorrow morning").single(); assertNull(noTime.at); assertTrue(noTime.choices().isEmpty())
        assertEquals(Repeat.DAILY, read("WAKE | Wake me up | every day at 7", "wake me up every day at 7").single().repeat)
        val friday = read("WAKE | Wake me up | friday at 6", "wake me up friday at 6").single(); assertEquals("2027-01-01T06:00", text(friday.at))
    }

    @Test fun `unclear times stay open`() {
        val f = read("REMIND | Call Ravi | tomorrow at 8", "call ravi tomorrow at 8").single()
        assertNull(f.at); assertFalse(f.sure); assertEquals(2, f.choices().size)
    }

    /** Real answers from Gemma, with what went wrong before. */
    @Test fun `lessons from the first exam`() {
        val wake = read("REMIND | Dentist appointment | tomorrow at 5\nWAKE | Wake me up | at 6 30\nDID | Meeting went well | today\nFEEL | good | -", "um so tomorrow dentist at 5 need to buy milk on the way wake me at 6 30 oh and today's meeting went well feeling good")
        assertEquals("2026-12-29T06:30", text(wake[1].at)); assertEquals(4, wake[2].mood)
        assertTrue(read("TASK | Quit the gym | -\nDID | Went to the gym | twice in november", "i might quit the gym i don't know its too expensive and i went only twice in november").isEmpty())
        assertEquals(listOf("Send photos to priya"), read("TASK | Send photos to priya | in an hour\nREMIND | Trip might move to march | -", "had lunch with priya she said the trip might move to march i should send her the photos in an hour").map { it.title })
        assertEquals(listOf(TASK, TASK), read("REMIND | Call Amma | -\nREMIND | Call Appa about train tickets | -", "call appa first about the train tickets then amma").map { it.kind })
        assertEquals(REMINDER, read("REMIND | Call Amma | -", "remind me to call amma").single().kind)
        assertEquals(4, read("DID | Went to the gym | in the morning\nFEEL | energy low, mood happy | -", "went to the gym in the morning feeling tired but happy").single().mood)
        val nap = read("NAP | 1 hour | in the afternoon", "slept from 1 to 1 30 in the afternoon woke up with a headache").single()
        assertEquals("2026-12-28T13:00", text(nap.at)); assertEquals(30, nap.minutes); assertTrue(nap.hasTime)
        assertEquals("2027-01-12T10:00", text(read("TASK | Pack by the 12th | -", "just need to pack by the 12th").single().at)); assertNull(read("TASK | Read 5 pages | -", "read 5 pages").single().at)
        read("DID | Took a nap | now\nREMIND | Call Ravi | tomorrow at 8\nTASK | Buy milk | -\nFEEL | energy good, mood good | -", "took a nap now feeling good and energetic and call ravi tomorrow at 8 and buy milk").let {
            assertEquals(listOf(NAP, REMINDER, TASK), it.map { x -> x.kind }); assertEquals(4, it[0].energy); assertNull(it[0].minutes)
        }
        assertNull(read("NAP | 1 hour | -", "took a nap, felt better").single().minutes)
    }

    /** Real answers from Gemma, with what went wrong before. */
    @Test fun `lessons from the second exam`() {
        val medicine = read("WAKE | Set an alarm | for the medicine | at 5", "set an alarm for 5 for the medicine").single()
        assertEquals("Medicine", medicine.title); assertEquals("2026-12-28T17:00", text(medicine.at))
        val flight = read("EVENT | Flight to chennai | saturday at 6 10 in the morning\nWAKE | Wake me | at 3 30 that day", "flight to chennai on saturday at 6 10 in the morning wake me at 3 30 that day")
        assertEquals(listOf("2027-01-02T06:10", "2027-01-02T03:30"), flight.map { text(it.at) }); assertEquals(WAKE, flight[1].kind)
        assertNull("nothing to refer to", read("WAKE | Wake me | at 3 30 that day", "wake me at 3 30 that day").single().at)
        val yoga = read("TASK | Yoga class | every monday and wednesday at 6 pm", "yoga class every monday and wednesday at 6 pm")
        assertEquals(listOf(EVENT, EVENT), yoga.map { it.kind }); assertEquals(listOf("2027-01-04T18:00", "2026-12-30T18:00"), yoga.map { text(it.at) }); assertTrue(yoga.all { it.repeat == Repeat.WEEKLY })
        val call = read("EVENT | Call Ravi | tomorrow at 8", "call ravi tomorrow at 8").single(); assertEquals(REMINDER, call.kind); assertEquals(2, call.choices().size)
        val nap = read("NAP | 1 hour | from 2 to 3 in the afternoon", "slept from 2 to 3 in the afternoon woke up with a headache").single(); assertEquals("2026-12-27T14:00", text(nap.at)); assertEquals(60, nap.minutes)
        val tablet = read("REMIND | Take the tablet | every day at 9 am and 9 pm", "take the tablet every day at 9 am and 9 pm"); assertEquals(listOf("2026-12-29T09:00", "2026-12-28T21:00"), tablet.map { text(it.at) }); assertTrue(tablet.all { it.repeat == Repeat.DAILY })
        val work = read("WAKE | Wake me up | every weekday at 7", "wake me up every weekday at 7").single(); assertEquals(Repeat.WEEKDAYS, work.repeat); assertEquals("2026-12-29T07:00", text(work.at))
        val named = read("REMIND | Set an alarm for medicine | 11 am", "wake me up on friday at 6 and set an alarm for 11 am for the medicine").single(); assertEquals(WAKE, named.kind); assertEquals("Medicine", named.title); assertEquals("2026-12-29T11:00", text(named.at))
        assertEquals(WAKE, read("REMIND | Wake me up | at 7", "wake me up at 7").single().kind); assertEquals(TASK, read("TASK | Buy an alarm clock | tomorrow", "buy an alarm clock tomorrow").single().kind)
        val checkUp = read("EVENT | Check-up at the hospital | friday at 4", "check-up at the hospital friday at 4").single(); assertEquals(EVENT, checkUp.kind)
    }

    @Test fun `looking again doesn't repeat old suggestions`() {
        val yoga = read("EVENT | Yoga class | every monday and wednesday at 6 pm", "yoga class every monday and wednesday at 6 pm")
        assertEquals("Wednesday is still new", listOf(yoga[1].options), Finds.fresh(yoga, listOf(yoga[0].copy(state = com.lifestyletracker.data.SuggestionState.ADDED))).map { it.options })
        val a = read("TASK | Buy milk | -", "buy milk and call ravi"); val b = read("TASK | Buy milk | -\nTASK | Call Ravi | -", "buy milk and call ravi")
        assertEquals(listOf("Call Ravi"), Finds.fresh(b, a.map { it.copy(state = com.lifestyletracker.data.SuggestionState.ADDED) }).map { it.title }); assertEquals("dismissed ones may come back when asked", 2, Finds.fresh(b, a.map { it.copy(state = com.lifestyletracker.data.SuggestionState.DISMISSED) }).size)
    }
}
