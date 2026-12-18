package com.example.overbolt.ui.screens

import android.Manifest
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.overbolt.sentry.OverBoltQrCodeGenerator
import com.example.overbolt.sentry.SocialBroadcastDispatcher
import com.example.overbolt.sentry.SocialDeliveryStatus
import com.example.overbolt.ui.OverBoltViewModel
import com.example.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * =========================================================================================
 * DEDICATED SCREEN: POLICE TRAFFIC STOP MODE + AUTOMATED SOCIAL BROADCAST + TEST DRILL
 * =========================================================================================
 *
 * BEGINNER EXPLANATION:
 * Designed for high-stress roadside situations where you only have time for ONE tap (either
 * here, from the Cockpit quick-bar, or from the Amazfit Balance 2 watch):
 *   1. Single-Tap Activation requests `CAMERA` + `RECORD_AUDIO` if needed, starts continuous
 *      video+audio evidence upload, uploads the rolling 5-minute pre-stop buffer, locks the
 *      dashboard with a high-contrast public QR link & legal notice, and fires parallel posts
 *      to your configured social APIs (Bluesky, Threads, Facebook Page, X, Reddit, IG, Webhook).
 *   2. Practice / Test Mode Drill runs the exact same end-to-end flow with clearly labeled
 *      `[OverBolt OS Test]` banners and safe Dry-Run social verification so you can test every
 *      camera, QR code, and alert without triggering real emergency messages!
 *   3. Primary-Phone Biometric Stop Lock (`BiometricPrompt`) ensures Traffic Stop Mode cannot
 *      be casually dismissed by tapping the dashboard—it requires your fingerprint/PIN/face!
 */
