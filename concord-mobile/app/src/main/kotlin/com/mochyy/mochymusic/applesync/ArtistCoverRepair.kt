// Concord: new — clears artist photos that are really one of the artist's song covers.
//
// The old sync filled an artist's picture from the first of their songs, so an album cover appeared
// in the artist slot. The fill is gone; this finds what it left behind so each card can resolve the
// artist's own photo again, or fall back to initials instead of the wrong picture.
package com.mochyy.mochymusic.applesync

import com.mochyy.mochymusic.db.MusicDatabase

object ArtistCoverRepair {

    suspend fun run(database: MusicDatabase) {
        val pairs = runCatching { database.artistCoverPairs() }.getOrNull().orEmpty()
        if (pairs.isEmpty()) return
        val wrong = pairs
            .filter { pair -> base(pair.artistUrl) == base(pair.songUrl) }
            .map { it.artistId }
            .distinct()
        if (wrong.isEmpty()) return
        runCatching { database.clearArtistCovers(wrong) }
    }

    /**
     * The image below Apple's size segment: `…/abc.jpg/600x600bb.jpg` and `…/abc.jpg/300x300bb.jpg`
     * are the same picture, so the size must not stop the match.
     */
    private fun base(url: String): String {
        val path = url.substringBefore('?')
        val last = path.substringAfterLast('/')
        return if (SIZE.matches(last)) path.substringBeforeLast('/') else path
    }

    private val SIZE = Regex("""\d+x\d+.*""")
}
