// Concord: new — after an update or a reboot the launcher draws widgets from their initial layout,
// which is the bare card. This redraws them from the last song that was saved, so a widget never
// falls back to "nothing playing" until the app happens to run again.
package com.mochyy.mochymusic.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class WidgetRefreshReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED ->
                WidgetLastState.draw(context)
        }
    }
}
