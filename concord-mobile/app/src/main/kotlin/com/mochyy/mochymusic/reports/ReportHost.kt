// Concord: new — the report sheet, opened by a shake or the settings row.
package com.mochyy.mochymusic.reports

import android.app.Activity
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mochyy.mochymusic.i18n.activityOrNull
import com.mochyy.mochymusic.ui.component.LocalMenuState
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/** Mounted once: watches the shake/settings request, captures the screen, then opens the sheet. */
@Composable
fun ReportHost(route: () -> String?) {
    val context = LocalContext.current
    val menuState = LocalMenuState.current
    val playerConnection = com.mochyy.mochymusic.LocalPlayerConnection.current
    val requests by ReportRequest.requests.collectAsState()
    var handled by remember { mutableLongStateOf(0L) }
    LaunchedEffect(requests) {
        if (requests <= handled) return@LaunchedEffect
        handled = requests
        val activity = context.activityOrNull() ?: return@LaunchedEffect
        // before the sheet is composed: the screenshot is of the screen the report is about
        val shot = captureWindow(activity)
        val details = rememberReportContext(route(), playerConnection?.player)
        menuState.show {
            ReportSheet(screenshot = shot, route = route(), contextText = details)
        }
    }
}

@Composable
private fun ReportSheet(
    screenshot: Bitmap?,
    route: String?,
    contextText: String?,
) {
    val context = LocalContext.current
    val menuState = LocalMenuState.current
    val close = { menuState.dismiss() }
    var kind by remember { mutableStateOf("bug") }
    var description by remember { mutableStateOf("") }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 8.dp),
    ) {
        Text("Report a problem", fontSize = 20.sp)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = kind == "bug",
                onClick = { kind = "bug" },
                label = { Text("Bug") },
            )
            FilterChip(
                selected = kind == "feature",
                onClick = { kind = "feature" },
                label = { Text("Feature request") },
            )
        }
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = description,
            onValueChange = { description = it },
            minLines = 4,
            placeholder = { Text("What happened, or what would you like?") },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 120.dp),
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = if (screenshot != null) {
                "A screenshot of this screen is saved with the report."
            } else {
                "No screenshot could be taken; the report is saved without one."
            },
            fontSize = 12.sp,
            color = androidx.compose.material3.MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
        )
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
        ) {
            TextButton(onClick = { close() }) { Text("Cancel") }
            Spacer(Modifier.width(8.dp))
            Button(
                enabled = description.isNotBlank(),
                onClick = {
                    val saved = ReportStore.save(context, kind, description.trim(), route, contextText)
                    if (saved != null) {
                        ReportStore.attachScreenshot(saved, screenshot)
                        Toast.makeText(context, "Report saved", Toast.LENGTH_SHORT).show()
                    }
                    close()
                },
            ) { Text("Save") }
        }
    }
}

/** The screenshot's moment in words: the screen, the player, and the log tail up to that instant. */
private fun rememberReportContext(
    route: String?,
    player: androidx.media3.exoplayer.ExoPlayer?,
): String = buildString {
    appendLine("time=${java.time.LocalDateTime.now()}")
    appendLine("screen=${route.orEmpty()}")
    if (player != null) {
        appendLine("playing=${player.isPlaying} state=${player.playbackState}")
        appendLine("position=${player.currentPosition} duration=${player.duration}")
        appendLine("mediaId=${player.currentMediaItem?.mediaId.orEmpty()}")
    }
    appendLine("--- app log ---")
    appendLine(ReportLogs.dump())
}

private suspend fun captureWindow(activity: Activity): Bitmap? = suspendCancellableCoroutine { continuation ->
    val view = activity.window.decorView
    val width = view.width
    val height = view.height
    if (width <= 0 || height <= 0) {
        continuation.resume(null)
        return@suspendCancellableCoroutine
    }
    val bitmap = runCatching { Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888) }.getOrNull()
    if (bitmap == null) {
        continuation.resume(null)
        return@suspendCancellableCoroutine
    }
    runCatching {
        PixelCopy.request(
            activity.window,
            bitmap,
            { result ->
                continuation.resume(if (result == PixelCopy.SUCCESS) bitmap else null)
            },
            Handler(Looper.getMainLooper()),
        )
    }.onFailure { continuation.resume(null) }
}
