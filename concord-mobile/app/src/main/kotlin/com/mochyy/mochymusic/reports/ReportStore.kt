// Concord: new — in-app bug reports and feature requests, kept on the phone.
//
// One folder per app version: a report written in 1.0.0 belongs to 1.0.0 even when it is exported
// later. JSON beside the screenshot, no database (these are written, listed and zipped, never queried)
// and no network: nothing leaves the phone unless the person exports the zip themselves.
package com.mochyy.mochymusic.reports

import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import com.mochyy.mochymusic.BuildConfig
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class StoredReport(
    val version: String,
    val kind: String,
    val time: Long,
    val description: String,
    val json: File,
    val screenshot: File?,
    val context: File? = null,
)

object ReportStore {

    // bumped whenever the folders change, so a settings screen showing counts redraws at once
    private val _changes = kotlinx.coroutines.flow.MutableStateFlow(0)
    val changes: kotlinx.coroutines.flow.StateFlow<Int> = _changes

    private fun root(context: Context) = File(context.filesDir, "reports")

    fun save(
        context: Context,
        kind: String,
        description: String,
        route: String? = null,
        contextText: String? = null,
    ): StoredReport? {
        if (description.isBlank()) return null
        val version = BuildConfig.VERSION_NAME
        return runCatching {
            val dir = File(root(context), version).apply { mkdirs() }
            val stamp = System.currentTimeMillis()
            val base = "$stamp-$kind"
            val json = File(dir, "$base.json")
            val contextFile = File(dir, "$base-context.txt")
            if (!contextText.isNullOrBlank()) contextFile.writeText(contextText)
            val jsonBody = JSONObject()
                .put("type", kind)
                .put("description", description)
                .put("timestamp", stamp)
                .put("appVersion", version)
                .put("appVersionCode", BuildConfig.VERSION_CODE)
                .put("android", Build.VERSION.RELEASE)
                .put("device", "${Build.MANUFACTURER} ${Build.MODEL}")
                .put("screen", route.orEmpty())
                .put("screenshot", "$base.png")
                .put("context", "$base-context.txt")
            json.writeText(jsonBody.toString(2))
            _changes.value++
            StoredReport(version, kind, stamp, description, json, null, contextFile.takeIf { it.exists() })
        }.getOrNull()
    }

    /** Publishes the screenshot beside the report once the JSON exists. */
    fun attachScreenshot(report: StoredReport, bitmap: Bitmap?): StoredReport {
        if (bitmap == null) return report
        return runCatching {
            val png = File(report.json.parentFile, report.json.name.removeSuffix(".json") + ".png")
            png.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            report.copy(screenshot = png)
        }.getOrDefault(report)
    }

    /** Every report, newest first. */
    fun all(context: Context): List<StoredReport> {
        val root = root(context) ?: return emptyList()
        if (!root.exists()) return emptyList()
        return root.listFiles().orEmpty()
            .filter { it.isDirectory }
            .flatMap { versionDir ->
                versionDir.listFiles { file -> file.name.endsWith(".json") }.orEmpty().mapNotNull { file ->
                    runCatching {
                        val body = JSONObject(file.readText())
                        val base = file.name.removeSuffix(".json")
                        StoredReport(
                            version = body.optString("appVersion", versionDir.name),
                            kind = body.optString("type", "bug"),
                            time = body.optLong("timestamp", file.name.substringBefore('-').toLongOrNull() ?: 0L),
                            description = body.optString("description", ""),
                            json = file,
                            screenshot = File(versionDir, "$base.png").takeIf { it.exists() },
                            context = File(versionDir, "$base-context.txt").takeIf { it.exists() },
                        )
                    }.getOrNull()
                }
            }
            .sortedByDescending { it.time }
    }

    fun counts(context: Context): Map<String, Int> =
        all(context).groupingBy { it.version }.eachCount().toSortedMap()

    fun summary(context: Context): String? {
        val counts = counts(context)
        if (counts.isEmpty()) return null
        val format = SimpleDateFormat("d MMM", Locale.getDefault())
        return counts.entries.joinToString(" · ") { (version, count) -> "$version: $count" }
    }

    /** Deletes every report, or only one app version's folder. */
    fun clear(context: Context, version: String? = null): Boolean = runCatching {
        if (version == null) {
            root(context).deleteRecursively()
        } else {
            File(root(context), version).deleteRecursively()
        }
        _changes.value++
        true
    }.getOrDefault(false)

    /** One zip, folders by version, screenshots beside their JSON. */
    fun exportZip(context: Context): File? = runCatching {
        val reports = all(context)
        if (reports.isEmpty()) return null
        val dir = File(context.cacheDir, "report-export").apply { mkdirs() }
        val file = File(dir, "concord-reports-${System.currentTimeMillis()}.zip")
        ZipOutputStream(file.outputStream().buffered()).use { zip ->
            reports.forEach { report ->
                val folder = "reports/${report.version}"
                zip.putNextEntry(ZipEntry("$folder/${report.json.name}"))
                report.json.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
                report.screenshot?.let { png ->
                    zip.putNextEntry(ZipEntry("$folder/${png.name}"))
                    png.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
                report.context?.let { text ->
                    zip.putNextEntry(ZipEntry("$folder/${text.name}"))
                    text.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
            // Concord: the shipped build's own log, so an exported report carries what led up to it
            ReleaseLog.flush()
            ReleaseLog.file()?.let { log ->
                zip.putNextEntry(ZipEntry("logs/${log.name}"))
                log.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
        file
    }.getOrNull()
}
