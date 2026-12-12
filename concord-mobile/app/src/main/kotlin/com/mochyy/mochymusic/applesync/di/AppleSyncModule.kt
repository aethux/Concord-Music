// Concord: copied from Mocha applesync/di/AppleSyncModule.kt (apple-sync@c90b8251). Package renamed only.
package com.mochyy.mochymusic.applesync.di

import android.content.Context
import com.mochyy.mochymusic.applesync.ApplePageCache
import com.mochyy.mochymusic.applesync.ApplePlaybackPins
import com.mochyy.mochymusic.applesync.AppleRematchStore
import com.mochyy.mochymusic.applesync.AppleTokens
import com.mochyy.mochymusic.applesync.RoomApplePageStore
import com.mochyy.mochymusic.applesync.db.AppleRematchEntity
import com.mochyy.mochymusic.applesync.db.AppleSyncDao
import com.mochyy.mochymusic.applesync.db.AppleSyncDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * The sidecar's wiring. New code only: nothing here is an edit to an existing Hilt module, which is
 * why the first feature commit needs no seams.
 */
@Module
@InstallIn(SingletonComponent::class)
object AppleSyncModule {

    @Provides
    @Singleton
    fun provideAppleSyncDatabase(@ApplicationContext context: Context): AppleSyncDatabase =
        AppleSyncDatabase.newInstance(context)

    @Provides
    @Singleton
    fun provideAppleSyncDao(database: AppleSyncDatabase): AppleSyncDao = database.dao

    @Provides
    @Singleton
    fun provideAppleTokens(@ApplicationContext context: Context): AppleTokens = AppleTokens(context)

    /**
     * The page cache Cider keeps in IndexedDB, on this app's sidecar instead: one row per detail
     * page so a revisit paints from disk. See `ApplePageCache`.
     */
    @Provides
    @Singleton
    fun provideApplePageCache(dao: AppleSyncDao): ApplePageCache =
        ApplePageCache(RoomApplePageStore(dao))

    /**
     * The rematch table, narrowed to the five calls playback and the sheet make, so nothing on the
     * playback path holds the whole sidecar DAO.
     */
    @Provides
    @Singleton
    fun provideAppleRematchStore(dao: AppleSyncDao): AppleRematchStore =
        object : AppleRematchStore {
            override suspend fun rematches() = dao.rematches()
            override suspend fun rematch(songId: String) = dao.rematch(songId)
            override suspend fun rematchedSongIds(source: String) = dao.rematchedSongIds(source)
            override suspend fun saveRematch(row: AppleRematchEntity) = dao.saveRematch(row)
            override suspend fun clearRematch(songId: String) = dao.clearRematch(songId)
        }

    /**
     * Playback's narrow read of the sidecar: the pinned recording for a row, and the ids the repair
     * needs before asking Apple. Same reason as the store above — the player never holds the DAO.
     */
    @Provides
    @Singleton
    fun provideApplePlaybackPins(dao: AppleSyncDao): ApplePlaybackPins =
        object : ApplePlaybackPins {
            override suspend fun pin(songId: String) = dao.rematch(songId)
            override suspend fun savePin(row: AppleRematchEntity) = dao.saveRematch(row)
            override suspend fun known(songId: String) = ApplePlaybackPins.Known(
                isrc = dao.track(songId)?.isrc?.takeIf { it.isNotBlank() },
                youtubeId = dao.track(songId)?.youtubeId?.takeIf { it.isNotBlank() },
            )
        }
}
