// Concord: the one place that knows a playlist is shared and where its songs go instead.
package com.mochyy.mochymusic.ui.menu

import android.content.Context
import com.mochyy.mochymusic.R
import com.mochyy.mochymusic.applesync.ApplePlaylistWrites
import com.mochyy.mochymusic.applesync.CollabStaging
import com.mochyy.mochymusic.applesync.StagingPlaylist
import com.mochyy.mochymusic.applesync.di.ApplePlaylistEntryPoint
import com.mochyy.mochymusic.db.MusicDatabase
import com.mochyy.mochymusic.db.entities.Playlist
import com.mochyy.mochymusic.ui.component.TopToaster
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.flow.firstOrNull

object StagingAdds {

    /**
     * True for a collaborative Apple playlist. `isEditable` on the local row is the import's
     * answer; the sidecar's `collaborative` flag is the one that also survives an older import or
     * a row written before the flag was known.
     */
    suspend fun isShared(context: Context, playlist: Playlist): Boolean {
        if (!playlist.id.startsWith("AM_PL_")) return false
        if (!playlist.playlist.isEditable) return true
        return runCatching {
            EntryPointAccessors.fromApplication(
                context.applicationContext,
                ApplePlaylistEntryPoint::class.java,
            ).dao().playlistMeta(playlist.id)?.collaborative == true
        }.getOrDefault(false)
    }

    /**
     * Puts [ids] where a shared [target]'s songs can go: its existing staging playlist, or a new
     * one when [allowCreate]. Returns false when it is shared and nothing could be done.
     */
    suspend fun add(
        context: Context,
        database: MusicDatabase,
        target: Playlist,
        ids: List<String>,
        allowCreate: Boolean,
    ): Boolean {
        val staging = CollabStaging.forTarget(context, target.id)
        val row = staging?.let { database.playlist(it.stagingId).firstOrNull() }
        if (row != null) {
            addToPlaylistKeepingSync(context, database, row, ids, announce = false)
            TopToaster.show(
                text = context.getString(R.string.staging_added, row.playlist.name, target.playlist.name),
                iconRes = R.drawable.playlist_add,
            )
            return true
        }
        if (!allowCreate) return false
        val made = ApplePlaylistWrites.createPlaylist(context, "${target.playlist.name} · Concord staging")
            ?: return false
        CollabStaging.remember(
            context,
            StagingPlaylist(
                targetId = target.id,
                targetName = target.playlist.name,
                stagingId = made.localId,
                remoteId = made.remoteId,
            ),
        )
        val madeRow = database.playlist(made.localId).firstOrNull() ?: return false
        addToPlaylistKeepingSync(context, database, madeRow, ids, announce = false)
        TopToaster.show(
            text = context.getString(R.string.staging_created, madeRow.playlist.name, target.playlist.name),
            iconRes = R.drawable.playlist_add,
        )
        return true
    }
}
