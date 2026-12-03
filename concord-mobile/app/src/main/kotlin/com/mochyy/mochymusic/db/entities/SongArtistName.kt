// Concord: new — one row of a song's artist links with the artist's name, for the split repair.
package com.mochyy.mochymusic.db.entities

data class SongArtistName(
    val songId: String,
    val artistId: String,
    val name: String,
    val position: Int,
)
