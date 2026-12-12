// Concord: new — another catalogue entry for a recording Apple will actually stream.
//
// Apple's library can keep a song under a catalogue id whose audio it refuses ("This song is
// currently unavailable"), while a second catalogue entry for the same single streams fine: two
// rows, same title, album and length. The library entry is not stale — re-reading it answers the
// same dead id — so the only way through is to find the other entry.
//
// ISRC names a recording rather than a release, so it is tried first when a row carries one. Most
// Apple rows do not (the library pull leaves it empty), which is why the fallback is the matcher's
// own rule: same title, overlapping artists, length within a few seconds.
package com.mochyy.mochymusic.applesync

import kotlin.math.abs

object AppleRecordingRepair {

    /**
     * The best other catalogue entry for the same recording, or null when Apple offers none.
     *
     * [excludeId] is the id that just failed, so a "repair" can never return the dead one. A result
     * is only accepted when [AppleSameRecording] says it is the same recording, so a cover or a
     * live version is never swapped in.
     */
    suspend fun findPlayableCopy(
        client: AppleClient,
        title: String,
        artists: List<String>,
        durationSec: Int,
        isrc: String?,
        excludeId: String,
    ): CatalogSong? {
        if (title.isBlank()) return null

        // 1. the recording's own name: exactly one song, whatever release Apple has it on now
        runCatching { client.songByIsrc(isrc) }.getOrNull()
            ?.takeIf { it.id != excludeId }
            ?.let { return it }

        // 2. title and artist, kept only when it is the same recording
        val term = (listOf(title) + artists.firstOrNull().orEmpty())
            .filter { it.isNotBlank() }
            .joinToString(" ")
        val results = runCatching { client.searchCatalog(term, limit = 15) }.getOrDefault(emptyList())
        if (results.isEmpty()) return null
        val wanted = artists.map { it.trim() }.filter { it.isNotBlank() }.toSet()
        return results
            .asSequence()
            .filter { it.id != excludeId }
            .filter { candidate ->
                val theirs = candidate.artist
                    .split(',', '&')
                    .map { it.trim() }
                    .filter { it.isNotBlank() }
                    .toSet()
                AppleSameRecording.sameRecording(
                    titleA = title,
                    artistsA = wanted,
                    durationA = durationSec,
                    titleB = candidate.title,
                    artistsB = theirs,
                    durationB = ((candidate.durationMs ?: 0L) / 1000L).toInt(),
                )
            }
            // the closest length wins when Apple has more than one release of it
            .minByOrNull { abs(((it.durationMs ?: 0L) / 1000L) - durationSec) }
    }
}