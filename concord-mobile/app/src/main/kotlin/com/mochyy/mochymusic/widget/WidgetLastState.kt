// Concord: new — the widget's memory of the last song, used when no player is running.
package com.mochyy.mochymusic.widget

import android.content.Context
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.runBlocking

@EntryPoint
@InstallIn(SingletonComponent::class)
interface WidgetEntryPoint {
    fun widgetManager(): MochyWidgetManager
}

/** True when a last song was drawn; the receiver then skips its idle card. */
object WidgetLastState {
    fun draw(context: Context): Boolean = runCatching {
        val entry = EntryPointAccessors.fromApplication(
            context.applicationContext,
            WidgetEntryPoint::class.java,
        )
        runBlocking { entry.widgetManager().drawLastState() }
    }.getOrDefault(false)
}
