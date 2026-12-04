package com.mochyy.mochymusic.db.entities

import androidx.compose.runtime.Immutable
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.music.innertube.YouTube
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDateTime

@Immutable
@Entity(
    tableName = "song",
    indices = [
        Index(
            value = ["albumId"]
        ),
        Index(
            value = ["title"]
        ),
    ]
)
data class SongEntity(
    @PrimaryKey val id: String,
    val title: String,
    val duration: Int = -1,
    val thumbnailUrl: String? = null,
    val albumId: String? = null,
    val albumName: String? = null,
    @ColumnInfo(defaultValue = "0")
    val explicit: Boolean = false,
    val year: Int? = null,
    val date: LocalDateTime? = null,
    val dateModified: LocalDateTime? = null,
    val liked: Boolean = false,
    val likedDate: LocalDateTime? = null,
    val totalPlayTime: Long = 0,
    val inLibrary: LocalDateTime? = null,
    /**
     * Concord: the song's place in Apple's own library order, 0 = newest added. Apple sends no
     * per-song date, so the position is what we keep. The column is still called `appleAddedAt`
     * because `MIGRATION_46_47` already added it under that name on the debug install; renaming a
     * column means rebuilding the table, which is not worth it for a name.
     */
    @ColumnInfo(name = "appleAddedAt")
    val appleOrder: Int? = null,
    val dateDownload: LocalDateTime? = null,
    @ColumnInfo(name = "isLocal", defaultValue = false.toString())
    val isLocal: Boolean = false,
    // Concord: which catalogue the row came from — SongSource.YouTube for what YouTube serves,
    // LOCAL for a file on this phone, APPLE for an imported Apple Music song (PLAN §9). Written on
    // every insert; MIGRATION_45_46 classified the rows that already existed.
    @ColumnInfo(defaultValue = "YOUTUBE")
    val source: String = SongSource.YouTube,
    val libraryAddToken: String? = null,
    val libraryRemoveToken: String? = null,
    @ColumnInfo(defaultValue = "0")
    val lyricsOffset: Int = 0,
    @ColumnInfo(defaultValue = true.toString())
    val romanizeLyrics: Boolean = true,
    @ColumnInfo(defaultValue = "0")
    val isDownloaded: Boolean = false,
    @ColumnInfo(name = "isUploaded", defaultValue = false.toString())
    val isUploaded: Boolean = false,
    @ColumnInfo(name = "isVideo", defaultValue = false.toString())
    val isVideo: Boolean = false,
    @ColumnInfo(name = "localUri", defaultValue = "NULL")
    val localUri: String? = null,
    // in the library only because it was liked, so its album stays out of Albums unless the old way is on
    @ColumnInfo(defaultValue = "0")
    val addedByLike: Boolean = false,
    // a local file's genre tag, "" once read from a file that has none, null until it's been read
    val genre: String? = null,
) {
    fun localToggleLike() = copy(
        liked = !liked,
        likedDate = if (!liked) LocalDateTime.now() else null,
    )

    fun toggleLike() = copy(
        liked = !liked,
        likedDate = if (!liked) LocalDateTime.now() else null,
        inLibrary = if (!liked) inLibrary ?: LocalDateTime.now() else inLibrary,
        addedByLike = if (!liked && inLibrary == null) true else addedByLike,
    ).also {
        CoroutineScope(Dispatchers.IO).launch {
            YouTube.likeVideo(id, !liked)
        }
    }

    // byLike is for the youtube sync, where a liked song lands in the library on its own
    fun toggleLibrary(syncToYouTube: Boolean = true, byLike: Boolean = false) = copy(
        liked = if (inLibrary == null) liked else false,
        inLibrary = if (inLibrary == null) LocalDateTime.now() else null,
        likedDate = if (inLibrary == null) likedDate else null,
        addedByLike = inLibrary == null && byLike,
    ).also {
        if (syncToYouTube) {
            CoroutineScope(Dispatchers.IO).launch {

                val addToLibrary = inLibrary == null
                YouTube.toggleSongLibrary(id, addToLibrary)
            }
        }
    }

    fun toggleUploaded() = copy(
        isUploaded = !isUploaded
    )
}

/**
 * Concord: whether this song belongs to the library that matters.
 *
 * For an Apple row that is Apple's own library, which we know by the place Apple gave it in its own
 * order — not by the stamp written when we imported a row, because a song that arrived with a
 * playlist also got that stamp. Every caller used to test `inLibrary != null`, so a playlist-only
 * song read as "in the library" and could never be added to the real one.
 */
fun SongEntity.isInLibrary(): Boolean =
    // the import now sets this stamp only for songs in Apple's library, and the sync clears it for
    // songs Apple no longer lists, so the stamp is the one answer that also flips the moment a write
    // succeeds — Apple's order alone would lag until the next sync.
    inLibrary != null

/** Concord: the values [SongEntity.source] holds. */
object SongSource {
    const val Apple = "APPLE"
    const val YouTube = "YOUTUBE"
    const val Local = "LOCAL"
}
