// Concord: new — one scoring rule for "which YouTube video is this song's video".
//
// Both the automatic pick and the "find video" list used to take whichever result YouTube answered
// first: no artist check, no length check, and nothing to tell an official video from a live take or
// a lyric upload. YouTube's own order is noisy for a song query, so the pick looked random and often
// landed on the wrong video.
//
// Everything here is pure, so the sheet and the player can share it and a test can hold it.
package com.mochyy.mochymusic.ui.player

import com.music.innertube.models.SongItem
import com.music.innertube.models.WatchEndpoint.WatchEndpointMusicSupportedConfigs.WatchEndpointMusicConfig.Companion.MUSIC_VIDEO_TYPE_OMV
import kotlin.math.abs

object VideoMatch {

    /**
     * Words that mark a different take of the song. They are penalised rather than filtered, so a
     * song that only exists as a live recording can still be found — it just never wins over a
     * studio video when both are there.
     */
    private val OtherTakes = listOf(
        "live", "cover", "remix", "sped up", "speed up", "slowed", "nightcore", "8d",
        "lyric", "audio", "instrumental", "karaoke", "reaction", "mashup", "acoustic",
    )

    /**
     * How well [candidate] answers "the video of [title] by [artist]". Higher is better; the numbers
     * only matter relative to each other.
     */
    fun score(candidate: SongItem, title: String, artist: String, durationSec: Int): Int {
        val wantTitle = normalizeCanvasSongTitle(title)
        val wantArtist = normalizeCanvasArtistName(artist)
        val hasTitle = normalizeCanvasSongTitle(candidate.title)
        val hasArtist = normalizeCanvasArtistName(candidate.artists.joinToString(" ") { it.name })
        var score = 0

        // the title is the one thing that has to agree
        score += when {
            hasTitle == wantTitle -> 40
            hasTitle.startsWith(wantTitle) || wantTitle.startsWith(hasTitle) -> 30
            hasTitle.contains(wantTitle) || wantTitle.contains(hasTitle) -> 18
            else -> -30
        }
        // an exact artist beats "a channel that mentions it"
        if (wantArtist.isNotBlank() && hasArtist.isNotBlank()) {
            score += when {
                hasArtist == wantArtist -> 30
                hasArtist.contains(wantArtist) || wantArtist.contains(hasArtist) -> 16
                else -> -12
            }
        }
        // Apple's own music-video marker
        if (candidate.musicVideoType == MUSIC_VIDEO_TYPE_OMV) score += 25
        // a live take, a cover, a lyric upload: findable, never preferred
        if (OtherTakes.any { candidate.title.lowercase().contains(it) }) score -= 40
        // the same recording is the same length
        val length = candidate.duration
        if (length != null && durationSec > 0) {
            score += when (val delta = abs(length - durationSec)) {
                in 0..3 -> 20
                in 4..10 -> 10
                in 11..45 -> 0
                else -> -15
            }
        }
        return score
    }

    /** The list the sheet shows: the best answer first, and the same order every time. */
    fun rank(results: List<SongItem>, title: String, artist: String, durationSec: Int): List<SongItem> =
        results.sortedByDescending { score(it, title, artist, durationSec) }

    /**
     * The automatic pick, or null when nothing is close enough to be the song's video.
     *
     * [MinimumScore] is what keeps a search for a song Apple has no video for from attaching the
     * first unrelated result: no title agreement is already -30, so it cannot climb back over the
     * line on an official marker alone.
     */
    fun best(results: List<SongItem>, title: String, artist: String, durationSec: Int): SongItem? =
        results.maxByOrNull { score(it, title, artist, durationSec) }
            ?.takeIf { score(it, title, artist, durationSec) >= MinimumScore }

    private const val MinimumScore = 30
}