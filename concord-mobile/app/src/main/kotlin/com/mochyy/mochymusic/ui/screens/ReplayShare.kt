// Concord: new — Apple's own Replay share card, downloaded for an in-app preview before sharing.
//
// The Replay page asks Apple for `share-asset` (`action=generate-url`), which answers a 1080×1920 PNG
// template. That image is the same card Apple's web player saves, so this file does not draw a second
// one: it downloads Apple's, the page shows it, and Save/Share hand that exact file to Android.
package com.mochyy.mochymusic.ui.screens

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import coil3.compose.AsyncImage
import com.mochyy.mochymusic.R
import com.mochyy.mochymusic.ui.component.LocalBottomSheetPageState
import com.mochyy.mochymusic.ui.component.PopupSheetHandle
import com.mochyy.mochymusic.ui.component.SheetLabel
import com.mochyy.mochymusic.ui.component.SheetPillButton
import com.mochyy.mochymusic.ui.component.TopToaster
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URL

/** Download [template] as Apple's 1080×1920 PNG into the cache, ready for the preview. */
internal suspend fun downloadReplayPreview(
    context: Context,
    template: String,
    displayName: String,
): File? = withContext(Dispatchers.IO) {
    val url = template
        .replace("{w}", "1080")
        .replace("{h}", "1920")
        .replace("{f}", "png")
    val bytes = runCatching {
        URL(url).openStream().use { it.readBytes() }
    }.getOrNull() ?: return@withContext null

    val folder = File(context.cacheDir, "replay").apply { mkdirs() }
    val safeName = displayName
        .replace(Regex("[^A-Za-z0-9._ -]"), "_")
        .trim()
        .ifBlank { "Apple Music Replay" }
    File(folder, "$safeName.png").also { file ->
        runCatching { file.writeBytes(bytes) }.getOrNull() ?: return@withContext null
    }
}

/** Keep the preview in Pictures/Concord where the platform allows it. */
internal suspend fun saveReplayPreview(context: Context, file: File): Boolean =
    withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return@withContext false
        runCatching {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
                put(MediaStore.MediaColumns.MIME_TYPE, "image/png")
                put(
                    MediaStore.MediaColumns.RELATIVE_PATH,
                    Environment.DIRECTORY_PICTURES + "/Concord",
                )
            }
            val uri = context.contentResolver.insert(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                values,
            ) ?: return@runCatching false
            context.contentResolver.openOutputStream(uri)?.use { output ->
                file.inputStream().use { it.copyTo(output) }
            } != null
        }.getOrDefault(false)
    }

/** Hand the exact preview to Android's share sheet. */
internal fun shareReplayPreview(context: Context, file: File) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.FileProvider", file)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(
        Intent.createChooser(send, context.getString(R.string.apple_replay_share))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )
}

/**
 * The share flow every Replay page uses: the button downloads Apple's own card for the summary on
 * screen, and the preview is a Mochy bottom sheet, not a dialog, like the rest of the app.
 */
@Stable
internal class ReplayShareState(
    private val context: Context,
    private val scope: CoroutineScope,
) {
    var sharing by mutableStateOf(false)
        private set

    private var preview by mutableStateOf<File?>(null)
    private var previewName by mutableStateOf("")

    /** downloads [url] (Apple's share-asset template) and opens the preview sheet */
    fun share(name: String, url: suspend () -> String?) {
        if (sharing) return
        sharing = true
        scope.launch {
            val template = runCatching { url() }.getOrNull()
            val file = template?.let { downloadReplayPreview(context, it, name) }
            if (file != null) {
                previewName = name
                preview = file
            } else {
                TopToaster.error(context.getString(R.string.apple_replay_share_failed))
            }
            sharing = false
        }
    }

    internal fun takePreview(): Pair<File, String>? = preview?.let { it to previewName }

    internal fun clearPreview() {
        preview = null
    }

    internal fun save(file: File) {
        scope.launch {
            val saved = saveReplayPreview(context, file)
            TopToaster.show(
                context.getString(
                    if (saved) R.string.apple_replay_share_saved else R.string.apple_replay_share_ready,
                ),
            )
            clearPreview()
        }
    }

    internal fun send(file: File) {
        shareReplayPreview(context, file)
        clearPreview()
    }
}

@Composable
internal fun rememberReplayShareState(): ReplayShareState {
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    return remember(context, scope) { ReplayShareState(context, scope) }
}

/** Shows the preview sheet whenever [state] has a downloaded card. */
@Composable
internal fun ReplayShareSheetHost(state: ReplayShareState) {
    val sheets = LocalBottomSheetPageState.current
    val preview = state.takePreview() ?: return
    val (file, name) = preview
    var handle: PopupSheetHandle? = null
    LaunchedEffect(file, name) {
        handle = sheets.showWithHandle(
            onClosed = { state.clearPreview() },
            buttonBar = {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    SheetPillButton(
                        text = stringResource(R.string.apple_replay_share_save),
                        onClick = {
                            handle?.dismiss()
                            state.save(file)
                        },
                        modifier = Modifier.weight(1f),
                    )
                    SheetPillButton(
                        text = stringResource(R.string.apple_replay_share),
                        onClick = {
                            handle?.dismiss()
                            state.send(file)
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            },
        ) {
            // the card is as wide as the sheet allows; on a screen too short for a 9:16 at that
            // width it narrows just enough that the whole card, corners included, stays on screen
            val config = LocalConfiguration.current
            val maxWidth = config.screenWidthDp.dp - 40.dp
            val maxHeight = config.screenHeightDp.dp * 0.86f - 210.dp
            val cardWidth = minOf(maxWidth, maxHeight * 9f / 16f)
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth(),
            ) {
                SheetLabel(stringResource(R.string.apple_replay_share_preview, name))
                AsyncImage(
                    model = file,
                    contentDescription = stringResource(R.string.apple_replay_share_preview, name),
                    contentScale = ContentScale.FillWidth,
                    alignment = Alignment.TopCenter,
                    modifier = Modifier
                        .padding(top = 14.dp, bottom = 10.dp)
                        .width(cardWidth)
                        .aspectRatio(1080f / 1920f)
                        .clip(RoundedCornerShape(16.dp)),
                )
            }
        }
    }
}
