package com.mochyy.mochymusic.applesync

import org.junit.Assert.assertEquals
import org.junit.Test

class ArtistSplitterTest {

    @Test
    fun `ampersand is split`() {
        assertEquals(
            listOf("Alan Walker", "Ava Max"),
            ArtistSplitter.splitName("Alan Walker & Ava Max"),
        )
    }

    @Test
    fun `comma, and and feat are split`() {
        assertEquals(
            listOf("Jay Trak", "Karan Aujla", "Someone"),
            ArtistSplitter.splitName("Jay Trak, Karan Aujla and Someone"),
        )
        assertEquals(
            listOf("Calvin Harris", "Dua Lipa"),
            ArtistSplitter.splitName("Calvin Harris feat. Dua Lipa"),
        )
    }

    @Test
    fun `a single name is left whole`() {
        assertEquals(listOf("Adele"), ArtistSplitter.splitName("Adele"))
    }

    @Test
    fun `whitespace and duplicate names collapse`() {
        assertEquals(
            listOf("Ava Max", "Alan Walker"),
            ArtistSplitter.splitName("  Ava   Max & ava max & Alan Walker "),
        )
    }
}
