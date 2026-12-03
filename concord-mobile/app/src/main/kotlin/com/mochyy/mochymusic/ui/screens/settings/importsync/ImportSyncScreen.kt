package com.mochyy.mochymusic.ui.screens.settings.importsync

import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import com.mochyy.mochymusic.R
import com.mochyy.mochymusic.applesync.AppleMatchStatus
import com.mochyy.mochymusic.applesync.AppleAccount
import com.mochyy.mochymusic.applesync.AppleAutoSync
import com.mochyy.mochymusic.applesync.ApplePlayPrefs
import com.mochyy.mochymusic.applesync.AppleRefreshSchedule
import com.mochyy.mochymusic.applesync.AppleWritePrefs
import com.mochyy.mochymusic.ui.component.DefaultDialog
import com.mochyy.mochymusic.ui.component.LocalZoomOutOverlayState
import com.mochyy.mochymusic.ui.component.AppSwitch
import com.mochyy.mochymusic.ui.component.SettingsGroup
import com.mochyy.mochymusic.ui.component.SettingsGroupStyle
import com.mochyy.mochymusic.ui.component.SettingsItem
import com.mochyy.mochymusic.ui.component.SubSettingsScaffold
import com.mochyy.mochymusic.ui.screens.devices.rememberDevicesLink
import com.mochyy.mochymusic.ui.screens.devices.showDeviceIntegration
import com.mochyy.mochymusic.viewmodels.ImportSyncViewModel
import kotlinx.coroutines.launch
import java.time.LocalDate

