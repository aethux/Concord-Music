// Concord: new — staging playlists for shared (collaborative) playlists.
//
// Apple refuses every write into a collaborative playlist, but a normal playlist takes tracks. When
// someone adds to a shared playlist, Concord can put the songs in "<name> · Concord staging"
// instead: it exists in Apple Music too, so the person can select them there, add them to the real
// shared playlist and delete the staging one. One staging playlist per shared target, remembered
// across restarts in the sidecar, never a second one for the same target.
package com.mochyy.mochymusic.applesync

import android.content.Context
import com.mochyy.mochymusic.applesync.db.AppleStateEntity
import com.mochyy.mochymusic.applesync.di.ApplePlaylistEntryPoint
import dagger.hilt.android.EntryPointAccessors
import org.json.JSONObject

data class StagingPlaylist(
    val targetId: String,
    val targetName: String,
    val stagingId: String,
    val remoteId: String,
)

object CollabStaging {

    private const val KEY = "collab_staging"

    private suspend fun dao(context: Context) = runCatching {
        EntryPointAccessors.fromApplication(
            context.applicationContext,
            ApplePlaylistEntryPoint::class.java,
        ).dao()
    }.getOrNull()

    suspend fun all(context: Context): Map<String, StagingPlaylist> {
        val raw = dao(context)?.state(KEY) ?: return emptyMap()
        if (raw.isBlank()) return emptyMap()
        return runCatching {
            val root = JSONObject(raw)
            buildMap {
                root.keys().forEach { targetId ->
                    val entry = root.optJSONObject(targetId) ?: return@forEach
                    put(
                        targetId,
                        StagingPlaylist(
                            targetId = targetId,
                            targetName = entry.optString("targetName"),
                            stagingId = entry.optString("stagingId"),
                            remoteId = entry.optString("remoteId"),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyMap())
    }

    suspend fun forTarget(context: Context, targetId: String): StagingPlaylist? =
        all(context)[targetId]

    suspend fun forStaging(context: Context, stagingId: String): StagingPlaylist? =
        all(context).values.firstOrNull { it.stagingId == stagingId }

    suspend fun remember(context: Context, staging: StagingPlaylist) {
        val current = all(context).toMutableMap()
        current[staging.targetId] = staging
        save(context, current)
    }

    suspend fun forget(context: Context, stagingId: String) {
        val current = all(context).toMutableMap()
        current.entries.removeAll { it.value.stagingId == stagingId }
        save(context, current)
    }

    private suspend fun save(context: Context, entries: Map<String, StagingPlaylist>) {
        val root = JSONObject()
        entries.forEach { (targetId, staging) ->
            root.put(
                targetId,
                JSONObject()
                    .put("targetName", staging.targetName)
                    .put("stagingId", staging.stagingId)
                    .put("remoteId", staging.remoteId),
            )
        }
        dao(context)?.saveState(AppleStateEntity(KEY, root.toString()))
    }
}
