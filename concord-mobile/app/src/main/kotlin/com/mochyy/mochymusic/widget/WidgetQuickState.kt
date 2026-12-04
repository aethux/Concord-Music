// Concord: new — the button's answer before the service is ready.
//
// A tap starts a foreground service and waits for it before anything on screen moves; on a cold
// start that is the "huge delay". This flips the button's own icon in place at once (and remembers
// the flip), and the service's next full drawing corrects it if the real state differs.
package com.mochyy.mochymusic.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.widget.RemoteViews
import com.mochyy.mochymusic.R

object WidgetQuickState {

    // while a tap's own answer is on screen, the player's older state must not draw over it
    @Volatile private var optimisticUntil = 0L
    @Volatile private var optimisticTitle: String? = null

    fun beginOptimistic(title: String? = null, holdMs: Long = 900L) {
        optimisticUntil = System.currentTimeMillis() + holdMs
        optimisticTitle = title
    }

    fun holding(): Boolean = System.currentTimeMillis() < optimisticUntil

    /** The song the tap is showing, when it named one; a draw of that song may still land. */
    fun pendingTitle(): String? = optimisticTitle.takeIf { holding() }

    private fun prefs(context: Context) =
        context.getSharedPreferences("widget_last_state", Context.MODE_PRIVATE)

    /** Called by a widget receiver before it hands an action to the service. */
    fun flip(context: Context, action: String?) {
        when (action) {
            MusicWidgetReceiver.ACTION_PLAY_PAUSE -> {
                // the player answers in a second or two; keep the service's older state off longer
                beginOptimistic(holdMs = 4_000L)
                val playing = !prefs(context).getBoolean("playing", false)
                prefs(context).edit().putBoolean("playing", playing).apply()
                updatePlay(context, playing)
            }
            MusicWidgetReceiver.ACTION_LIKE -> {
                // a rating goes to Apple and only then to the row: the old outline must not land in
                // between, so the heart is held until that round trip has had time to finish
                beginOptimistic(holdMs = 8_000L)
                val liked = !prefs(context).getBoolean("liked", false)
                prefs(context).edit().putBoolean("liked", liked).apply()
                updateLike(context, liked)
            }
            MusicWidgetReceiver.ACTION_REPEAT -> {
                beginOptimistic(holdMs = 2_000L)
                val next = (prefs(context).getInt("repeat", 0) + 1) % 3
                prefs(context).edit().putInt("repeat", next).apply()
                updateRepeat(context, next)
            }
        }
    }

    /** Shows or hides the little loading mark on the dashboard cards. */
    fun loading(context: Context, on: Boolean) {
        if (on) beginOptimistic(holdMs = 3_000L)
        val mgr = manager(context)
        ids(context, DashboardWidgetReceiver::class.java).forEach { id ->
            val form = DashboardWidgetLook.formOf(context, id)
            mgr.partiallyUpdateAppWidget(id, RemoteViews(context.packageName, form.layoutRes).apply {
                setViewVisibility(
                    R.id.widget_dashboard_loading,
                    if (on) android.view.View.VISIBLE else android.view.View.GONE,
                )
            })
        }
        ids(context, DashboardWideWidgetReceiver::class.java).forEach { id ->
            mgr.partiallyUpdateAppWidget(id, RemoteViews(context.packageName, R.layout.widget_dashboard_wide).apply {
                setViewVisibility(
                    R.id.widget_dashboard_loading,
                    if (on) android.view.View.VISIBLE else android.view.View.GONE,
                )
            })
        }
    }

    private fun manager(context: Context) = AppWidgetManager.getInstance(context)

    private fun ids(context: Context, cls: Class<*>) =
        manager(context).getAppWidgetIds(ComponentName(context, cls))

    private fun updatePlay(context: Context, playing: Boolean) {
        val mgr = manager(context)
        val icon = if (playing) R.drawable.ic_np_pause else R.drawable.ic_np_play
        ids(context, DashboardWidgetReceiver::class.java).forEach { id ->
            val form = DashboardWidgetLook.formOf(context, id)
            mgr.partiallyUpdateAppWidget(id, RemoteViews(context.packageName, form.layoutRes).apply {
                setImageViewResource(R.id.widget_dashboard_play, icon)
            })
        }
        ids(context, DashboardWideWidgetReceiver::class.java).forEach { id ->
            mgr.partiallyUpdateAppWidget(id, RemoteViews(context.packageName, R.layout.widget_dashboard_wide).apply {
                setImageViewResource(R.id.widget_dashboard_play, icon)
            })
        }
        ids(context, MusicWidgetReceiver::class.java).forEach { id ->
            mgr.partiallyUpdateAppWidget(id, RemoteViews(context.packageName, R.layout.widget_music_player).apply {
                setImageViewResource(R.id.widget_play_pause, icon)
            })
        }
    }

    private fun updateLike(context: Context, liked: Boolean) {
        val mgr = manager(context)
        // the dashboard's control is a heart; the star belongs to the now-playing widgets
        val icon = if (liked) R.drawable.ic_widget_heart_nav else R.drawable.ic_widget_heart_outline_nav
        ids(context, DashboardWidgetReceiver::class.java).forEach { id ->
            val form = DashboardWidgetLook.formOf(context, id)
            mgr.partiallyUpdateAppWidget(id, RemoteViews(context.packageName, form.layoutRes).apply {
                setImageViewResource(R.id.widget_dashboard_like, icon)
            })
        }
        ids(context, DashboardWideWidgetReceiver::class.java).forEach { id ->
            mgr.partiallyUpdateAppWidget(id, RemoteViews(context.packageName, R.layout.widget_dashboard_wide).apply {
                setImageViewResource(R.id.widget_dashboard_like, icon)
            })
        }
    }

    private fun updateRepeat(context: Context, mode: Int) {
        // the 4x1 is the one with a repeat button
        val icon = when (mode) {
            1 -> R.drawable.ic_np_repeat_on
            2 -> R.drawable.ic_np_repeat_one
            else -> R.drawable.ic_np_repeat
        }
        val mgr = manager(context)
        ids(context, NowPlaying4x1WidgetReceiver::class.java).forEach { id ->
            mgr.partiallyUpdateAppWidget(id, RemoteViews(context.packageName, R.layout.widget_np_4x1).apply {
                setImageViewResource(R.id.widget_np_repeat, icon)
            })
        }
    }
}
