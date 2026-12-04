// Concord: the Reports rows, shown on the main settings screen.
package com.mochyy.mochymusic.ui.screens.settings

import android.widget.Toast
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import com.mochyy.mochymusic.R
import com.mochyy.mochymusic.ui.component.SettingsItem
import com.mochyy.mochymusic.utils.rememberPreference

@Composable
internal fun reportSettingsItems(): List<SettingsItem> {
    val context = LocalContext.current
    val (shake, setShake) = rememberPreference(
        com.mochyy.mochymusic.constants.ShakeToReportKey,
        defaultValue = false,
    )
    val reports = remember { com.mochyy.mochymusic.reports.ReportStore.all(context) }
    val summary = remember(reports) {
        com.mochyy.mochymusic.reports.ReportStore.summary(context)
    }
    var exportTarget by remember { mutableStateOf<android.net.Uri?>(null) }
    val zip = remember { com.mochyy.mochymusic.reports.ReportStore.exportZip(context) }
    val picker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri ->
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
            onClick = { com.mochyy.mochymusic.reports.ReportRequest.request() },
        ),
        SettingsItem(
            icon = painterResource(R.drawable.info),
            title = { Text("Export reports") },
            descriptionText = summary?.let { "Everything so far, grouped by version — $it" }
                ?: "Nothing saved yet.",
            detail = summary,
            iconShape = CircleShape,
            enabled = zip != null,
            highlightKey = "export reports",
            searchText = "export reports bug feature request zip",
            onClick = {
                val stamp = java.time.LocalDateTime.now()
                    .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmm"))
                picker.launch("concord-reports-$stamp.zip")
            },
        ),
    )
}

