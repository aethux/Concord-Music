// Concord: new — a short, sanitised tail of the app's own log for a report's context.
//
// Reading logcat needs a system permission the app does not have, so this keeps the last lines the
// app itself logged (what MusicService, AppleSync, widgets and covers said around the screenshot).
// Anything that could carry a secret is dropped; URLs lose their query strings (signatures live there).
package com.mochyy.mochymusic.reports

import android.util.Log
import timber.log.Timber

object ReportLogs {
    private const val MaxLines = 300

    private val lines = ArrayDeque<String>()

    @Synchronized
    fun clear() = lines.clear()

    @Synchronized
    fun add(priority: Int, tag: String?, message: String?) {
        val body = message?.trim().orEmpty()
        if (body.isEmpty()) return
        val cleaned = sanitize(body) ?: return
        val level = when (priority) {
            Log.ERROR, Log.ASSERT -> "E"
            Log.WARN -> "W"
            else -> "I"
        }
        lines.addLast("$level/${tag.orEmpty()}: ${cleaned.take(400)}")
        while (lines.size > MaxLines) lines.removeFirst()
    }

    @Synchronized
    fun dump(): String = lines.joinToString("\n")

    /** null when the line mentions anything private; URLs are cut before their query. */
    internal fun sanitize(line: String): String? {
        if (line.isBlank()) return null
        val lower = line.lowercase()
        if (listOf("cookie", "authorization", "bearer", "visitorData".lowercase(), "token", "password", "secret")
                .any { lower.contains(it) }
        ) {
            return "[redacted: private value]"
        }
        return Regex("""https?://\S+""").replace(line) { match -> match.value.substringBefore('?') }
    }
}

/** Planted beside the debug tree: keeps a bounded, sanitised tail in memory, never on disk by itself. */
class ReportLogTree : Timber.Tree() {
    override fun log(priority: Int, tag: String?, message: String, t: Throwable?) {
        if (priority < Log.INFO) return
        ReportLogs.add(priority, tag, message.ifBlank { t?.toString().orEmpty() })
    }
}
