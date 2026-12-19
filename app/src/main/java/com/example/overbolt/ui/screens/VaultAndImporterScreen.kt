package com.example.overbolt.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.R
import com.example.overbolt.data.local.OdometerLogType
import com.example.overbolt.diagnostics.OverBoltDebugLogger
import com.example.overbolt.network.GitHubUpdateUiState
import com.example.overbolt.profiles.DashCamDriverType
import com.example.overbolt.profiles.HardwareProfilePreset
import com.example.overbolt.profiles.ObdProtocolProfile
import com.example.overbolt.ui.OverBoltViewModel
import com.example.overbolt.ui.components.CockpitCard
import com.example.overbolt.ui.components.MasterBundleAndMrePdfCard
import com.example.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * =========================================================================================
 * TAB 6: BACKFILL IMPORTER, ML KIT OCR, 6-TAB .XLSX / FLEXIBLE VAULT & HARDWARE CONFIG
 * =========================================================================================
 */
@Composable
fun VaultAndImporterScreen(
    viewModel: OverBoltViewModel,
    onOpenWatchSimulator: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val ocrResults by viewModel.ocrResults.collectAsStateWithLifecycle()
    val odometerLogs by viewModel.odometerLogs.collectAsStateWithLifecycle()
    val taxRules by viewModel.taxRules.collectAsStateWithLifecycle()
    val watchBridgeRunning by viewModel.watchBridgeRunning.collectAsStateWithLifecycle()
    val watchStatus by viewModel.watchConnectivityStatus.collectAsStateWithLifecycle()
    val lastWatchSyncMs by viewModel.lastWatchSyncMs.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()
    val debugLogLines by OverBoltDebugLogger.recentLines.collectAsStateWithLifecycle()

    val saveDebugLogLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(OverBoltDebugLogger.readFullLogText().toByteArray(Charsets.UTF_8))
                }
                viewModel.postStatus("Saved OverBolt_Debug_Log.txt cleanly!")
            }.onFailure { err ->
                viewModel.postStatus("Could not save debug log: ${err.message}")
            }
        }
    }

    // Zero-permission SAF launchers (Google Drive supported natively via Android Document Provider!)
    val timelineJsonPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { viewModel.importGoogleTimelineUri(it) }
    }
    val chargeCsvPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { viewModel.importChargeCsvUri(it) }
    }
    val xlsxExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
    ) { uri ->
        uri?.let { viewModel.exportXlsxToUri(it) }
    }
    val jsonBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        uri?.let { viewModel.exportJsonBackupToUri(it) }
    }
    val sqliteDbBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        uri?.let { viewModel.exportSqliteDbBackupToUri(it) }
    }
    val handbookPdfLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        uri?.let { viewModel.exportHandbookPdfToUri(it) }
    }
    val neonHardwareCoachPdfLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        uri?.let { viewModel.exportNeonHardwareCoachPdfToUri(it) }
    }

    // Zero-permission Android Photo Picker for ML Kit OCR screenshots (ChargePoint, NeoCharge, Instacart, DoorDash)
    val screenshotPhotoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(maxItems = 15)
    ) { uris ->
        if (uris.isNotEmpty()) viewModel.processScreenshotsWithMlKitOcr(uris)
    }

    // Editable hardware & financial configuration fields
    var abrpTokenDraft by remember(settings.abrpUserToken) { mutableStateOf(settings.abrpUserToken) }
    var esp32UrlDraft by remember(settings.esp32BridgeBaseUrl) { mutableStateOf(settings.esp32BridgeBaseUrl) }
    var esp32TokenDraft by remember(settings.esp32AuthToken) { mutableStateOf(settings.esp32AuthToken) }
    var iiweyUrlDraft by remember(settings.iiweyDashCamBaseUrl) { mutableStateOf(settings.iiweyDashCamBaseUrl) }
    var emailDraft by remember(settings.diagnosticAlertEmail) { mutableStateOf(settings.diagnosticAlertEmail) }
    var gasPriceDraft by remember(settings.manualGasFallbackPrice) { mutableStateOf(settings.manualGasFallbackPrice.toString()) }
    var gasStationDraft by remember(settings.manualGasStationName) { mutableStateOf(settings.manualGasStationName) }
    var odoInputDraft by remember { mutableStateOf("") }
    var irsFeedUrlDraft by remember(settings.irsRatesFeedUrl) { mutableStateOf(settings.irsRatesFeedUrl) }
    var irsYearDraft by remember { mutableStateOf("2026") }
    var irsBizRateDraft by remember { mutableStateOf("0.725") }
    var irsMedRateDraft by remember { mutableStateOf("0.205") }
    var irsCharRateDraft by remember { mutableStateOf("0.140") }
    var recalculateTripsOnRuleSave by remember { mutableStateOf(true) }
    var watchBridgePortDraft by remember(settings.watchBridgePort) { mutableStateOf(settings.watchBridgePort.toString()) }
    var watchBridgeTokenDraft by remember(settings.watchBridgeToken) { mutableStateOf(settings.watchBridgeToken) }
    var gracePeriodDraft by remember(settings.gracePeriodMinutes) { mutableStateOf(settings.gracePeriodMinutes.toString()) }
    var ocrMatchBufferDraft by remember(settings.ocrMatchBufferMinutes) { mutableStateOf(settings.ocrMatchBufferMinutes.toString()) }
    var homeOfficeQualifiedDraft by remember(settings.homeOfficeQualified) { mutableStateOf(settings.homeOfficeQualified) }
    var googleRoadsKeyDraft by remember(settings.googleRoadsApiKey) { mutableStateOf(settings.googleRoadsApiKey) }
    var showOpenSourceLicensesDialog by remember { mutableStateOf(false) }

    // Hardware & Vehicle Profile drafts (Default = 2021 Bolt EV Reference Rig)
    val activeProfile by viewModel.activeHardwareProfile.collectAsStateWithLifecycle()
    var vehicleNameDraft by remember(settings.profileVehicleName) { mutableStateOf(settings.profileVehicleName) }
    var speakerNameDraft by remember(settings.profileSpeakerName) { mutableStateOf(settings.profileSpeakerName) }
    var batteryKwhDraft by remember(settings.profileBatteryCapacityKwh) { mutableStateOf(settings.profileBatteryCapacityKwh.toString()) }
    var dashCamNameDraft by remember(settings.profileDashCamName) { mutableStateOf(settings.profileDashCamName) }
    var selectedCamDriver by remember(settings.dashCamDriverType) { mutableStateOf(DashCamDriverType.fromId(settings.dashCamDriverType)) }
    var selectedObdProtocol by remember(settings.obdProtocolProfile) { mutableStateOf(ObdProtocolProfile.fromId(settings.obdProtocolProfile)) }
    var customListPathDraft by remember(settings.customDashCamListPath) { mutableStateOf(settings.customDashCamListPath) }
    var customSnapPathDraft by remember(settings.customDashCamSnapshotPath) { mutableStateOf(settings.customDashCamSnapshotPath) }
    var customDlPrefixDraft by remember(settings.customDashCamDownloadPrefix) { mutableStateOf(settings.customDashCamDownloadPrefix) }

    // Manual Backup Provider / Network Location drafts (zero Google account connected by default!)
    var backupEndpointDraft by remember(settings.backupCustomEndpointUrl) { mutableStateOf(settings.backupCustomEndpointUrl) }
    var backupUserDraft by remember(settings.backupCustomUsername) { mutableStateOf(settings.backupCustomUsername) }
    var backupSecretDraft by remember(settings.backupCustomPasswordOrToken) { mutableStateOf(settings.backupCustomPasswordOrToken) }

    // GitHub Releases Direct In-App Updater state (downloads verified GitHub APK & launches Android installer)
    val githubUpdateState by viewModel.githubUpdateState.collectAsStateWithLifecycle()
    val apkDownloadProgress by viewModel.apkDownloadProgress.collectAsStateWithLifecycle()
    val downloadedApkFile by viewModel.downloadedUpdateApkFile.collectAsStateWithLifecycle()
    val apkInstallError by viewModel.apkInstallError.collectAsStateWithLifecycle()
    val initialRepoSlug = settings.githubUpdateRepoSlug.ifBlank { viewModel.defaultBuildGithubRepo }
    var githubRepoDraft by remember(initialRepoSlug) { mutableStateOf(initialRepoSlug) }

    val dateTag = remember { SimpleDateFormat("yyyyMMdd", Locale.US).format(Date()) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text("Backfill, OCR & Tax Vault", style = MaterialTheme.typography.headlineLarge)
            Text(
                text = "Timeline Streamer • ML Kit Screenshot OCR • 6-Tab IRS .xlsx & Flexible Backup",
                style = MaterialTheme.typography.bodySmall,
                color = CockpitTextSecondary
            )
        }

        // 0A. ALWAYS-ON FLIGHT RECORDER DEBUG LOG (.TXT EXPORT FOR REAL-CAR TROUBLESHOOTING)
        item {
            CockpitCard(borderColor = BoltElectricCyan.copy(alpha = 0.7f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.BugReport, contentDescription = "Debug Log", tint = BoltElectricCyan)
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Live Diagnostic Log (${debugLogLines.size} events)", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Records every button press, Vgate BLE/SPP command, raw Bolt CAN hex reply, YouTube/Cast action & outcome.",
                            style = MaterialTheme.typography.bodySmall,
                            color = CockpitTextSecondary
                        )
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            val ok = OverBoltDebugLogger.shareLogFile(context)
                            if (!ok) viewModel.postStatus("Could not open Android Share Sheet.")
                        },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("vault_share_debug_log_btn"),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Icon(Icons.Default.Share, contentDescription = "Share Log", modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Share .txt", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { saveDebugLogLauncher.launch("OverBolt_Debug_Log_$dateTag.txt") },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("vault_save_debug_log_btn"),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Icon(Icons.Default.SaveAlt, contentDescription = "Save Log", modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Save .txt", maxLines = 1)
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            val count = OverBoltDebugLogger.copyFullLogToClipboard(context)
                            viewModel.postStatus("Copied $count debug log lines to clipboard.")
                        },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("vault_copy_debug_log_btn")
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = "Copy Log", modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Copy All", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = {
                            OverBoltDebugLogger.clearLogs()
                            viewModel.postStatus("Cleared diagnostic log file.")
                        },
                        modifier = Modifier.weight(0.75f).heightIn(min = 48.dp).testTag("vault_clear_debug_log_btn")
                    ) {
                        Text("Clear", color = ThermalAmber, maxLines = 1)
                    }
                }
            }
        }

        // 0. GITHUB APP UPDATES & ILLUSTRATED HANDBOOK PDF
        item {
            CockpitCard(borderColor = RegenEmerald.copy(alpha = 0.65f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("App Updates (GitHub) & Handbook PDF", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = buildString {
                                append("Installed: v${viewModel.currentAppVersionName} (code ${viewModel.currentAppVersionCode}) • Built ${viewModel.currentAppBuildUtc}")
                                viewModel.installedSigningCertShort?.let { append(" • Key $it…") }
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = BoltElectricCyan
                        )
                    }
                    Icon(Icons.Default.SystemUpdate, contentDescription = "GitHub Updates", tint = RegenEmerald)
                }

                Text(
                    text = "Check your GitHub repository's Releases (including rolling 'latest' CI builds) to download and install APK updates directly inside OverBolt OS without losing your data.",
                    style = MaterialTheme.typography.bodySmall,
                    color = CockpitTextSecondary
                )

                OutlinedTextField(
                    value = githubRepoDraft,
                    onValueChange = { githubRepoDraft = it },
                    label = { Text("GitHub Repo (owner/repo)") },
                    placeholder = { Text("yourname/Overbolt-OS-Bolt-EV") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("github_update_repo_input")
                )

                Button(
                    onClick = { viewModel.checkForGitHubUpdates(githubRepoDraft) },
                    enabled = githubUpdateState !is GitHubUpdateUiState.Checking && apkDownloadProgress == null,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = RegenEmerald,
                        contentColor = CarbonObsidian
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("check_github_updates_btn")
                ) {
                    if (githubUpdateState is GitHubUpdateUiState.Checking) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = CarbonObsidian
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Checking GitHub Releases...")
                    } else {
                        Icon(Icons.Default.Refresh, contentDescription = "Check Updates", modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Check GitHub for Updates")
                    }
                }

                // Live in-app APK download progress bar
                apkDownloadProgress?.let { pct ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Downloading APK from GitHub... $pct%",
                            style = MaterialTheme.typography.labelMedium,
                            color = BoltElectricCyan
                        )
                        LinearProgressIndicator(
                            progress = { (pct / 100f).coerceIn(0f, 1f) },
                            color = BoltElectricCyan,
                            trackColor = ElevatedGunmetal,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                when (val state = githubUpdateState) {
                    is GitHubUpdateUiState.Success -> {
                        val info = state.info
                        val statusColor = when {
                            info.isUpdateAvailable -> RegenEmerald
                            info.isRemoteOlderThanInstalled -> ThermalAmber
                            else -> BoltElectricCyan
                        }
                        val statusHeadline = when {
                            info.isUpdateAvailable -> "UPDATE AVAILABLE: ${info.releaseTitle}"
                            info.isRemoteOlderThanInstalled -> "GITHUB BEHIND PHONE: ${info.releaseTitle}"
                            else -> "UP TO DATE: ${info.releaseTitle}"
                        }
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = ElevatedGunmetal,
                            border = BorderStroke(
                                1.dp,
                                if (info.isUpdateAvailable || info.isRemoteOlderThanInstalled) statusColor else HairlineSlateBorder
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = statusHeadline,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = statusColor
                                )
                                Text(
                                    text = buildString {
                                        append("Tag: ${info.tagName}")
                                        if (info.publishedAt.isNotBlank()) append(" • ${info.publishedAt}")
                                        info.remoteVersionCode?.let { rc ->
                                            append(" • GitHub build $rc vs Phone ${info.currentVersionCode}")
                                        }
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = CockpitTextSecondary
                                )
                                if (info.remoteWatchVersionName != null || info.remoteWatchVersionCode != null) {
                                    Text(
                                        text = "GitHub Watch ZPK: v${info.remoteWatchVersionName ?: "--"}${info.remoteWatchVersionCode?.let { " (code $it)" }.orEmpty()}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = BoltElectricCyan
                                    )
                                }
                                if (info.isRemoteOlderThanInstalled) {
                                    Text(
                                        text = "Android blocks installing build ${info.remoteVersionCode} over newer installed build ${info.currentVersionCode}. Push the latest commit to main so GitHub Actions publishes a monotonic build > ${info.currentVersionCode}.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = ThermalAmber
                                    )
                                }
                                if (info.releaseNotes.isNotBlank()) {
                                    Text(
                                        text = info.releaseNotes,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = CockpitTextDim,
                                        maxLines = 4
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (info.preferredApkDownloadUrl != null) {
                                        Button(
                                            onClick = {
                                                viewModel.downloadAndInstallGitHubApk(
                                                    apkUrl = info.preferredApkDownloadUrl,
                                                    fileName = info.preferredApkName ?: "OverBolt-OS-update.apk"
                                                )
                                            },
                                            enabled = apkDownloadProgress == null,
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = BoltElectricCyan,
                                                contentColor = CarbonObsidian
                                            ),
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                            modifier = Modifier
                                                .weight(1.25f)
                                                .height(48.dp)
                                                .testTag("download_install_github_apk_btn")
                                        ) {
                                            Icon(Icons.Default.Download, contentDescription = "Download and Install APK", modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Install Update", maxLines = 1, softWrap = false)
                                        }
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            viewModel.openExternalUrlInBrowser(
                                                info.releasePageUrl,
                                                "GitHub release"
                                            )
                                        },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                        modifier = Modifier
                                            .weight(0.95f)
                                            .height(48.dp)
                                            .testTag("open_github_release_btn")
                                    ) {
                                        Icon(Icons.Default.OpenInBrowser, contentDescription = "Open GitHub", modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("GitHub", maxLines = 1, softWrap = false)
                                    }
                                }
                                if (downloadedApkFile != null && apkDownloadProgress == null) {
                                    FilledTonalButton(
                                        onClick = { viewModel.installCachedUpdateApk() },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("install_cached_apk_btn")
                                    ) {
                                        Icon(Icons.Default.InstallMobile, contentDescription = "Install Downloaded APK", modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text("Install Downloaded APK (${downloadedApkFile?.name.orEmpty()})", maxLines = 1)
                                    }
                                }
                                apkInstallError?.let { installErr ->
                                    Surface(
                                        shape = MaterialTheme.shapes.small,
                                        color = FaultCrimson.copy(alpha = 0.14f),
                                        border = BorderStroke(1.dp, ThermalAmber.copy(alpha = 0.8f)),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("apk_install_error_card")
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(10.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Text(
                                                text = installErr,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = ThermalAmber
                                            )
                                            if (installErr.contains("Signing key changed", ignoreCase = true)) {
                                                Text(
                                                    text = "Android blocks in-place updates between two different signing certificates to protect private databases. Back up your Vault JSON below before a one-time reinstall, or sign CI releases with your original upload keystore.",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = CockpitTextSecondary
                                                )
                                                OutlinedButton(
                                                    onClick = {
                                                        jsonBackupLauncher.launch("OverBolt_FullVault_Backup_$dateTag.json")
                                                    },
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .height(48.dp)
                                                        .testTag("update_mismatch_backup_json_btn")
                                                ) {
                                                    Icon(Icons.Default.SaveAlt, contentDescription = "Export Vault JSON Backup", modifier = Modifier.size(18.dp))
                                                    Spacer(Modifier.width(8.dp))
                                                    Text("Export Full Vault Backup (.json)", maxLines = 1)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    is GitHubUpdateUiState.Error -> {
                        Text(
                            text = state.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = FaultCrimson
                        )
                    }

                    else -> Unit
                }

                HorizontalDivider(color = HairlineSlateBorder)

                OutlinedButton(
                    onClick = { handbookPdfLauncher.launch("OverBolt_OS_Handbook_$dateTag.pdf") },
                    enabled = !isBusy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("download_handbook_pdf_btn")
                ) {
                    Icon(Icons.Default.PictureAsPdf, contentDescription = "Download Handbook PDF", modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Download OverBolt OS Handbook (PDF)", maxLines = 1)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            neonHardwareCoachPdfLauncher.launch(
                                "OverBolt_OS_Gemini_Neon_Live_Camera_Hardware_Coach_$dateTag.pdf"
                            )
                        },
                        enabled = !isBusy,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier
                            .weight(1.15f)
                            .height(48.dp)
                            .testTag("download_neon_hardware_coach_pdf_btn")
                    ) {
                        Icon(Icons.Default.Videocam, contentDescription = "Gemini Neon Coach PDF", modifier = Modifier.size(17.dp), tint = BoltElectricCyan)
                        Spacer(Modifier.width(6.dp))
                        Text("Neon Live Coach (PDF)", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = {
                            val prompt = viewModel.readBundledNeonLivePromptText()
                            if (prompt.isNotBlank()) {
                                val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                                cm?.setPrimaryClip(
                                    android.content.ClipData.newPlainText(
                                        "OverBolt Gemini Neon Live Camera Prompt",
                                        prompt
                                    )
                                )
                                viewModel.postStatus("Copied Gemini Neon Live-Camera Hardware Prompt to clipboard!")
                            } else {
                                viewModel.postStatus("Could not load bundled Gemini Neon prompt asset.")
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier
                            .weight(0.95f)
                            .height(48.dp)
                            .testTag("copy_neon_live_prompt_btn")
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = "Copy Live Camera Prompt", modifier = Modifier.size(16.dp), tint = RegenEmerald)
                        Spacer(Modifier.width(6.dp))
                        Text("Copy Prompt", maxLines = 1)
                    }
                }
            }
        }

        // 1. STREAMING TIMELINE.JSON & ML KIT OCR IMPORTER
        item {
            CockpitCard(borderColor = BoltElectricCyan.copy(alpha = 0.6f)) {
                Text("Time-Machine Catch-Up Importer", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "Streams massive Google Timeline.json files with near-zero RAM and runs 100% offline ML Kit OCR on ChargePoint, NeoCharge, Instacart & DoorDash screenshots.",
                    style = MaterialTheme.typography.bodySmall,
                    color = CockpitTextSecondary
                )

                Button(
                    onClick = {
                        screenshotPhotoPicker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    enabled = !isBusy,
                    modifier = Modifier.fillMaxWidth().testTag("import_ocr_screenshots_btn")
                ) {
                    Icon(Icons.Default.DocumentScanner, contentDescription = "OCR Screenshots", modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Scan ChargePoint / NeoCharge / Gig Screenshots (ML Kit)")
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { timelineJsonPicker.launch(arrayOf("application/json", "text/plain", "*/*")) },
                        enabled = !isBusy,
                        modifier = Modifier.weight(1f).testTag("import_timeline_json_btn")
                    ) {
                        Icon(Icons.Default.History, contentDescription = "Timeline JSON", modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Timeline.json")
                    }
                    OutlinedButton(
                        onClick = { chargeCsvPicker.launch(arrayOf("text/csv", "text/comma-separated-values", "*/*")) },
                        enabled = !isBusy,
                        modifier = Modifier.weight(1f).testTag("import_charge_csv_btn")
                    ) {
                        Icon(Icons.Default.TableChart, contentDescription = "Charge CSV", modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Charge CSV")
                    }
                }

                if (ocrResults.isNotEmpty()) {
                    HorizontalDivider(color = HairlineSlateBorder)
                    Text("Latest ML Kit OCR Extractions:", style = MaterialTheme.typography.labelSmall, color = RegenEmerald)
                    ocrResults.take(5).forEach { r ->
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = ElevatedGunmetal,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(8.dp)) {
                                Text("${r.detectedAppName} (${r.type.name})", style = MaterialTheme.typography.titleSmall, color = BoltElectricCyan)
                                Text(
                                    text = "kWh: ${r.extractedKwh ?: "--"} • Cost: ${r.extractedCostUsd?.let { "$$it" } ?: if (r.isFreeSession) "$0.00 FREE" else "--"} • Miles: ${r.extractedMiles ?: "--"}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = CockpitTextPrimary
                                )
                            }
                        }
                    }
                }
            }
        }

        // 2. 6-TAB IRS SCHEDULE C .XLSX & FLEXIBLE VAULT BACKUP (ZERO DEFAULT CLOUD ACCOUNT)
        item {
            val isNetworkProvider = settings.backupProviderType == "WEBDAV_NEXTCLOUD" ||
                settings.backupProviderType == "CUSTOM_HTTP_PUT"
            CockpitCard(borderColor = ArbitrageGold.copy(alpha = 0.65f)) {
                Text("IRS Schedule C Export & Flexible Backup", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "Privacy-first: No Google or cloud account is connected by default. Choose local storage, sign into your own cloud provider (Google Drive, OneDrive, Dropbox, Proton, etc.) inside Android's system save picker, or configure a custom WebDAV / NAS network endpoint below.",
                    style = MaterialTheme.typography.bodySmall,
                    color = CockpitTextSecondary
                )

                Text("Backup & Export Destination:", style = MaterialTheme.typography.labelSmall, color = BoltElectricCyan)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(
                        "SYSTEM_PICKER" to "System Save Picker (Local / Your Cloud Account)",
                        "WEBDAV_NEXTCLOUD" to "WebDAV / Nextcloud / Synology NAS (HTTP PUT)",
                        "CUSTOM_HTTP_PUT" to "Custom Network / Self-Hosted Endpoint (HTTP PUT)"
                    ).forEach { (key, label) ->
                        FilterChip(
                            selected = settings.backupProviderType == key,
                            onClick = { viewModel.updateSettings { it.copy(backupProviderType = key) } },
                            label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.fillMaxWidth().testTag("backup_provider_${key.lowercase()}")
                        )
                    }
                }

                Button(
                    onClick = { xlsxExportLauncher.launch("OverBolt_ScheduleC_$dateTag.xlsx") },
                    enabled = !isBusy,
                    colors = ButtonDefaults.buttonColors(containerColor = ArbitrageGold, contentColor = CarbonObsidian),
                    modifier = Modifier.fillMaxWidth().testTag("export_xlsx_btn")
                ) {
                    Icon(Icons.Default.Description, contentDescription = "Export XLSX", modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Export 6-Tab IRS Schedule C (.xlsx)", maxLines = 1, softWrap = false)
                }

                OutlinedButton(
                    onClick = { jsonBackupLauncher.launch("OverBolt_FullVault_Backup_$dateTag.json") },
                    enabled = !isBusy,
                    modifier = Modifier.fillMaxWidth().testTag("export_json_backup_btn")
                ) {
                    Icon(Icons.Default.Backup, contentDescription = "Backup JSON via Picker", modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Export Vault Backup via Save Picker (.json)")
                }

                OutlinedButton(
                    onClick = { sqliteDbBackupLauncher.launch("overbolt_os_vault_$dateTag.db") },
                    enabled = !isBusy,
                    modifier = Modifier.fillMaxWidth().testTag("export_sqlite_db_backup_btn")
                ) {
                    Icon(Icons.Default.Storage, contentDescription = "Export SQLite DB Backup", modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Export WAL-Checkpointed SQLite (.db)")
                }

                if (isNetworkProvider) {
                    HorizontalDivider(color = HairlineSlateBorder)
                    Text(
                        text = "Manual Network / Self-Hosted Backup Location:",
                        style = MaterialTheme.typography.labelMedium,
                        color = RegenEmerald
                    )
                    OutlinedTextField(
                        value = backupEndpointDraft,
                        onValueChange = { backupEndpointDraft = it },
                        label = { Text("WebDAV / NAS Folder URL (https://...)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("backup_endpoint_url_input")
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = backupUserDraft,
                            onValueChange = { backupUserDraft = it },
                            label = { Text("Username (Optional)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("backup_username_input")
                        )
                        OutlinedTextField(
                            value = backupSecretDraft,
                            onValueChange = { backupSecretDraft = it },
                            label = { Text("Password / Bearer Token") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.weight(1.2f).testTag("backup_secret_input")
                        )
                    }
                    Button(
                        onClick = {
                            viewModel.exportJsonBackupToNetworkEndpoint(
                                endpointUrl = backupEndpointDraft,
                                username = backupUserDraft,
                                passwordOrToken = backupSecretDraft,
                                dateTag = dateTag
                            )
                        },
                        enabled = !isBusy,
                        colors = ButtonDefaults.buttonColors(containerColor = BoltElectricCyan, contentColor = CarbonObsidian),
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("upload_network_backup_btn")
                    ) {
                        Icon(Icons.Default.CloudUpload, contentDescription = "Upload Network Backup", modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Upload Vault Backup to Network Location")
                    }
                }
            }
        }

        // 2B. IRS STANDARD MILEAGE RULES (AUTO-SYNC & MANUAL EDITOR)
        item {
            CockpitCard(borderColor = RegenEmerald.copy(alpha = 0.65f)) {
                Text("IRS Standard Mileage Rules (Auto-Sync & Manual)", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "Download official annual IRS business/medical/charity mileage rates from irs.gov (or a custom JSON feed URL), or add/override any year manually and recalculate existing Schedule C trips.",
                    style = MaterialTheme.typography.bodySmall,
                    color = CockpitTextSecondary
                )

                OutlinedTextField(
                    value = irsFeedUrlDraft,
                    onValueChange = { irsFeedUrlDraft = it },
                    label = { Text("Optional Custom IRS JSON Feed URL (Blank = irs.gov)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("irs_feed_url_input")
                )

                Button(
                    onClick = {
                        viewModel.syncLatestIrsMileageRates(
                            customFeedUrlOverride = irsFeedUrlDraft,
                            recalculateExistingTrips = recalculateTripsOnRuleSave
                        )
                    },
                    enabled = !isBusy,
                    colors = ButtonDefaults.buttonColors(containerColor = RegenEmerald, contentColor = CarbonObsidian),
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("sync_irs_rates_btn")
                ) {
                    Icon(Icons.Default.CloudSync, contentDescription = "Sync IRS Mileage Rates", modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Download & Apply Latest IRS Mileage Rates")
                }

                if (taxRules.isNotEmpty()) {
                    HorizontalDivider(color = HairlineSlateBorder)
                    Text("Active IRS Tax Year Rules (${taxRules.size}):", style = MaterialTheme.typography.labelMedium, color = BoltElectricCyan)
                    taxRules.take(6).forEach { rule ->
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = ElevatedGunmetal,
                            border = BorderStroke(1.dp, HairlineSlateBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${rule.taxYear} • Business $${String.format(Locale.US, "%.3f", rule.businessRatePerMile)}/mi",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = ArbitrageGold
                                    )
                                    Text(
                                        text = "Medical $${String.format(Locale.US, "%.3f", rule.medicalMovingRatePerMile)} • Charity $${String.format(Locale.US, "%.3f", rule.charityRatePerMile)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = CockpitTextDim
                                    )
                                }
                                Row {
                                    IconButton(
                                        onClick = {
                                            irsYearDraft = rule.taxYear.toString()
                                            irsBizRateDraft = String.format(Locale.US, "%.3f", rule.businessRatePerMile)
                                            irsMedRateDraft = String.format(Locale.US, "%.3f", rule.medicalMovingRatePerMile)
                                            irsCharRateDraft = String.format(Locale.US, "%.3f", rule.charityRatePerMile)
                                            viewModel.postStatus("Loaded IRS ${rule.taxYear} rule into manual editor below.")
                                        },
                                        modifier = Modifier.size(48.dp).testTag("edit_irs_rule_${rule.taxYear}")
                                    ) {
                                        Icon(Icons.Default.Edit, contentDescription = "Edit ${rule.taxYear} IRS Rule", tint = BoltElectricCyan)
                                    }
                                    if (taxRules.size > 1) {
                                        IconButton(
                                            onClick = { viewModel.deleteIrsMileageRule(rule) },
                                            modifier = Modifier.size(48.dp).testTag("delete_irs_rule_${rule.taxYear}")
                                        ) {
                                            Icon(Icons.Default.DeleteOutline, contentDescription = "Delete ${rule.taxYear} IRS Rule", tint = CockpitTextDim)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(color = HairlineSlateBorder)
                Text("Manual Add / Override Tax Year", style = MaterialTheme.typography.labelMedium, color = CockpitTextPrimary)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = irsYearDraft,
                        onValueChange = { irsYearDraft = it },
                        label = { Text("Year") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("irs_manual_year_input")
                    )
                    OutlinedTextField(
                        value = irsBizRateDraft,
                        onValueChange = { irsBizRateDraft = it },
                        label = { Text("Biz $/mi") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1.2f).testTag("irs_manual_biz_input")
                    )
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = irsMedRateDraft,
                        onValueChange = { irsMedRateDraft = it },
                        label = { Text("Medical $/mi") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("irs_manual_med_input")
                    )
                    OutlinedTextField(
                        value = irsCharRateDraft,
                        onValueChange = { irsCharRateDraft = it },
                        label = { Text("Charity $/mi") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("irs_manual_char_input")
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = recalculateTripsOnRuleSave,
                        onCheckedChange = { recalculateTripsOnRuleSave = it },
                        modifier = Modifier.testTag("irs_recalc_trips_checkbox")
                    )
                    Text(
                        text = "Recalculate existing business trips for that tax year",
                        style = MaterialTheme.typography.bodySmall,
                        color = CockpitTextSecondary
                    )
                }
                OutlinedButton(
                    onClick = {
                        viewModel.saveManualIrsMileageRule(
                            taxYear = irsYearDraft.trim().toIntOrNull() ?: 0,
                            businessRate = irsBizRateDraft.trim().toDoubleOrNull() ?: 0.0,
                            medicalRate = irsMedRateDraft.trim().toDoubleOrNull() ?: 0.205,
                            charityRate = irsCharRateDraft.trim().toDoubleOrNull() ?: 0.14,
                            recalculateExistingTrips = recalculateTripsOnRuleSave
                        )
                    },
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("save_manual_irs_rule_btn")
                ) {
                    Icon(Icons.Default.Check, contentDescription = "Save Manual IRS Rule", modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Save Manual IRS Mileage Rule")
                }
            }
        }

        // 3. IRS SCHEDULE C ODOMETER LOGBOOK (JAN 1 / DEC 31)
        item {
            CockpitCard {
                Text("IRS Odometer Logbook (${odometerLogs.size})", style = MaterialTheme.typography.titleMedium)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = odoInputDraft,
                        onValueChange = { odoInputDraft = it },
                        label = { Text("Odometer Miles") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            val mi = odoInputDraft.toDoubleOrNull()
                            if (mi != null && mi > 0.0) {
                                viewModel.logOdometerSnapshot(mi, OdometerLogType.PERIODIC_CHECK, "Manual IRS Odometer Stamp")
                                odoInputDraft = ""
                            }
                        },
                        modifier = Modifier.testTag("log_odo_stamp_btn")
                    ) { Text("Stamp") }
                }
                odometerLogs.take(4).forEach { log ->
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = ElevatedGunmetal,
                        border = BorderStroke(1.dp, HairlineSlateBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(modifier = Modifier.padding(10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Column {
                                Text("${log.readingDate} • ${log.logType.name}", style = MaterialTheme.typography.labelMedium, color = BoltElectricCyan)
                                if (log.notes.isNotBlank()) Text(log.notes, style = MaterialTheme.typography.bodySmall, color = CockpitTextDim)
                            }
                            Text(String.format(Locale.US, "%.1f mi", log.odometerMiles), style = MaterialTheme.typography.titleSmall)
                        }
                    }
                }
            }
        }

        // 3B. HARDWARE & VEHICLE PROFILE BUILDER (OPEN-SOURCE FORK & MULTI-DEVICE SUPPORT)
        item {
            CockpitCard(borderColor = BoltElectricCyan.copy(alpha = 0.7f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Hardware & Vehicle Profile", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Active: ${activeProfile.preset.shortLabel} • ${activeProfile.dashCamLabel}",
                            style = MaterialTheme.typography.labelMedium,
                            color = BoltElectricCyan
                        )
                    }
                    Icon(Icons.Default.Tune, contentDescription = "Hardware Profile", tint = BoltElectricCyan)
                }
                Image(
                    painter = painterResource(id = R.drawable.hero_hardware_profiles),
                    contentDescription = "Open-source pluggable hardware and vehicle profiles architecture diagram",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(135.dp)
                        .clip(MaterialTheme.shapes.medium)
                )
                Text(
                    text = "2021 Bolt EV is the default reference profile (optional OnePlus 9 Pro spare node supported). Forkers or drivers on any other Android phone, car, or Wi-Fi dash cam can switch to Generic Car or customize their own rig below.",
                    style = MaterialTheme.typography.bodySmall,
                    color = CockpitTextSecondary
                )

                // Preset Selector Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    HardwareProfilePreset.entries.forEach { preset ->
                        val selected = activeProfile.preset == preset
                        FilterChip(
                            selected = selected,
                            onClick = { viewModel.applyHardwareProfilePreset(preset) },
                            label = { Text(preset.shortLabel, style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.weight(1f).testTag("hw_preset_${preset.id.lowercase()}")
                        )
                    }
                }

                Text(
                    text = activeProfile.preset.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = CockpitTextDim
                )

                HorizontalDivider(color = HairlineSlateBorder)
                Text("Customize Vehicle, OBD2 & Dash Cam Driver", style = MaterialTheme.typography.labelLarge, color = RegenEmerald)

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = vehicleNameDraft,
                        onValueChange = { vehicleNameDraft = it },
                        label = { Text("Vehicle Name") },
                        singleLine = true,
                        modifier = Modifier.weight(1.4f).testTag("profile_vehicle_name_input")
                    )
                    OutlinedTextField(
                        value = batteryKwhDraft,
                        onValueChange = { batteryKwhDraft = it },
                        label = { Text("Pack kWh") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(0.8f).testTag("profile_battery_kwh_input")
                    )
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = dashCamNameDraft,
                        onValueChange = { dashCamNameDraft = it },
                        label = { Text("Dash Cam Display Name") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = speakerNameDraft,
                        onValueChange = { speakerNameDraft = it },
                        label = { Text("Car Speaker Label") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                Text("Dash Cam Protocol Driver:", style = MaterialTheme.typography.labelSmall, color = CockpitTextSecondary)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    DashCamDriverType.entries.forEach { driver ->
                        FilterChip(
                            selected = selectedCamDriver == driver,
                            onClick = {
                                selectedCamDriver = driver
                                if (driver.defaultBaseUrl.isNotBlank() && iiweyUrlDraft.isBlank()) {
                                    iiweyUrlDraft = driver.defaultBaseUrl
                                }
                            },
                            label = { Text(driver.displayName, style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.fillMaxWidth().testTag("dashcam_driver_${driver.id.lowercase()}")
                        )
                    }
                }
                Text(selectedCamDriver.helperHint, style = MaterialTheme.typography.bodySmall, color = CockpitTextDim)

                if (selectedCamDriver == DashCamDriverType.GENERIC_HTTP_CUSTOM) {
                    OutlinedTextField(
                        value = customListPathDraft,
                        onValueChange = { customListPathDraft = it },
                        label = { Text("Custom Clip List Path (e.g. /DCIM/Movie/)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = customSnapPathDraft,
                            onValueChange = { customSnapPathDraft = it },
                            label = { Text("Snapshot Path") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = customDlPrefixDraft,
                            onValueChange = { customDlPrefixDraft = it },
                            label = { Text("Download Prefix") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                Text("Vehicle Telemetry / OBD2 Mode:", style = MaterialTheme.typography.labelSmall, color = CockpitTextSecondary)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    ObdProtocolProfile.entries.forEach { proto ->
                        FilterChip(
                            selected = selectedObdProtocol == proto,
                            onClick = { selectedObdProtocol = proto },
                            label = { Text(proto.displayName, style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.fillMaxWidth().testTag("obd_proto_${proto.id.lowercase()}")
                        )
                    }
                }

                Button(
                    onClick = {
                        viewModel.updateSettings { s ->
                            s.copy(
                                hardwareProfilePreset = HardwareProfilePreset.CUSTOM_USER_RIG.id,
                                profileVehicleName = vehicleNameDraft.trim().ifBlank { s.profileVehicleName },
                                profileSpeakerName = speakerNameDraft.trim().ifBlank { s.profileSpeakerName },
                                profileBatteryCapacityKwh = batteryKwhDraft.toDoubleOrNull() ?: s.profileBatteryCapacityKwh,
                                profileDashCamName = dashCamNameDraft.trim().ifBlank { selectedCamDriver.displayName },
                                dashCamDriverType = selectedCamDriver.id,
                                obdProtocolProfile = selectedObdProtocol.id,
                                customDashCamListPath = customListPathDraft.trim().ifBlank { "/DCIM/Movie/" },
                                customDashCamSnapshotPath = customSnapPathDraft.trim().ifBlank { "/snapshot.jpg" },
                                customDashCamDownloadPrefix = customDlPrefixDraft.trim().ifBlank { "/DCIM/Movie/" }
                            )
                        }
                        viewModel.postStatus("Saved Custom Hardware Profile (${vehicleNameDraft.trim().ifBlank { "Custom Rig" }} • ${selectedCamDriver.displayName}).")
                    },
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("save_custom_hw_profile_btn")
                ) {
                    Icon(Icons.Default.CheckCircle, contentDescription = "Save Hardware Profile", modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Save Custom Hardware Profile")
                }
            }
        }

        // 4. HARDWARE BRIDGES & LOCAL GAS STATION AUDIT CONFIGURATION
        item {
            CockpitCard {
                Text("Hardware Endpoints & Gas Comparison Ref", style = MaterialTheme.typography.titleMedium)

                OutlinedTextField(
                    value = gasStationDraft,
                    onValueChange = { gasStationDraft = it },
                    label = { Text("Local Gas Station Name & Address (Audit Citation)") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = gasPriceDraft,
                    onValueChange = { gasPriceDraft = it },
                    label = { Text("Local Regular 87 Gas Price ($/gal for Prius Compare)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = abrpTokenDraft,
                    onValueChange = { abrpTokenDraft = it },
                    label = { Text("ABRP Premium Generic OBD Token") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = esp32UrlDraft,
                    onValueChange = { esp32UrlDraft = it },
                    label = { Text("LILYGO ESP32-S3 Bridge Base URL") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = esp32TokenDraft,
                    onValueChange = { esp32TokenDraft = it },
                    label = { Text("ESP32-S3 Bridge Auth Token (X-OverBolt-Token)") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("esp32_auth_token_input")
                )
                OutlinedTextField(
                    value = iiweyUrlDraft,
                    onValueChange = { iiweyUrlDraft = it },
                    label = { Text("IIWEY N5 5GHz Wi-Fi Base URL") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = emailDraft,
                    onValueChange = { emailDraft = it },
                    label = { Text("96-Cell Diagnostic Alert Recipient Email") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                HorizontalDivider(color = HairlineSlateBorder)
                Text("MileAudit Pro Debouncing, Pub 463 & Route Verification", style = MaterialTheme.typography.labelLarge, color = BoltElectricCyan)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = gracePeriodDraft,
                        onValueChange = { gracePeriodDraft = it },
                        label = { Text("BT Grace (min)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("grace_period_min_input")
                    )
                    OutlinedTextField(
                        value = ocrMatchBufferDraft,
                        onValueChange = { ocrMatchBufferDraft = it },
                        label = { Text("OCR Match (min)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("ocr_match_buffer_input")
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "IRS Pub 463 Home Office Qualified",
                        style = MaterialTheme.typography.bodySmall,
                        color = CockpitTextPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = homeOfficeQualifiedDraft,
                        onCheckedChange = { homeOfficeQualifiedDraft = it },
                        modifier = Modifier.testTag("home_office_qualified_switch")
                    )
                }
                OutlinedTextField(
                    value = googleRoadsKeyDraft,
                    onValueChange = { googleRoadsKeyDraft = it },
                    label = { Text("Optional Google Maps Roads API Key (Opt-In)") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("google_roads_api_key_input")
                )

                Button(
                    onClick = {
                        viewModel.updateSettings { s ->
                            s.copy(
                                abrpUserToken = abrpTokenDraft.trim(),
                                esp32BridgeBaseUrl = esp32UrlDraft.trim().ifBlank { "http://192.168.1.180" },
                                esp32AuthToken = esp32TokenDraft.trim(),
                                iiweyDashCamBaseUrl = iiweyUrlDraft.trim().ifBlank { "http://192.168.1.254" },
                                diagnosticAlertEmail = emailDraft.trim(),
                                manualGasFallbackPrice = gasPriceDraft.toDoubleOrNull() ?: s.manualGasFallbackPrice,
                                manualGasStationName = gasStationDraft.trim().ifBlank { s.manualGasStationName },
                                gracePeriodMinutes = gracePeriodDraft.trim().toIntOrNull()?.coerceIn(0, 60) ?: s.gracePeriodMinutes,
                                ocrMatchBufferMinutes = ocrMatchBufferDraft.trim().toIntOrNull()?.coerceIn(5, 240) ?: s.ocrMatchBufferMinutes,
                                homeOfficeQualified = homeOfficeQualifiedDraft,
                                googleRoadsApiKey = googleRoadsKeyDraft.trim()
                            )
                        }
                        viewModel.postStatus("Saved hardware endpoints, ESP32 auth token & MileAudit Pro settings.")
                    },
                    modifier = Modifier.fillMaxWidth().testTag("save_vault_settings_btn")
                ) {
                    Icon(Icons.Default.Save, contentDescription = "Save Settings", modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Save Configuration")
                }
            }
        }

        // 4B. AMAZFIT BALANCE 2 (ZEPP OS) LOCAL LOOPBACK WATCH BRIDGE
        item {
            val lastSyncLabel = remember(lastWatchSyncMs) {
                if (lastWatchSyncMs > 0L) {
                    "Last watch sync: ${SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(lastWatchSyncMs))}"
                } else {
                    "Waiting for Amazfit Balance 2 Zepp App sync..."
                }
            }
            CockpitCard(borderColor = BoltElectricCyan.copy(alpha = 0.65f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Amazfit Balance 2 Watch Bridge", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = if (watchBridgeRunning) {
                                "ONLINE on http://127.0.0.1:${settings.watchBridgePort} (loopback only)"
                            } else {
                                "STOPPED — Enable to sync with Zepp OS OverBolt Wrist"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = if (watchBridgeRunning) RegenEmerald else CockpitTextDim
                        )
                    }
                    Switch(
                        checked = settings.watchBridgeEnabled,
                        onCheckedChange = { enabled ->
                            viewModel.updateSettings { it.copy(watchBridgeEnabled = enabled) }
                            viewModel.postStatus(
                                if (enabled) "Amazfit Balance 2 loopback bridge enabled on 127.0.0.1:${settings.watchBridgePort}."
                                else "Amazfit Balance 2 loopback bridge stopped."
                            )
                        },
                        modifier = Modifier.testTag("watch_bridge_enabled_switch")
                    )
                }
                Text(
                    text = "$lastSyncLabel • Binds strictly to 127.0.0.1 on this phone so the Zepp OS companion app can fetch live Bolt SoC, tag trips, and trigger ESP32 pre-heat with zero cloud servers.",
                    style = MaterialTheme.typography.bodySmall,
                    color = CockpitTextSecondary
                )
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = ElevatedGunmetal,
                    border = BorderStroke(
                        1.dp,
                        when {
                            watchStatus.isWatchUpdateAvailable -> ThermalAmber
                            viewModel.hasBundledWatchZpk -> RegenEmerald.copy(alpha = 0.6f)
                            else -> HairlineSlateBorder
                        }
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        val bundledLabel = watchStatus.bundledWatchVersionName?.let { name ->
                            val codePart = watchStatus.bundledWatchVersionCode?.let { " (code $it)" }.orEmpty()
                            "v$name$codePart"
                        } ?: "mode: preview"
                        Text(
                            text = if (viewModel.hasBundledWatchZpk) {
                                "Offline Watch Installer READY ($bundledLabel)"
                            } else {
                                "Offline Watch Installer (Bundle via GitHub Actions or npm run build:qr)"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = if (viewModel.hasBundledWatchZpk) RegenEmerald else ArbitrageGold
                        )
                        val connectedWatchLabel = watchStatus.connectedWatchVersionName?.let { name ->
                            val codePart = watchStatus.connectedWatchVersionCode?.let { " (code $it)" }.orEmpty()
                            "Balance 2 Connected: v$name$codePart"
                        } ?: "Balance 2 Connected Version: waiting for first watch sync"
                        Text(
                            text = connectedWatchLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (watchStatus.isWatchUpdateAvailable) ThermalAmber else CockpitTextSecondary
                        )
                        if (watchStatus.isWatchUpdateAvailable) {
                            Text(
                                text = "WATCH UPDATE AVAILABLE: Scan QR in Zepp App -> Developer Mode -> Scan QR to update Amazfit Balance 2 to $bundledLabel.",
                                style = MaterialTheme.typography.bodySmall,
                                color = ThermalAmber
                            )
                        }
                        Text(
                            text = "Zepp App QR URI: zpkd1://127.0.0.1:${settings.watchBridgePort}/OverBoltWrist-Balance2-zpk.zip",
                            style = MaterialTheme.typography.labelSmall,
                            color = BoltElectricCyan
                        )
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = watchBridgePortDraft,
                        onValueChange = { watchBridgePortDraft = it },
                        label = { Text("Loopback Port") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(0.9f).testTag("watch_bridge_port_input")
                    )
                    OutlinedTextField(
                        value = watchBridgeTokenDraft,
                        onValueChange = { watchBridgeTokenDraft = it },
                        label = { Text("Optional Watch Token") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.weight(1.5f).testTag("watch_bridge_token_input")
                    )
                }
                Button(
                    onClick = onOpenWatchSimulator,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = BoltElectricCyan,
                        contentColor = CarbonObsidian
                    ),
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("vault_open_watch_sim_btn")
                ) {
                    Icon(Icons.Default.Watch, contentDescription = "Launch Watch Simulator", modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Open Live Amazfit Balance 2 Simulator")
                }
                OutlinedButton(
                    onClick = {
                        val parsedPort = watchBridgePortDraft.trim().toIntOrNull()?.coerceIn(1024, 65535) ?: 8765
                        viewModel.updateSettings {
                            it.copy(
                                watchBridgePort = parsedPort,
                                watchBridgeToken = watchBridgeTokenDraft.trim()
                            )
                        }
                        viewModel.postStatus("Saved Amazfit Balance 2 Watch Bridge (127.0.0.1:$parsedPort).")
                    },
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("save_watch_bridge_btn")
                ) {
                    Icon(Icons.Default.Tune, contentDescription = "Save Watch Bridge", modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Save Watch Bridge Settings")
                }
            }
        }

        // 4B. UNIVERSAL SCHEMA v2.0.0 MASTER BUNDLE & MRE 902(14) CERTIFIED EVIDENCE PDF
        // (FLSA Pre-Shift Timewarp Audit, Watch Data Receipts & Overnight Vault now live at the bottom of Trips!)
        item {
            com.example.overbolt.ui.components.MasterBundleAndMrePdfCard(
                viewModel = viewModel
            )
        }

        // 5. OPEN-SOURCE LICENSE, PRIVACY & THIRD-PARTY ATTRIBUTIONS
        item {
            CockpitCard(borderColor = RegenEmerald.copy(alpha = 0.55f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("OverBolt OS Open Source", style = MaterialTheme.typography.titleMedium, color = RegenEmerald)
                        Text(
                            text = "v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE}) • Apache License 2.0",
                            style = MaterialTheme.typography.labelMedium,
                            color = BoltElectricCyan
                        )
                    }
                    Icon(Icons.Default.VerifiedUser, contentDescription = "Open Source License", tint = RegenEmerald)
                }
                Text(
                    text = "100% local-first Room SQLite & DataStore storage with zero developer cloud servers, zero ads, and zero tracking. Provided AS-IS without warranty; obey all local driving laws.",
                    style = MaterialTheme.typography.bodySmall,
                    color = CockpitTextSecondary
                )
                OutlinedButton(
                    onClick = { showOpenSourceLicensesDialog = true },
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("open_source_licenses_btn")
                ) {
                    Icon(Icons.Default.Gavel, contentDescription = "Open Source Licenses", modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("View Open-Source Licenses & Credits")
                }
            }
        }
    }

    if (showOpenSourceLicensesDialog) {
        AlertDialog(
            onDismissRequest = { showOpenSourceLicensesDialog = false },
            title = { Text("Open-Source Licenses & Credits") },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "OverBolt OS — Licensed under the Apache License, Version 2.0. Built for the 2021 Chevrolet Bolt EV hardware stack; forks and community adaptations are warmly welcomed.",
                        style = MaterialTheme.typography.bodySmall,
                        color = BoltElectricCyan
                    )
                    HorizontalDivider(color = HairlineSlateBorder)
                    val attributions = listOf(
                        "AndroidX Jetpack (Compose, Material 3, Room, DataStore, Navigation, Lifecycle)" to "Apache License 2.0",
                        "Kotlin Standard Library & kotlinx.coroutines" to "Apache License 2.0",
                        "Square OkHttp" to "Apache License 2.0",
                        "Open-Meteo Weather & Frost API" to "CC BY 4.0 (Non-commercial weather data attribution: open-meteo.com)",
                        "Google ML Kit Text Recognition (On-Device)" to "Google APIs Terms of Service (swappable via ReceiptOcrProvider for pure-FOSS F-Droid builds)",
                        "OverBolt OS Showcase, Handbook & Brand Artwork (docs/assets/)" to "CC0 1.0 Universal (Public Domain Dedication)",
                        "Space Grotesk Font" to "SIL Open Font License 1.1",
                        "Plus Jakarta Sans Font" to "SIL Open Font License 1.1",
                        "JetBrains Mono Font" to "SIL Open Font License 1.1"
                    )
                    attributions.forEach { (lib, lic) ->
                        Column {
                            Text(lib, style = MaterialTheme.typography.labelLarge)
                            Text(lic, style = MaterialTheme.typography.bodySmall, color = CockpitTextDim)
                        }
                    }
                    HorizontalDivider(color = HairlineSlateBorder)
                    Text(
                        text = "Trademark & Non-Affiliation Disclaimer: OverBolt OS is an independent open-source project and is not affiliated with, endorsed by, or sponsored by General Motors / Chevrolet, Toyota, Google / YouTube, OnePlus, Vgate, AAWireless, IIWEY, LILYGO, or Zepp / Amazfit. All product names are trademarks of their respective owners.",
                        style = MaterialTheme.typography.bodySmall,
                        color = CockpitTextSecondary
                    )
                    Text(
                        text = "Safety & Tax Disclaimer: OBD2 telemetry, ESP32 hardware triggers, and IRS Schedule C exports are provided AS-IS without warranty. Always drive safely and consult a qualified tax advisor.",
                        style = MaterialTheme.typography.bodySmall,
                        color = ArbitrageGold
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { showOpenSourceLicensesDialog = false },
                    modifier = Modifier.testTag("close_licenses_dialog_btn")
                ) {
                    Text("Close")
                }
            }
        )
    }
}
