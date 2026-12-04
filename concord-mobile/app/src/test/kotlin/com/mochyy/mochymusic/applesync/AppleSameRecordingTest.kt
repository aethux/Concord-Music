package com.mochyy.mochymusic.applesync

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppleSameRecordingTest {

    @Test
    fun `same title, artist and length is the same recording`() {
        assertTrue(
            AppleSameRecording.sameRecording(
                "Espresso", setOf("sabrina carpenter"), 175,
                "Espresso", setOf("Sabrina Carpenter"), 175,
            ),
        )
    }

    @Test
    fun `a different title is not`() {
        assertFalse(
            AppleSameRecording.sameRecording(
                "Espresso", setOf("sabrina carpenter"), 175,
                "Please Please Please", setOf("Sabrina Carpenter"), 175,
            ),
        )
    }

    @Test
    fun `a clearly different length is not`() {
        assertFalse(
            AppleSameRecording.sameRecording(
                "Espresso", setOf("sabrina carpenter"), 175,
                "Espresso", setOf("Sabrina Carpenter"), 240,
            ),
        )
    }

    @Test
    fun `no shared artist is not`() {
        assertFalse(
            AppleSameRecording.sameRecording(
                "Hello", setOf("adele"), 295,
                "Hello", setOf("lionel richie"), 295,
            ),
        )
    }
}
