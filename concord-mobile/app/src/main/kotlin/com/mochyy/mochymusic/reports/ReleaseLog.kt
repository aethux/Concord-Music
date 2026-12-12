// Concord: new — the shipped build's log.
//
// Release builds only planted ReportLogTree, which keeps its tail in memory, so a crash on the
// phone left nothing behind: the 0.2.0 reports could only say what happened in the seconds before
// the sheet opened, and the 5 Dec staging crash was gone by the time anyone looked. This tree sends
// the same lines to logcat and to a small rolling file that an exported report carries.
//
// Everything passes through ReportLogs.sanitize first, the way the report tail already does: URLs
// lose their query strings (signatures live there) and a line mentioning a cookie, token, password
// or secret becomes [redacted: private value]. Nothing here is a new kind of data leaving the app —
// it never leaves the phone unless a report is exported by hand.
package com.mochyy.mochymusic.reports

import android.content.Context
import android.util.Log
import timber.log.Timber
import java.io.File
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

object ReleaseLog {

    /** Lines kept on disk before the file rolls to `previous.log`. */
    private const val MaxBytes = 256 * 1024

    /**
     * Waiting lines. A log line must never block the player, so a full queue drops the newest
     * lines instead — losing a log line is better than losing a frame.
     */
    private const val QueueSize = 512

    private const val FileName = "last.log"

    private val queue = LinkedBlockingQueue<String>(QueueSize)
    private val writing = Any()

    @Volatile
    private var logFile: File? = null

    @Volatile
    private var started = false

    /** Installs the tree and prepares the file. Safe to call twice. */
    fun install(context: Context) {
        val dir = File(context.filesDir, "logs").apply { mkdirs() }
        val current = File(dir, FileName)
        // keep the run before this one, so a crash during start-up is not overwritten by the restart
        if (current.exists()) {
            runCatching {
                val previous = File(dir, "previous.log")
                previous.delete()
                current.renameTo(previous)
            }
        }
        logFile = current
        if (!started) {
            started = true
            Thread(::drain, "concord-log").apply {
                isDaemon = true
                priority = Thread.MIN_PRIORITY
            }.start()
        }
        Timber.plant(Tree())
    }

    /** The file an exported report carries, when there is one. */
    fun file(): File? = logFile?.takeIf { it.exists() && it.length() > 0 }

    /** Writes what is still queued, for a report export that wants the file complete. */
    fun flush() {
        val file = logFile ?: return
        while (true) {
            val line = queue.poll() ?: break
            append(file, line)
        }
    }

    class Tree : Timber.Tree() {
        override fun log(priority: Int, tag: String?, message: String, t: Throwable?) {
            if (priority < Log.INFO) return
            val body = message.ifBlank { t?.toString().orEmpty() }
            // the same filter the report tail uses: a secret is redacted, not shortened
            val cleaned = ReportLogs.sanitize(body) ?: return
            val name = tag.orEmpty().take(40).ifBlank { "Concord" }
            // logcat is what adb reads; it stays even when the file queue is full
            Log.println(priority, name, cleaned)
            queue.offer("${timestamp()} ${levelOf(priority)}/$name: $cleaned")
        }
    }

    private fun levelOf(priority: Int) = when (priority) {
        Log.ERROR, Log.ASSERT -> "E"
        Log.WARN -> "W"
        else -> "I"
    }

    private fun timestamp(): String = java.text.SimpleDateFormat("MM-dd HH:mm:ss.SSS", java.util.Locale.US)
        .format(java.util.Date())

    private fun drain() {
        val batch = StringBuilder()
        while (true) {
            val first = try {
                queue.take()
            } catch (e: InterruptedException) {
                continue
            }
            batch.setLength(0)
            batch.append(first)
            // gather what else arrived while the thread was asleep, so one write covers a burst
            var next = queue.poll(250, TimeUnit.MILLISECONDS)
            while (next != null) {
                batch.append('\n').append(next)
                if (batch.length > 64 * 1024) break
                next = queue.poll()
            }
            val file = logFile ?: continue
            try {
                append(file, batch.toString())
            } catch (e: Throwable) {
                // a logger that crashes the app is worse than a missing line
            }
        }
    }

    private fun append(file: File, text: String) = synchronized(writing) {
        if (file.length() > MaxBytes) {
            val previous = File(file.parentFile, "previous.log")
            previous.delete()
            file.renameTo(previous)
            file.createNewFile()
        }
        file.appendText(text + "\n")
    }
}