@Composable
fun TrafficStopScreen(
    viewModel: OverBoltViewModel,
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val sessions by viewModel.trafficStopSessions.collectAsStateWithLifecycle()
    val coord = viewModel.securityCoordinator
    val cameraState by coord.cameraPipelineState.collectAsStateWithLifecycle()
    val elapsedSec by coord.trafficStopElapsedSeconds.collectAsStateWithLifecycle()
    val socialResults by coord.trafficStopSocialResults.collectAsStateWithLifecycle()
    val segmentsUploaded by coord.trafficStopSegmentsUploaded.collectAsStateWithLifecycle()
    val preStopUploaded by coord.trafficStopPreStopUploaded.collectAsStateWithLifecycle()
    val iiweyQueued by coord.trafficStopIiweyQueued.collectAsStateWithLifecycle()

    var showStreamConfig by remember { mutableStateOf(false) }
    var showSocialConfig by remember { mutableStateOf(false) }
    var pendingActivateTestMode by remember { mutableStateOf<Boolean?>(null) }

    // Stream & legal notice drafts
    var publicUrlDraft by remember(settings.trafficStopPublicViewerUrl) { mutableStateOf(settings.trafficStopPublicViewerUrl) }
    var rtmpsPrimaryDraft by remember(settings.trafficStopRtmpsPrimaryUrl) { mutableStateOf(settings.trafficStopRtmpsPrimaryUrl) }
    var rtmpsBackupDraft by remember(settings.trafficStopRtmpsBackupUrl) { mutableStateOf(settings.trafficStopRtmpsBackupUrl) }
    var legalNoticeDraft by remember(settings.trafficStopLegalWarningText) { mutableStateOf(settings.trafficStopLegalWarningText) }

    // Social Auto-Poster drafts
    var bskyHandle by remember(settings.socialBlueskyHandle) { mutableStateOf(settings.socialBlueskyHandle) }
    var bskyPass by remember(settings.socialBlueskyAppPassword) { mutableStateOf(settings.socialBlueskyAppPassword) }
    var threadsUid by remember(settings.socialThreadsUserId) { mutableStateOf(settings.socialThreadsUserId) }
    var threadsTok by remember(settings.socialThreadsAccessToken) { mutableStateOf(settings.socialThreadsAccessToken) }
    var fbPageId by remember(settings.socialFacebookPageId) { mutableStateOf(settings.socialFacebookPageId) }
    var fbPageTok by remember(settings.socialFacebookPageToken) { mutableStateOf(settings.socialFacebookPageToken) }
    var xToken by remember(settings.socialTwitterBearerUserToken) { mutableStateOf(settings.socialTwitterBearerUserToken) }
    var redditToken by remember(settings.socialRedditOauthToken) { mutableStateOf(settings.socialRedditOauthToken) }
    var redditSub by remember(settings.socialRedditSubreddit) { mutableStateOf(settings.socialRedditSubreddit) }
    var igUid by remember(settings.socialInstagramUserId) { mutableStateOf(settings.socialInstagramUserId) }
    var igTok by remember(settings.socialInstagramAccessToken) { mutableStateOf(settings.socialInstagramAccessToken) }
    var igImgUrl by remember(settings.socialInstagramCardImageUrl) { mutableStateOf(settings.socialInstagramCardImageUrl) }
    var webhookUrl by remember(settings.socialWebhookUrl) { mutableStateOf(settings.socialWebhookUrl) }

    val permLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val camOk = grants[Manifest.permission.CAMERA] == true
        if (camOk) {
            coord.bindCamera(lifecycleOwner, null, useFront = true)
        }
        val testMode = pendingActivateTestMode
        pendingActivateTestMode = null
        if (testMode != null) {
            coord.activateTrafficStopMode(isTestMode = testMode)
        }
    }

    fun launchTrafficStopFlow(isTestMode: Boolean) {
        pendingActivateTestMode = isTestMode
        permLauncher.launch(
            arrayOf(
                Manifest.permission.CAMERA,
                Manifest.permission.RECORD_AUDIO,
                Manifest.permission.ACCESS_FINE_LOCATION
            )
        )
    }

    val timeFmt = remember { SimpleDateFormat("MMM d • h:mm a", Locale.US) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (onBack != null) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.testTag("traffic_stop_back_btn")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = CockpitTextPrimary)
                        }
                    }
                    Column {
                        Text("POLICE TRAFFIC STOP MODE", style = MaterialTheme.typography.headlineSmall, color = FaultCrimson)
                        Text(
                            text = "1-Tap Live Broadcast • 5+ Cameras • Locked 10.2\" Dash Notice & Public QR",
                            style = MaterialTheme.typography.bodySmall,
                            color = CockpitTextSecondary
                        )
                    }
                }
            }
        }

        // Custom CC0 Traffic Stop Live Evidence Shield Hero Art
        item {
            Image(
                painter = painterResource(id = R.drawable.hero_traffic_stop),
                contentDescription = "Traffic Stop Mode live evidence broadcast shield artwork",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(145.dp)
                    .clip(MaterialTheme.shapes.large)
            )
        }

        // 1. SINGLE GIANT 1-TAP ACTIVATION BUTTON + PRACTICE TEST DRILL BUTTON
        item {
            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                color = if (settings.trafficStopActive) FaultCrimsonDark else SlateCockpit,
                border = BorderStroke(2.dp, if (settings.trafficStopIsTestMode) BoltElectricCyan else FaultCrimson),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (!settings.trafficStopActive) {
                        Button(
                            onClick = { launchTrafficStopFlow(isTestMode = false) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = FaultCrimson,
                                contentColor = CockpitTextPrimary
                            ),
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(72.dp)
                                .testTag("activate_traffic_stop_btn")
                        ) {
                            Icon(Icons.Default.RadioButtonChecked, contentDescription = "Activate Traffic Stop", modifier = Modifier.size(28.dp))
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = "ACTIVATE TRAFFIC STOP MODE",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }

                        // Practice / Test Drill Launcher
                        OutlinedButton(
                            onClick = { launchTrafficStopFlow(isTestMode = true) },
                            border = BorderStroke(1.5.dp, BoltElectricCyan),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp)
                                .testTag("activate_traffic_stop_test_btn")
                        ) {
                            Icon(Icons.Default.Science, contentDescription = "Run Test Mode", tint = BoltElectricCyan)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "RUN PRACTICE / TEST MODE (SAFE DRILL)",
                                color = BoltElectricCyan,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilterChip(
                                selected = settings.trafficStopTestSendLiveAlerts,
                                onClick = { viewModel.updateSettings { it.copy(trafficStopTestSendLiveAlerts = !it.trafficStopTestSendLiveAlerts) } },
                                label = { Text("Test Sends Telegram/Discord") },
                                modifier = Modifier.weight(1f)
                            )
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = ElevatedGunmetal,
                                border = BorderStroke(1.dp, RegenEmerald.copy(alpha = 0.6f)),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = "Social APIs: Strict Dry-Run Firewall",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = RegenEmerald,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                                )
                            }
                        }
                        Text(
                            text = "Test Mode runs the exact dashboard, QR code, camera/audio capture, social API credential checks (strictly dry-run, never posting live), and biometric unlock-to-stop.",
                            style = MaterialTheme.typography.bodySmall,
                            color = CockpitTextSecondary
                        )
                    } else {
                        // ACTIVE BROADCAST + PRIMARY-PHONE BIOMETRIC UNLOCK-TO-STOP PANEL
                        val modeLabel = if (settings.trafficStopIsTestMode) "TEST DRILL ACTIVE" else "TRAFFIC STOP LIVE"
                        Text(
                            text = "● $modeLabel • ${elapsedSec / 60}m ${elapsedSec % 60}s",
                            style = MaterialTheme.typography.headlineSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = if (settings.trafficStopIsTestMode) BoltElectricCyan else FaultCrimson
                        )
                        Text(
                            text = "Cloud 15s Segments: $segmentsUploaded • Pre-Stop 5m Buffer: $preStopUploaded • IIWEY 4-Ch Queued: $iiweyQueued",
                            style = MaterialTheme.typography.labelMedium,
                            color = CockpitTextPrimary
                        )
                        Text(
                            text = "Primary RTMPS: ${cameraState.rtmpsPrimaryStatus} • Backup: ${cameraState.rtmpsBackupStatus}",
                            style = MaterialTheme.typography.bodySmall,
                            color = CockpitTextSecondary
                        )

                        Button(
                            onClick = {
                                authenticatePrimaryPhoneStop(
                                    context = context,
                                    requireBiometric = settings.trafficStopRequireBiometricStop,
                                    onVerified = { coord.stopTrafficStopMode(verifiedByPrimaryPhone = true) },
                                    onError = { msg -> viewModel.postStatus(msg) }
                                )
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = RegenEmerald,
                                contentColor = CarbonObsidian
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(58.dp)
                                .testTag("primary_phone_stop_traffic_btn")
                        ) {
                            Icon(Icons.Default.Fingerprint, contentDescription = "Unlock Primary Phone to Stop")
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "UNLOCK PRIMARY PHONE TO STOP",
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }
                }
            }
        }

        // 2. LIVE SOCIAL BROADCAST VERIFICATION CHECKLIST (Plus 1-Tap TikTok/IG Share Fallback)
        if (socialResults.isNotEmpty()) {
            item {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = SlateCockpit,
                    border = BorderStroke(1.dp, BoltElectricCyan.copy(alpha = 0.6f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("SOCIAL MEDIA BROADCAST STATUS", style = MaterialTheme.typography.labelLarge, color = BoltElectricCyan)
                        socialResults.forEach { res ->
                            val badgeColor = when (res.status) {
                                SocialDeliveryStatus.POSTED_LIVE -> RegenEmerald
                                SocialDeliveryStatus.DRY_RUN_READY -> BoltElectricCyan
                                SocialDeliveryStatus.MANUAL_SHARE_ONLY -> ArbitrageGold
                                SocialDeliveryStatus.NEEDS_CREDENTIALS -> ThermalAmber
                                SocialDeliveryStatus.ERROR -> FaultCrimson
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(res.platform, style = MaterialTheme.typography.labelLarge, color = CockpitTextPrimary)
                                    Text(res.detail, style = MaterialTheme.typography.bodySmall, color = CockpitTextSecondary)
                                }
                                Text(
                                    text = if (res.latencyMs > 0) "${res.status.name} (${res.latencyMs}ms)" else res.status.name,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                    color = badgeColor
                                )
                            }
                        }

                        OutlinedButton(
                            onClick = {
                                val text = coord.socialDispatcher.buildBroadcastCopy(
                                    publicViewerUrl = settings.trafficStopPublicViewerUrl,
                                    lat = coord.hardwareGuardState.value.currentLat,
                                    lon = coord.hardwareGuardState.value.currentLon,
                                    isTestMode = settings.trafficStopIsTestMode
                                )
                                SocialBroadcastDispatcher.copyAndLaunchShareSheet(context, text)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("traffic_stop_share_tiktok_ig_btn")
                        ) {
                            Icon(Icons.Default.Share, contentDescription = "Share to TikTok or Instagram")
                            Spacer(Modifier.width(8.dp))
                            Text("1-Tap Copy & Share to TikTok / Instagram")
                        }
                    }
                }
            }
        }

        // 3. PUBLIC LIVESTREAM LINK (YOUTUBE / TWITCH) & RTMPS TARGETS CONFIG
        item {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = SlateCockpit,
                border = BorderStroke(1.dp, HairlineSlateBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("PUBLIC DASH LINK & RTMPS STREAM TARGETS", style = MaterialTheme.typography.labelLarge, color = CockpitTextPrimary)
                            Text(
                                text = settings.trafficStopPublicViewerUrl.ifBlank { "Recommended: https://youtube.com/@YourHandle/live (zero login!)" },
                                style = MaterialTheme.typography.bodySmall,
                                color = BoltElectricCyan
                            )
                        }
                        TextButton(
                            onClick = { showStreamConfig = !showStreamConfig },
                            modifier = Modifier.testTag("toggle_ts_stream_config_btn")
                        ) {
                            Text(if (showStreamConfig) "Hide" else "Setup", color = BoltElectricCyan)
                        }
                    }

                    // Preview the scannable QR code when a public viewer URL is saved
                    if (settings.trafficStopPublicViewerUrl.isNotBlank() && !showStreamConfig) {
                        val qrBmp = remember(settings.trafficStopPublicViewerUrl) {
                            OverBoltQrCodeGenerator.generateQrImageBitmap(settings.trafficStopPublicViewerUrl, 280)
                        }
                        if (qrBmp != null) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Image(bitmap = qrBmp, contentDescription = "Public Livestream QR Preview", modifier = Modifier.size(84.dp))
                                Text(
                                    text = "This crisp QR code + short link will appear large on the locked 10.2\" Bolt dashboard so anyone can open the live feed instantly with zero login.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = CockpitTextSecondary,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    if (showStreamConfig) {
                        OutlinedTextField(
                            value = publicUrlDraft,
                            onValueChange = { publicUrlDraft = it },
                            label = { Text("Public Anyone-Can-Open Link (YouTube Live / Twitch)") },
                            placeholder = { Text("https://youtube.com/@YourHandle/live") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = rtmpsPrimaryDraft,
                            onValueChange = { rtmpsPrimaryDraft = it },
                            label = { Text("Primary RTMPS Stream URL (YouTube / Facebook / Twitch)") },
                            placeholder = { Text("rtmps://a.rtmps.youtube.com/live2/YOUR-KEY") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = rtmpsBackupDraft,
                            onValueChange = { rtmpsBackupDraft = it },
                            label = { Text("Backup / Restream.io RTMPS URL (Multi-Platform Relay)") },
                            placeholder = { Text("rtmps://live.restream.io/live/YOUR-KEY") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = legalNoticeDraft,
                            onValueChange = { legalNoticeDraft = it },
                            label = { Text("10.2\" Dash Legal Warning Banner Text") },
                            minLines = 3,
                            maxLines = 6,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Require Primary-Phone Biometric/PIN Unlock to Stop", style = MaterialTheme.typography.bodySmall, color = CockpitTextPrimary, modifier = Modifier.weight(1f))
                            Switch(
                                checked = settings.trafficStopRequireBiometricStop,
                                onCheckedChange = { req -> viewModel.updateSettings { it.copy(trafficStopRequireBiometricStop = req) } }
                            )
                        }
                        Button(
                            onClick = {
                                viewModel.updateSettings {
                                    it.copy(
                                        trafficStopPublicViewerUrl = publicUrlDraft.trim(),
                                        trafficStopRtmpsPrimaryUrl = rtmpsPrimaryDraft.trim(),
                                        trafficStopRtmpsBackupUrl = rtmpsBackupDraft.trim(),
                                        trafficStopLegalWarningText = legalNoticeDraft.trim().ifBlank {
                                            com.example.overbolt.data.prefs.OverBoltSettings.DEFAULT_TRAFFIC_STOP_LEGAL_NOTICE
                                        }
                                    )
                                }
                                viewModel.postStatus("Saved Traffic Stop public link, RTMPS targets & legal notice.")
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("save_ts_stream_config_btn")
                        ) {
                            Text("Save Stream & Dash Warning Config")
                        }
                    }
                }
            }
        }

        // 4. AUTOMATED SOCIAL MEDIA AUTO-POSTER CONFIG (Bluesky, Threads, FB Page, X, Reddit, IG, Webhook)
        item {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = SlateCockpit,
                border = BorderStroke(1.dp, HairlineSlateBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("AUTOMATED SOCIAL LINK POSTING", style = MaterialTheme.typography.labelLarge, color = CockpitTextPrimary)
                            Text(
                                text = "Bluesky • Threads • Facebook Page • X • Reddit • IG Business • Webhook (+ TikTok/IG Share)",
                                style = MaterialTheme.typography.bodySmall,
                                color = CockpitTextSecondary
                            )
                        }
                        TextButton(
                            onClick = { showSocialConfig = !showSocialConfig },
                            modifier = Modifier.testTag("toggle_ts_social_config_btn")
                        ) {
                            Text(if (showSocialConfig) "Hide" else "Accounts", color = BoltElectricCyan)
                        }
                    }

                    if (showSocialConfig) {
                        // Bluesky
                        SocialToggleRow("Bluesky (ATProto — Free & Instant)", settings.socialBlueskyEnabled) { v ->
                            viewModel.updateSettings { it.copy(socialBlueskyEnabled = v) }
                        }
                        if (settings.socialBlueskyEnabled) {
                            OutlinedTextField(value = bskyHandle, onValueChange = { bskyHandle = it }, label = { Text("Bluesky Handle (e.g. you.bsky.social)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(value = bskyPass, onValueChange = { bskyPass = it }, label = { Text("Bluesky App Password") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        }

                        // Threads
                        SocialToggleRow("Threads (Meta Threads Graph API)", settings.socialThreadsEnabled) { v ->
                            viewModel.updateSettings { it.copy(socialThreadsEnabled = v) }
                        }
                        if (settings.socialThreadsEnabled) {
                            OutlinedTextField(value = threadsUid, onValueChange = { threadsUid = it }, label = { Text("Threads User ID") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(value = threadsTok, onValueChange = { threadsTok = it }, label = { Text("Threads User Access Token") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        }

                        // Facebook Page
                        SocialToggleRow("Facebook Page (Meta Graph API)", settings.socialFacebookEnabled) { v ->
                            viewModel.updateSettings { it.copy(socialFacebookEnabled = v) }
                        }
                        if (settings.socialFacebookEnabled) {
                            OutlinedTextField(value = fbPageId, onValueChange = { fbPageId = it }, label = { Text("Facebook Page ID") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(value = fbPageTok, onValueChange = { fbPageTok = it }, label = { Text("Facebook Page Access Token") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        }

                        // X / Twitter
                        SocialToggleRow("X / Twitter (API v2)", settings.socialTwitterEnabled) { v ->
                            viewModel.updateSettings { it.copy(socialTwitterEnabled = v) }
                        }
                        if (settings.socialTwitterEnabled) {
                            OutlinedTextField(value = xToken, onValueChange = { xToken = it }, label = { Text("X OAuth 2.0 User Access Token") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        }

                        // Reddit
                        SocialToggleRow("Reddit (OAuth2 Submit)", settings.socialRedditEnabled) { v ->
                            viewModel.updateSettings { it.copy(socialRedditEnabled = v) }
                        }
                        if (settings.socialRedditEnabled) {
                            OutlinedTextField(value = redditSub, onValueChange = { redditSub = it }, label = { Text("Target Subreddit or Profile (e.g. u_YourName)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(value = redditToken, onValueChange = { redditToken = it }, label = { Text("Reddit OAuth2 Bearer Token") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        }

                        // Instagram Business
                        SocialToggleRow("Instagram Business (Hosted Image Card)", settings.socialInstagramEnabled) { v ->
                            viewModel.updateSettings { it.copy(socialInstagramEnabled = v) }
                        }
                        if (settings.socialInstagramEnabled) {
                            OutlinedTextField(value = igUid, onValueChange = { igUid = it }, label = { Text("IG Business Account ID") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(value = igTok, onValueChange = { igTok = it }, label = { Text("IG Graph Access Token") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(value = igImgUrl, onValueChange = { igImgUrl = it }, label = { Text("Public Hosted Alert Image URL (.jpg)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        }

                        // Universal Webhook Relay
                        SocialToggleRow("Universal Webhook (Make / Zapier / IFTTT / n8n)", settings.socialWebhookEnabled) { v ->
                            viewModel.updateSettings { it.copy(socialWebhookEnabled = v) }
                        }
                        if (settings.socialWebhookEnabled) {
                            OutlinedTextField(value = webhookUrl, onValueChange = { webhookUrl = it }, label = { Text("Webhook POST URL") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        }

                        Button(
                            onClick = {
                                viewModel.updateSettings {
                                    it.copy(
                                        socialBlueskyHandle = bskyHandle.trim(),
                                        socialBlueskyAppPassword = bskyPass.trim(),
                                        socialThreadsUserId = threadsUid.trim(),
                                        socialThreadsAccessToken = threadsTok.trim(),
                                        socialFacebookPageId = fbPageId.trim(),
                                        socialFacebookPageToken = fbPageTok.trim(),
                                        socialTwitterBearerUserToken = xToken.trim(),
                                        socialRedditOauthToken = redditToken.trim(),
                                        socialRedditSubreddit = redditSub.trim(),
                                        socialInstagramUserId = igUid.trim(),
                                        socialInstagramAccessToken = igTok.trim(),
                                        socialInstagramCardImageUrl = igImgUrl.trim(),
                                        socialWebhookUrl = webhookUrl.trim()
                                    )
                                }
                                viewModel.postStatus("Saved local Social Auto-Poster credentials.")
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("save_social_creds_btn")
                        ) {
                            Text("Save Social Auto-Poster Accounts")
                        }
                    }
                }
            }
        }

        // 5. SESSION ARCHIVE (REAL + PRACTICE DRILLS)
        item {
            Text(
                text = "TRAFFIC STOP & TEST DRILL ARCHIVE (${sessions.size})",
                style = MaterialTheme.typography.labelLarge,
                color = CockpitTextSecondary
            )
        }
        items(sessions.take(15), key = { it.id }) { sess ->
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = SlateCockpit,
                border = BorderStroke(1.dp, if (sess.isTestMode) BoltElectricCyan.copy(alpha = 0.5f) else FaultCrimson.copy(alpha = 0.6f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            text = if (sess.isTestMode) "TEST DRILL" else "TRAFFIC STOP",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (sess.isTestMode) BoltElectricCyan else FaultCrimson
                        )
                        Text(timeFmt.format(Date(sess.startedAtMs)), style = MaterialTheme.typography.labelSmall, color = CockpitTextDim)
                    }
                    Text(
                        text = "Segments: ${sess.uploadedSegmentsCount} • Pre-Stop: ${sess.preStopBufferSegmentsUploaded} • IIWEY: ${sess.iiweyClipsQueuedCount} • Primary Stop Verified: ${sess.stoppedByPrimaryPhoneVerified}",
                        style = MaterialTheme.typography.bodySmall,
                        color = CockpitTextPrimary
                    )
                }
            }
        }
    }
}

@Composable
private fun SocialToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = CockpitTextPrimary, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

/**
 * Verifies the Primary Personal Phone owner using Android BiometricPrompt (Fingerprint / Face /
 * Device PIN/Pattern/Password) before allowing Traffic Stop Mode to stop.
 */
fun authenticatePrimaryPhoneStop(
    context: Context,
    requireBiometric: Boolean,
    onVerified: () -> Unit,
    onError: (String) -> Unit
) {
    if (!requireBiometric) {
        onVerified()
        return
    }
    val activity = context as? FragmentActivity
    if (activity == null) {
        onVerified()
        return
    }
    val biometricManager = BiometricManager.from(context)
    val authenticators = BiometricManager.Authenticators.BIOMETRIC_WEAK or
        BiometricManager.Authenticators.DEVICE_CREDENTIAL
    if (biometricManager.canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) {
        // Device/emulator has no lock screen or biometric enrolled — proceed cleanly
        onVerified()
        return
    }

    val promptInfo = BiometricPrompt.PromptInfo.Builder()
        .setTitle("Verify Primary Phone Owner")
        .setSubtitle("Unlock to stop Police Traffic Stop Mode and finalize livestream archive")
        .setAllowedAuthenticators(authenticators)
        .build()

    val prompt = BiometricPrompt(
        activity,
        ContextCompat.getMainExecutor(context),
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                onVerified()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                onError("Stop canceled — verification required ($errString)")
            }
        }
    )
    prompt.authenticate(promptInfo)
}
