package com.mochyy.mochymusic.ui.screens.library

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mochyy.mochymusic.db.InternalDatabase
import com.mochyy.mochymusic.db.MusicDatabase
import com.mochyy.mochymusic.db.entities.AlbumEntity
import com.mochyy.mochymusic.db.entities.ArtistEntity
import com.mochyy.mochymusic.db.entities.SongArtistMap
import com.mochyy.mochymusic.db.entities.SongEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDateTime

/** F13: the doctor's checks and its one explicit action, against a known library. */
@RunWith(AndroidJUnit4::class)
class LibraryDoctorTest {
    private lateinit var room: InternalDatabase
    private lateinit var database: MusicDatabase

    @Before
    fun setUp() {
        room = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(), InternalDatabase::class.java,
        ).allowMainThreadQueries().build()
        database = MusicDatabase(room)

        // a song with no length, and the same title/artist twice
        database.insert(SongEntity(id = "nolength", title = "No Length", duration = 0, inLibrary = LocalDateTime.now()))
        database.insert(SongEntity(id = "dup1", title = "Twin", duration = 200, inLibrary = LocalDateTime.now()))
        database.insert(SongEntity(id = "dup2", title = "Twin", duration = 201, inLibrary = LocalDateTime.now()))
        database.insert(ArtistEntity(id = "twinartist", name = "Twin Artist"))
        database.insert(SongArtistMap("dup1", "twinartist", 0))
        database.insert(SongArtistMap("dup2", "twinartist", 0))
        // an artist nothing links to, and an empty album
        database.insert(ArtistEntity(id = "emptyartist", name = "Empty Artist"))
        database.insert(AlbumEntity(id = "emptyalbum", title = "Empty Album", songCount = 0, duration = 0))
    }

    @After
    fun tearDown() = room.close()

    @Test
    fun checksFindWhatWasPutThere() = runBlocking {
        val findings = LibraryDoctor.run(database).associateBy { it.category }

        assertEquals(1, findings[DoctorCategory.NoLength]?.count)
        assertEquals(1, findings[DoctorCategory.Duplicates]?.count)
        assertEquals(1, findings[DoctorCategory.EmptyArtists]?.count)
        assertEquals(1, findings[DoctorCategory.EmptyAlbums]?.count)
    }

    @Test
    fun theListAndTheDetailMatchTheFinding() = runBlocking {
        val items = LibraryDoctor.items(database, DoctorCategory.Duplicates)
        assertEquals(setOf("dup1", "dup2"), items.map { it.id }.toSet())

        val detail = LibraryDoctor.details(database, DoctorCategory.Duplicates, "dup1")
        assertEquals(listOf("dup2"), detail.otherIds)
    }

    @Test
    fun deletingTheEmptyAlbumLeavesTheRestAlone() = runBlocking {
        LibraryDoctor.apply(database, DoctorCategory.EmptyAlbums, listOf("emptyalbum"))

        assertNull(database.album("emptyalbum").first())
        assertNotNull(database.getSongById("nolength"))
    }

    @Test
    fun duplicateCopiesAreReportedNotDeleted() = runBlocking {
        // the doctor never removes a duplicate on its own: deleting the copies is a person's choice
        val before = LibraryDoctor.run(database).first { it.category == DoctorCategory.Duplicates }
        assertTrue(before.count > 0)
        assertNotNull(database.getSongById("dup1"))
        assertNotNull(database.getSongById("dup2"))
    }
}