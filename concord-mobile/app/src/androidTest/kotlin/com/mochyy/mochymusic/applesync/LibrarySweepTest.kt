package com.mochyy.mochymusic.applesync

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mochyy.mochymusic.db.InternalDatabase
import com.mochyy.mochymusic.db.MusicDatabase
import com.mochyy.mochymusic.db.entities.AlbumArtistMap
import com.mochyy.mochymusic.db.entities.AlbumEntity
import com.mochyy.mochymusic.db.entities.ArtistEntity
import com.mochyy.mochymusic.db.entities.SongAlbumMap
import com.mochyy.mochymusic.db.entities.SongArtistMap
import com.mochyy.mochymusic.db.entities.SongEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDateTime

/**
 * F13: the sweep that runs at the end of a sync. It must remove rows nothing can show and leave
 * everything that a page still needs.
 */
@RunWith(AndroidJUnit4::class)
class LibrarySweepTest {
    private lateinit var room: InternalDatabase
    private lateinit var database: MusicDatabase

    @Before
    fun setUp() {
        room = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(), InternalDatabase::class.java,
        ).allowMainThreadQueries().build()
        database = MusicDatabase(room)

        // a real album with a song, and an artist credited only on that album: both stay
        database.insert(AlbumEntity(id = "real", title = "Real", songCount = 1, duration = 10))
        database.insert(SongEntity(id = "song", title = "Song", duration = 10, inLibrary = LocalDateTime.now(), albumId = "real"))
        database.insert(SongAlbumMap("song", "real", 0))
        database.insert(ArtistEntity(id = "band", name = "Band"))
        database.insert(SongArtistMap("song", "band", 0))
        database.insert(ArtistEntity(id = "creditonly", name = "Album Credit"))
        database.insert(AlbumArtistMap("real", "creditonly", 0))

        // an empty album, its artist credit, and an artist with no links at all: all go
        database.insert(AlbumEntity(id = "empty", title = "Empty", songCount = 0, duration = 0))
        database.insert(ArtistEntity(id = "ghost", name = "Ghost"))
        database.insert(AlbumArtistMap("empty", "ghost", 0))
        database.insert(ArtistEntity(id = "orphan", name = "Orphan"))
    }

    @After
    fun tearDown() = room.close()

    @Test
    fun emptiesGoAndCreditsOnRealAlbumsStay() = runBlocking {
        val result = LibrarySweep.run(database)

        assertNull(database.album("empty").first())
        assertNull(database.artist("ghost").first())
        assertNull(database.artist("orphan").first())

        assertNotNull(database.album("real").first())
        assertNotNull(database.artist("band").first())
        // credited on an album that still has its song: the album header needs this name
        assertNotNull(database.artist("creditonly").first())

        assertEquals(1, result.albums)
    }
}