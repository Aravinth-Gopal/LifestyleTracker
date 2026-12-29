package com.lifestyletracker

import com.lifestyletracker.logic.PhotoWords
import org.junit.Assert.assertEquals
import org.junit.Test

class PhotoWordsTest {
    @Test fun largePhotosShrinkAndSmallOnesStay() {
        assertEquals(2048 to 1536, PhotoWords.fit(4000, 3000)); assertEquals(1536 to 2048, PhotoWords.fit(3000, 4000))
        assertEquals(800 to 600, PhotoWords.fit(800, 600)); assertEquals(2048 to 1, PhotoWords.fit(100_000, 10))
    }
    @Test fun signsForBoldTextGoButTheWordsStay() {
        assertEquals("Shopping list\nMilk 2 l\n* Eggs", PhotoWords.clean("## **Shopping list**\nMilk 2 l  \n* Eggs\n"))
        assertEquals("a\n\nb", PhotoWords.clean("```text\na\n\n\n\nb\n```"))
    }
}
