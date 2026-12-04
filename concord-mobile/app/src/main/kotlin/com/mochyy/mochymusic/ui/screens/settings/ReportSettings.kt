// Concord: the Reports rows, shown on the main settings screen.
package com.mochyy.mochymusic.ui.screens.settings

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Button
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import com.mochyy.mochymusic.R
import com.mochyy.mochymusic.reports.ReportRequest
import com.mochyy.mochymusic.reports.ReportStore
import com.mochyy.mochymusic.ui.component.LocalMenuState
import com.mochyy.mochymusic.ui.component.SettingsItem
import com.mochyy.mochymusic.utils.rememberPreference
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

@Composable
internal fun reportSettingsItems(): List<SettingsItem> {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val (shake, setShake) = rememberPreference(
        com.mochyy.mochymusic.constants.ShakeToReportKey,
        defaultValue = false,
    )
    // a report saved from anywhere or a delete bumps this, so counts and buttons never go stale
    val changes by ReportStore.changes.collectAsState()
    val reports = remember(changes) { ReportStore.all(context) }
    val counts = remember(reports) {
        reports.groupingBy { it.version }.eachCount().toSortedMap()
    }
    val summary = remember(counts) {
        counts.entries.joinToString(" · ") { (version, count) -> "$version: $count" }
    }
    val menuState = LocalMenuState.current
    var pendingZip by remember { mutableStateOf<File?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val zip = pendingZip
        pendingZip = null
        if (uri != null && zip != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    zip.inputStream().use { input -> input.copyTo(out) }
                }
            }.onSuccess {
                Toast.makeText(context, "Reports exported", Toast.LENGTH_SHORT).show()
            }.onFailure {
                Toast.makeText(context, "Could not export the reports", Toast.LENGTH_SHORT).show()
            }
        }
    }

    return listOf(
        switchItem(
            key = "Shake to report",
            title = "Shake to report",
            description = "Shake the phone to write a bug report or a feature request, screenshot included.",
            icon = painterResource(R.drawable.info),
            checked = shake,
            onCheckedChange = setShake,
        ),
        SettingsItem(
            icon = painterResource(R.drawable.info),
            title = { Text("Report a problem") },
            descriptionText = "Write a bug or a feature request without leaving the app.",
            iconShape = CircleShape,
            highlightKey = "report a problem",
            searchText = "report a problem bug feature request",
            onClick = { ReportRequest.request() },
        ),
        SettingsItem(
            icon = painterResource(R.drawable.info),
            title = { Text("Export reports") },
            descriptionText = if (counts.isEmpty()) {
                "Nothing saved yet."
            } else {
                "Everything so far, grouped by version — $summary"
            },
            detail = summary.takeIf { it.isNotBlank() },
            iconShape = CircleShape,
            enabled = reports.isNotEmpty(),
            highlightKey = "export reports",
            searchText = "export reports bug feature request zip",
            onClick = {
                scope.launch {
                    val zip = withContext(Dispatchers.IO) { ReportStore.exportZip(context) }
                    pendingZip = zip
                    if (zip != null) {
                        val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmm"))
                        picker.launch("concord-reports-$stamp.zip")
                    } else {
                        Toast.makeText(context, "Nothing saved yet.", Toast.LENGTH_SHORT).show()
                    }
                }
            },
        ),
        SettingsItem(
            icon = painterResource(R.drawable.delete),
            title = { Text("Clear reports") },
            descriptionText = "Delete saved reports, one app version at a time or all of them.",
            iconShape = CircleShape,
            enabled = reports.isNotEmpty(),
            highlightKey = "clear reports",
            searchText = "clear delete reports bug feature request screenshot",
            onClick = {
                menuState.show {
                    ClearReportsSheet(
                        counts = counts,
                        onDeleteVersion = { version ->
                            ReportStore.clear(context, version)
                            menuState.dismiss()
                        },
                        onDeleteAll = {
                            ReportStore.clear(context)
                            menuState.dismiss()
                        },
                        onCancel = { menuState.dismiss() },
                    )
                }
            },
        ),
    )
}


/** The clear step as the app's own bottom sheet, not a system dialog. */
@Composable
private fun ClearReportsSheet(
    counts: Map<String, Int>,
    onDeleteVersion: (String) -> Unit,
    onDeleteAll: () -> Unit,
    onCancel: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 8.dp),
    ) {
        Text("Clear reports", fontSize = 20.sp)
        Spacer(Modifier.height(8.dp))
        Text(
            "Reports are grouped by the app version that wrote them. Deleting cannot be undone.",
            fontSize = 13.sp,
            color = androidx.compose.material3.MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
        )
        Spacer(Modifier.height(8.dp))
        counts.forEach { (version, count) ->
            TextButton(onClick = { onDeleteVersion(version) }) {
                Text("Delete $version ($count)")
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            TextButton(onClick = onCancel) { Text("Cancel") }
            Spacer(Modifier.width(8.dp))
            TextButton(onClick = onDeleteAll) { Text("Delete all") }
        }
    }
}