/** experimental hub: import from other services, sync a youtube account, tunemymusic csv, and backup */
@Composable
fun ImportSyncScreen(
    navController: NavController,
    viewModel: ImportSyncViewModel = hiltViewModel(),
) {
    val progress by viewModel.importProgress.collectAsState()
    val exportMessage by viewModel.exportMessage.collectAsState()
    // Concord: the Apple refresh's shared progress (row, card and notification read it), and the
    // animated-covers switch
    val appleSync = com.mochyy.mochymusic.applesync.AppleSyncStatus.progress
    val appleAnimated by viewModel.appleAnimatedCovers.collectAsState()
    // Concord: the master switch every write path reads. Nothing here changes Apple while it is off;
    // it defaulted to on with no way to see or turn it off, which is not something to leave hidden
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var appleWrites by remember { mutableStateOf<Boolean?>(null) }
    var appleOnOpen by remember { mutableStateOf<Boolean?>(null) }
    // minutes between background refreshes, 0 = off (AppleRefreshSchedule)
    var appleRefresh by remember { mutableStateOf(0) }
    // when the last finished sync ran, ms since 1970; 0 when there has never been one
    var appleLastRead by remember { mutableStateOf(0L) }
    // when a quiet pass last failed; newer than appleLastRead means the last try did not finish
    var appleLastFailed by remember { mutableStateOf(0L) }
    var appleReporting by remember { mutableStateOf<Boolean?>(null) }
    var applePrivate by remember { mutableStateOf<Boolean?>(null) }
    // re-read on every return, so connecting on the sign-in page updates this row without a restart
    LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
        scope.launch {
            appleWrites = AppleWritePrefs.enabled(context)
            appleOnOpen = AppleAutoSync.enabled(context)
            appleRefresh = AppleRefreshSchedule.readMinutes(context)
            appleLastRead = AppleRefreshSchedule.lastReadAt(context)
            appleLastFailed = AppleRefreshSchedule.lastFailedAt(context)
            appleReporting = ApplePlayPrefs.reporting(context)
            applePrivate = ApplePlayPrefs.privateListening(context)
        }
    }
    // Concord: the matching run lives in a service, so its state is read from the object both it and
    // this row write to, not from the view model that started it
    val appleMatch = AppleMatchStatus.progress
    val signedIn = rememberYouTubeSignedIn()
    val sheets = LocalZoomOutOverlayState.current
    val devices = rememberDevicesLink()

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) viewModel.export(uri)
    }

    SubSettingsScaffold(
        title = stringResource(R.string.import_sync_title),
        onBack = { navController.navigateUp() },
    ) {
        // Concord: whose account this is belongs to this card, not to the Integrations list beside
        // it — the row moved here with the page.
        var appleName by remember { mutableStateOf<String?>(null) }
        LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
            scope.launch { appleName = AppleAccount.me(context)?.name }
        }
        SettingsGroup(
            style = SettingsGroupStyle.Grouped,
            items = listOf(
                SettingsItem(
                    title = {
                        Text(
                            appleName?.let {
                                stringResource(R.string.import_sync_apple_account_named, it)
                            } ?: stringResource(R.string.import_sync_apple_account_title),
                        )
                    },
                    icon = painterResource(R.drawable.account),
                    iconShape = CircleShape,
                    onClick = {},
                ),
            ),
        )
        Spacer(Modifier.height(8.dp))

        if (progress.isRunning || progress.isDone) {
            val resync = progress.resync
            ImportInfoCard {
                Text(
                    text = when {
                        resync != null && progress.isRunning -> stringResource(R.string.import_sync_progress_resyncing, resync.playlistName)
                        progress.isRunning -> stringResource(
                                    R.string.import_sync_progress_importing_count,
                                    progress.processedTracks,
                                    progress.totalTracks,
                                )
                        progress.cancelled -> stringResource(R.string.import_sync_progress_stopped)
                        resync != null && resync.failed.size < resync.playlists -> {
                            val countText = if (resync.added == 1) {
                                stringResource(R.string.import_sync_progress_new_songs_single)
                            } else {
                                stringResource(R.string.import_sync_progress_new_songs_multiple, resync.added)
                            }
                            if (resync.playlists == 1) {
                                stringResource(R.string.import_sync_progress_resynced_single, resync.playlistName, countText)
                            } else {
                                stringResource(R.string.import_sync_progress_resynced_multiple, resync.playlists, countText)
                            }
                        }
                        progress.error != null -> stringResource(R.string.import_sync_progress_failed)
                        else -> stringResource(R.string.import_sync_progress_finished_count, progress.matchedTracks, progress.totalTracks)
                    },
                    style = MaterialTheme.typography.titleMedium,
                )
                if (progress.isRunning && progress.totalTracks > 0) {
                    Spacer(Modifier.height(10.dp))
                    LinearProgressIndicator(
                        progress = { progress.processedTracks.toFloat() / progress.totalTracks },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            SettingsGroup(
                style = SettingsGroupStyle.Grouped,
                items = listOf(
                    SettingsItem(
                        title = { Text(if (progress.isRunning) "See progress" else "See results") },
                        icon = painterResource(R.drawable.playlist_play),
                        iconShape = CircleShape,
                        onClick = { navController.navigate(ImportProgressRoute) { launchSingleTop = true } },
                    )
                ),
            )
            Spacer(Modifier.height(16.dp))
        }

        // Concord: the matching run's own progress card, so a run started here, or left running while
        // away, is visible the moment the screen is back. Same card as an import's progress.
        if (appleMatch.running) {
            ImportInfoCard {
                Text(
                    text = stringResource(R.string.import_sync_apple_match_notification_title),
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(Modifier.height(10.dp))
                val fraction = appleMatch.fraction
                if (fraction == null) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                } else {
                    LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(
                        R.string.import_sync_apple_match_progress,
                        appleMatch.matched,
                        appleMatch.total,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Spacer(Modifier.height(8.dp))
        }

        SettingsGroup(
            style = SettingsGroupStyle.Grouped,
            items = listOf(
                // Concord: no import card. Apple's library is the library — the sync reads it, and
                // nothing is copied in from somewhere else (the other providers' pages stay in the
                // tree, unhooked, until their own removal). The account itself lives on Integrations.
                // Concord: read the Apple Music library into the app. Sits beside Import because it
                // is the same question — the sign-in it needs lives on that screen.
                SettingsItem(
                    // the Grouped style drops descriptionText, so the state has to be the title
                    title = {
                        Text(
                            when {
                                // the flow's own phase sentence, so the row says which part is running
                                appleSync.running -> appleSync.phase.ifBlank {
                                    stringResource(R.string.import_sync_apple_read_title)
                                }
                                appleSync.finishedMessage != null -> if (appleSync.failed) {
                                    stringResource(
                                        R.string.import_sync_apple_read_failed,
                                        appleSync.finishedMessage.orEmpty(),
                                    )
                                } else {
                                    appleSync.finishedMessage.orEmpty()
                                }
                                else -> stringResource(R.string.import_sync_apple_read_title)
                            },
                        )
                    },
                    icon = painterResource(R.drawable.sync),
                    iconShape = CircleShape,
                    onClick = { viewModel.syncAppleMusic() },
                ),
                // Concord: fill the Apple <-> YouTube reference; the run lives in a service, so one tap
                // matches the whole library even after this screen is left
                SettingsItem(
                    title = {
                        Text(
                            when {
                                appleMatch.running -> stringResource(
                                    R.string.import_sync_apple_match_progress,
                                    appleMatch.matched,
                                    appleMatch.total,
                                )
                                appleMatch.finishedMessage != null -> appleMatch.finishedMessage.orEmpty()
                                else -> stringResource(R.string.import_sync_apple_match_title)
                            },
                        )
                    },
                    icon = painterResource(R.drawable.sync),
                    iconShape = CircleShape,
                    onClick = { viewModel.matchAppleOnYouTube() },
                ),
                // Concord: Apple's motion artwork is a fetch and a look; give the person the switch
                SettingsItem(
                    title = { Text(stringResource(R.string.import_sync_apple_animated_title)) },
                    descriptionText = stringResource(R.string.import_sync_apple_animated_desc),
                    icon = painterResource(R.drawable.slow_motion_video),
                    iconShape = CircleShape,
                    onClick = { viewModel.setAppleAnimatedCovers(!appleAnimated) },
                    trailingContent = {
                        AppSwitch(
                            checked = appleAnimated,
                            onCheckedChange = { viewModel.setAppleAnimatedCovers(it) },
                        )
                    },
                ),
                SettingsItem(
                    title = { Text(stringResource(R.string.import_sync_apple_writes_title)) },
                    descriptionText = stringResource(R.string.import_sync_apple_writes_desc),
                    icon = painterResource(R.drawable.sync),
                    iconShape = CircleShape,
                    onClick = {
                        val next = !(appleWrites ?: true)
                        appleWrites = next
                        scope.launch { AppleWritePrefs.set(context, next) }
                    },
                    trailingContent = {
                        AppSwitch(
                            checked = appleWrites ?: true,
                            onCheckedChange = { next ->
                                appleWrites = next
                                scope.launch { AppleWritePrefs.set(context, next) }
                            },
                        )
                    },
                ),
                SettingsItem(
                    title = { Text(stringResource(R.string.import_sync_apple_on_open_title)) },
                    descriptionText = stringResource(R.string.import_sync_apple_on_open_desc),
                    icon = painterResource(R.drawable.sync),
                    iconShape = CircleShape,
                    onClick = {
                        val next = !(appleOnOpen ?: true)
                        appleOnOpen = next
                        scope.launch { AppleAutoSync.setEnabled(context, next) }
                    },
                    trailingContent = {
                        AppSwitch(
                            checked = appleOnOpen ?: true,
                            onCheckedChange = { next ->
                                appleOnOpen = next
                                scope.launch { AppleAutoSync.setEnabled(context, next) }
                            },
                        )
                    },
                ),
                // Concord: the interval a refresh runs on with the app closed, which sync-on-open
                // cannot cover. Read-only by design, so it stays available with writes switched off.
                // The line under it is a description composable, not descriptionText: that one is
                // hidden when descriptions are hidden, which would leave the row showing no value.
                SettingsItem(
                    title = { Text(stringResource(R.string.import_sync_apple_refresh_title)) },
                    description = {
                        Text(
                            if (appleLastRead > 0) {
                                stringResource(
                                    if (appleLastFailed > appleLastRead) {
                                        R.string.import_sync_apple_refresh_line_failed
                                    } else {
                                        R.string.import_sync_apple_refresh_line
                                    },
                                    appleRefreshLabel(appleRefresh),
                                    DateUtils.getRelativeTimeSpanString(
                                        appleLastRead,
                                        System.currentTimeMillis(),
                                        DateUtils.MINUTE_IN_MILLIS,
                                        DateUtils.FORMAT_ABBREV_RELATIVE,
                                    ).toString(),
                                )
                            } else if (appleLastFailed > 0) {
                                stringResource(
                                    R.string.import_sync_apple_refresh_never_failed,
                                    appleRefreshLabel(appleRefresh),
                                )
                            } else {
                                stringResource(R.string.import_sync_apple_refresh_line_never, appleRefreshLabel(appleRefresh))
                            },
                        )
                    },
                    icon = painterResource(R.drawable.sync),
                    iconShape = CircleShape,
                    onClick = {
                        sheets.showAppleRefreshSheet(selected = appleRefresh) { minutes ->
                            appleRefresh = minutes
                            scope.launch { AppleRefreshSchedule.saveMinutes(context, minutes) }
                            AppleRefreshSchedule.apply(context, minutes)
                        }
                    },
                ),
                // Concord: Apple's play report, and the one switch that stops it
                SettingsItem(
                    title = { Text(stringResource(R.string.import_sync_apple_report_title)) },
                    descriptionText = stringResource(R.string.import_sync_apple_report_desc),
                    icon = painterResource(R.drawable.sync),
                    iconShape = CircleShape,
                    onClick = {
                        val next = !(appleReporting ?: true)
                        appleReporting = next
                        scope.launch { ApplePlayPrefs.setReporting(context, next) }
                    },
                    trailingContent = {
                        AppSwitch(
                            checked = appleReporting ?: true,
                            onCheckedChange = { next ->
                                appleReporting = next
                                scope.launch { ApplePlayPrefs.setReporting(context, next) }
                            },
                        )
                    },
                ),
                SettingsItem(
                    title = { Text(stringResource(R.string.import_sync_apple_private_title)) },
                    descriptionText = stringResource(R.string.import_sync_apple_private_desc),
                    icon = painterResource(R.drawable.sync),
                    iconShape = CircleShape,
                    onClick = {
                        val next = !(applePrivate ?: false)
                        applePrivate = next
                        scope.launch { ApplePlayPrefs.setPrivateListening(context, next) }
                    },
                    trailingContent = {
                        AppSwitch(
                            checked = applePrivate ?: false,
                            onCheckedChange = { next ->
                                applePrivate = next
                                scope.launch { ApplePlayPrefs.setPrivateListening(context, next) }
                            },
                        )
                    },
                ),
                SettingsItem(
                    title = { Text(stringResource(R.string.devices_title)) },
                    highlightKey = "Device integration",
                    descriptionText = stringResource(R.string.devices_row_detail),
                    icon = painterResource(R.drawable.smartphone),
                    iconShape = CircleShape,
                    onClick = { sheets.showDeviceIntegration(devices) },
                ),
            ),
        )

        Spacer(Modifier.height(16.dp))

        SettingsGroup(
            title = stringResource(R.string.import_sync_backup_title),
            style = SettingsGroupStyle.Grouped,
            items = listOf(
                SettingsItem(
                    title = { Text(stringResource(R.string.import_sync_export_csv_title)) },
                    highlightKey = "Export to Concord CSV",
                    descriptionText = stringResource(R.string.import_sync_export_csv_desc),
                    detail = stringResource(R.string.import_sync_export_csv_detail),
                    icon = painterResource(R.drawable.backup),
                    iconShape = CircleShape,
                    onClick = { exportLauncher.launch("Concord-library-${LocalDate.now()}.csv") },
                ),
            ),
        )
    }

    exportMessage?.let { message ->
        val working = message == "Exporting…"
        DefaultDialog(
            onDismiss = { if (!working) viewModel.clearExportMessage() },
            buttons = {
                if (!working) TextButton(onClick = viewModel::clearExportMessage) { Text(stringResource(R.string.import_sync_btn_ok)) }
            },
        ) {
            Text(if (working) stringResource(R.string.import_sync_exporting) else message, style = MaterialTheme.typography.bodyLarge)
        }
    }
}
