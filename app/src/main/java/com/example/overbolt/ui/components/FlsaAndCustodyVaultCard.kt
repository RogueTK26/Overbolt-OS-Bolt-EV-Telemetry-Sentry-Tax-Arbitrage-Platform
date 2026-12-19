package com.example.overbolt.ui.components

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.overbolt.domain.OverBoltDriverSafetyAndCareEngine
import com.example.overbolt.ui.OverBoltViewModel
import com.example.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * =========================================================================================
 * FLSA PRE-SHIFT TIMEWARP AUDIT & PRIVATE OVERNIGHT CUSTODY VAULT (TRIPS SCREEN SECTION)
 * =========================================================================================
 *
 * Rendered at the bottom of the Trips screen (`TripsLedgerScreen.kt`) right alongside the
 * Watch Connectivity & Data Receipt block so daily commuting, workplace T0/T1/T2..T4 shift
 * audits, and overnight residence confirmations live together in one unified driver ledger.
 * Keeps all personal details strictly off GitHub by loading user wage rates from local DataStore
 * and private custody calendars from local JSON files via zero-permission Android SAF.
 */
@Composable
fun TripsTimewarpAndOvernightSection(
    viewModel: OverBoltViewModel,
    onOpenWatchSimulator: () -> Unit,
    modifier: Modifier = Modifier
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val shiftLogs by viewModel.shiftAuditLogs.collectAsStateWithLifecycle()
    val dist by viewModel.empiricalTimewarpDistribution.collectAsStateWithLifecycle()
    val custodyRecords by viewModel.custodyDayRecords.collectAsStateWithLifecycle()
    val custodySummaries by viewModel.custodyYearSummaries.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()

    val custodyJsonPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { viewModel.importPrivateCustodyJsonUri(it) }
    }
    val custodyTemplateSaver = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        uri?.let { viewModel.exportSampleCustodyTemplateUri(it) }
    }

    val firewallGates = remember(settings.timingFirewallChecklistJson) {
        OverBoltDriverSafetyAndCareEngine.parseTimingFirewallGates(settings.timingFirewallChecklistJson)
    }
    var newGateTitleDraft by remember { mutableStateOf("") }

    var siteDraft by remember(settings.workGeofenceSiteLabel) { mutableStateOf(settings.workGeofenceSiteLabel) }
    var baseRateDraft by remember(settings.flsaBaseHourlyRateUsd) {
        mutableStateOf(String.format(Locale.US, "%.2f", settings.flsaBaseHourlyRateUsd))
    }
    var diffRateDraft by remember(settings.flsaShiftDiffRateUsd) {
        mutableStateOf(String.format(Locale.US, "%.2f", settings.flsaShiftDiffRateUsd))
    }

    val todayIso = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }
    var manualDateDraft by remember { mutableStateOf(todayIso) }
    var manualCustodian by remember { mutableStateOf("PARENT_A") }
    var manualResidenceDraft by remember { mutableStateOf("PRIMARY_HOME") }
    var manualNotesDraft by remember { mutableStateOf("") }
    var hadSchoolFlag by remember { mutableStateOf(false) }
    var hadTherapyFlag by remember { mutableStateOf(false) }
    var hadMedicalFlag by remember { mutableStateOf(false) }

    Column(
        modifier = modifier.fillMaxWidth().testTag("trips_timewarp_overnight_section"),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. FLSA PRE-SHIFT TIMEWARP & CHARGEPOINT WAGE AUDIT VAULT
        CockpitCard(borderColor = ArbitrageGold.copy(alpha = 0.65f)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("FLSA Pre-Shift Timewarp Audit", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "${shiftLogs.size} Shifts (${dist.liveSampleCount} Live) • ${dist.totalUnpaidHoursAllShifts} hrs unpaid",
                        style = MaterialTheme.typography.labelMedium,
                        color = ArbitrageGold
                    )
                }
                Icon(Icons.Default.Schedule, contentDescription = "FLSA Shift Audit", tint = ArbitrageGold)
            }

            Surface(
                shape = MaterialTheme.shapes.small,
                color = ElevatedGunmetal,
                border = BorderStroke(1.dp, HairlineSlateBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Empirical Medians: Desk ${dist.medianDeskPrepSec}s • Cached PC ${dist.medianCachedBootSec}s • New Profile ${dist.medianNewProfileBootSec}s",
                        style = MaterialTheme.typography.labelSmall,
                        color = BoltElectricCyan
                    )
                    Text(
                        text = String.format(
                            Locale.US,
                            "Straight: $%.2f • 1.5x OT: $%.2f • 2x Liquidated (29 U.S.C. § 216(b)): $%.2f",
                            dist.totalFlsaStraightOwedUsd,
                            dist.totalFlsa15xOvertimeOwedUsd,
                            dist.totalFlsa2xLiquidatedOwedUsd
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = RegenEmerald
                    )
                }
            }

            OutlinedTextField(
                value = siteDraft,
                onValueChange = { siteDraft = it },
                label = { Text("Work Geofence Site Tag (Local Only)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("flsa_site_label_input")
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = baseRateDraft,
                    onValueChange = { baseRateDraft = it },
                    label = { Text("Base $/hr") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("flsa_base_rate_input")
                )
                OutlinedTextField(
                    value = diffRateDraft,
                    onValueChange = { diffRateDraft = it },
                    label = { Text("Shift Diff $/hr") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("flsa_diff_rate_input")
                )
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        viewModel.updateFlsaShiftConfig(
                            siteLabel = siteDraft,
                            baseRateUsd = baseRateDraft.toDoubleOrNull() ?: 25.0,
                            diffRateUsd = diffRateDraft.toDoubleOrNull() ?: 2.50
                        )
                    },
                    modifier = Modifier.weight(1f).height(48.dp).testTag("save_flsa_config_btn")
                ) {
                    Text("Save Rates")
                }
                Button(
                    onClick = onOpenWatchSimulator,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = BoltElectricCyan,
                        contentColor = CarbonObsidian
                    ),
                    modifier = Modifier.weight(1.1f).height(48.dp).testTag("flsa_open_watch_sim_btn")
                ) {
                    Icon(Icons.Default.Watch, contentDescription = "Open Watch Timewarp", modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Watch Audit", maxLines = 1)
                }
            }

            FilledTonalButton(
                onClick = { viewModel.backfillHistoricalShiftsFromChargeSessions() },
                enabled = !isBusy,
                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("flsa_backfill_chargepoint_btn")
            ) {
                Icon(Icons.Default.EvStation, contentDescription = "Backfill Shifts", modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Backfill Historical Shifts from Work ChargePoint")
            }

            if (shiftLogs.isNotEmpty()) {
                HorizontalDivider(color = HairlineSlateBorder)
                Text("Recent Shift Audits (${shiftLogs.size}):", style = MaterialTheme.typography.labelSmall, color = CockpitTextSecondary)
                shiftLogs.take(4).forEach { log ->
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
                                    text = "${log.shiftDate} • ${log.totalUnpaidSeconds}s (${log.pcProfileType ?: "CACHED"})" +
                                        if (log.isHistoricalBackfill == 1) " [BACKFILL]" else " [LIVE]",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = BoltElectricCyan
                                )
                                Text(
                                    text = String.format(
                                        Locale.US,
                                        "Desk %ds + Boot %ds • 1.5x $%.2f / 2x $%.2f",
                                        log.deskPrepSeconds,
                                        log.pcBootLoginSeconds,
                                        log.flsaOvertime15xOwedUsd,
                                        log.flsaLiquidated2xOwedUsd
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = CockpitTextDim
                                )
                            }
                            IconButton(
                                onClick = { viewModel.deleteShiftAudit(log) },
                                modifier = Modifier.size(48.dp).testTag("delete_shift_${log.sessionId}")
                            ) {
                                Icon(Icons.Default.DeleteOutline, contentDescription = "Delete Shift Audit", tint = CockpitTextDim)
                            }
                        }
                    }
                }
            }
        }

        // 2. GENERIC PRIVATE CUSTODY & OVERNIGHT EVIDENCE VAULT (LOCAL JSON IMPORT + GEOFENCE AUTO-STAMP)
        CockpitCard(borderColor = BoltElectricCyan.copy(alpha = 0.6f)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Private Custody & Overnight Vault", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "${custodyRecords.size} SHA-256 Verified Day(s) • 100% On-Device Only",
                        style = MaterialTheme.typography.labelMedium,
                        color = RegenEmerald
                    )
                }
                Icon(Icons.Default.VerifiedUser, contentDescription = "Custody Evidence Vault", tint = BoltElectricCyan)
            }

            Text(
                text = "Open-source privacy guarantee: zero personal names, addresses, or schedules are bundled in code. Import your private local JSON calendar, let Overnight Geofence Tags auto-stamp evening arrivals, or log verified daily entries directly into Room SQLite.",
                style = MaterialTheme.typography.bodySmall,
                color = CockpitTextSecondary
            )

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { custodyJsonPicker.launch(arrayOf("application/json", "text/plain", "*/*")) },
                    enabled = !isBusy,
                    modifier = Modifier.weight(1.2f).height(48.dp).testTag("import_private_custody_json_btn")
                ) {
                    Icon(Icons.Default.UploadFile, contentDescription = "Import Custody JSON", modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Import Private JSON", maxLines = 1)
                }
                OutlinedButton(
                    onClick = { custodyTemplateSaver.launch("OverBolt_PrivateCustody_Template.json") },
                    enabled = !isBusy,
                    modifier = Modifier.weight(0.9f).height(48.dp).testTag("export_custody_template_btn")
                ) {
                    Text("Template", maxLines = 1)
                }
            }

            if (custodySummaries.isNotEmpty()) {
                HorizontalDivider(color = HairlineSlateBorder)
                custodySummaries.take(3).forEach { yr ->
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = ElevatedGunmetal,
                        border = BorderStroke(1.dp, HairlineSlateBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                text = "${yr.year}: Primary ${yr.parentAOvernights} / ${yr.totalDaysLogged} overnights (${yr.parentAPercent}%)",
                                style = MaterialTheme.typography.labelLarge,
                                color = RegenEmerald
                            )
                            Text(
                                text = "Q1 ${yr.quarterlyBreakdown[1]?.first ?: 0} • Q2 ${yr.quarterlyBreakdown[2]?.first ?: 0} • Q3 ${yr.quarterlyBreakdown[3]?.first ?: 0} • Q4 ${yr.quarterlyBreakdown[4]?.first ?: 0}",
                                style = MaterialTheme.typography.labelSmall,
                                color = BoltElectricCyan
                            )
                            Text(
                                text = "School: ${yr.schoolTransportDays} • Therapy: ${yr.therapyDays} • Medical: ${yr.medicalDentalDays} • Enrichment: ${yr.enrichmentDays} • SHA-256: ${yr.verifiedHashCount}/${yr.totalDaysLogged}",
                                style = MaterialTheme.typography.labelSmall,
                                color = CockpitTextDim
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = HairlineSlateBorder)
            Text("Log Manual Verified Day Override", style = MaterialTheme.typography.labelMedium, color = CockpitTextPrimary)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = manualDateDraft,
                    onValueChange = { manualDateDraft = it },
                    label = { Text("YYYY-MM-DD") },
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("custody_manual_date_input")
                )
                OutlinedTextField(
                    value = manualResidenceDraft,
                    onValueChange = { manualResidenceDraft = it },
                    label = { Text("Residence Tag") },
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("custody_manual_residence_input")
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = manualCustodian == "PARENT_A",
                    onClick = { manualCustodian = "PARENT_A" },
                    label = { Text("Parent A") },
                    modifier = Modifier.weight(1f).testTag("custody_parent_a_chip")
                )
                FilterChip(
                    selected = manualCustodian == "PARENT_B",
                    onClick = { manualCustodian = "PARENT_B" },
                    label = { Text("Parent B") },
                    modifier = Modifier.weight(1f).testTag("custody_parent_b_chip")
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(
                    selected = hadSchoolFlag,
                    onClick = { hadSchoolFlag = !hadSchoolFlag },
                    label = { Text("School", style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier.weight(1f)
                )
                FilterChip(
                    selected = hadTherapyFlag,
                    onClick = { hadTherapyFlag = !hadTherapyFlag },
                    label = { Text("Therapy", style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier.weight(1f)
                )
                FilterChip(
                    selected = hadMedicalFlag,
                    onClick = { hadMedicalFlag = !hadMedicalFlag },
                    label = { Text("Medical", style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier.weight(1f)
                )
            }
            OutlinedTextField(
                value = manualNotesDraft,
                onValueChange = { manualNotesDraft = it },
                label = { Text("Evidence / Handoff Summary Note (Local Only)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("custody_manual_notes_input")
            )
            OutlinedButton(
                onClick = {
                    viewModel.saveManualCustodyDay(
                        dateIso = manualDateDraft,
                        overnightCustodian = manualCustodian,
                        residenceTag = manualResidenceDraft,
                        scheduleRegime = "MANUAL_ENTRY",
                        hadSchoolTransport = hadSchoolFlag,
                        hadTherapySession = hadTherapyFlag,
                        hadMedicalDental = hadMedicalFlag,
                        hadEnrichmentActivity = false,
                        summaryNotes = manualNotesDraft
                    )
                    manualNotesDraft = ""
                },
                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("save_manual_custody_day_btn")
            ) {
                Icon(Icons.Default.Check, contentDescription = "Save Custody Day", modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Save SHA-256 Verified Custody Day")
            }
        }

        // 3. GENERIC MULTI-GATE TIMING FIREWALL CHECKLIST (100% USER-CONFIGURABLE, ZERO PII)
        CockpitCard(borderColor = HairlineSlateBorder) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Multi-Gate Timing Firewall Checklist", style = MaterialTheme.typography.titleMedium)
                    val doneCount = firewallGates.count { it.completed }
                    Text(
                        text = "$doneCount of ${firewallGates.size} milestone gates cleared • Stored locally only",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (doneCount == firewallGates.size && firewallGates.isNotEmpty()) RegenEmerald else BoltElectricCyan
                    )
                }
                Icon(Icons.Default.Checklist, contentDescription = "Timing Firewall Checklist", tint = BoltElectricCyan)
            }

            firewallGates.forEach { gate ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = gate.completed,
                            onCheckedChange = { viewModel.toggleTimingFirewallGate(gate.id) },
                            modifier = Modifier.testTag("firewall_gate_cb_${gate.id}")
                        )
                        Text(
                            text = gate.title,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (gate.completed) RegenEmerald else CockpitTextPrimary
                        )
                    }
                    IconButton(
                        onClick = { viewModel.removeTimingFirewallGate(gate.id) },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Remove Gate", tint = CockpitTextDim)
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = newGateTitleDraft,
                    onValueChange = { newGateTitleDraft = it },
                    label = { Text("Add Private Milestone Gate") },
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("firewall_new_gate_input")
                )
                FilledTonalButton(
                    onClick = {
                        viewModel.addTimingFirewallGate(newGateTitleDraft)
                        newGateTitleDraft = ""
                    },
                    modifier = Modifier.height(52.dp).testTag("firewall_add_gate_btn")
                ) {
                    Text("Add")
                }
            }
        }
    }
}

/**
 * =========================================================================================
 * UNIVERSAL SCHEMA v2.0.0 MASTER BUNDLE & MRE 902(14) CERTIFIED PDF CARD (VAULT TAB)
 * =========================================================================================
 */
@Composable
fun MasterBundleAndMrePdfCard(
    viewModel: OverBoltViewModel,
    modifier: Modifier = Modifier
) {
    val dryRunReport by viewModel.dryRunImportReport.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()

    val masterBundleExporter = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        uri?.let { viewModel.exportMasterBundleV2Uri(it) }
    }
    val masterBundleDryRunPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { viewModel.dryRunValidateMasterBundleUri(it) }
    }
    val mre90214PdfSaver = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        uri?.let { viewModel.exportMre90214PdfUri(it) }
    }

    CockpitCard(
        borderColor = RegenEmerald.copy(alpha = 0.65f),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Schema v2.0.0 Master Bundle & MRE 902(14) PDF", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "SHA-256 signed full-vault export, safe dry-run import & self-authenticating court PDF",
                    style = MaterialTheme.typography.bodySmall,
                    color = CockpitTextSecondary
                )
            }
            Icon(Icons.Default.PictureAsPdf, contentDescription = "Certified Evidence PDF", tint = RegenEmerald)
        }

        Button(
            onClick = { mre90214PdfSaver.launch("OverBolt_MRE90214_Certified_Exhibit.pdf") },
            enabled = !isBusy,
            colors = ButtonDefaults.buttonColors(containerColor = RegenEmerald, contentColor = CarbonObsidian),
            modifier = Modifier.fillMaxWidth().height(50.dp).testTag("export_mre90214_pdf_btn")
        ) {
            Icon(Icons.Default.Verified, contentDescription = "Export Certified PDF", modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Export MRE 902(14) SHA-256 Evidence PDF")
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { masterBundleExporter.launch("OverBolt_MasterVault_v2.overbolt.json") },
                enabled = !isBusy,
                modifier = Modifier.weight(1f).height(48.dp).testTag("export_v2_bundle_btn")
            ) {
                Text("Export v2.0 JSON", maxLines = 1)
            }
            FilledTonalButton(
                onClick = { masterBundleDryRunPicker.launch(arrayOf("application/json", "text/plain", "*/*")) },
                enabled = !isBusy,
                modifier = Modifier.weight(1f).height(48.dp).testTag("dry_run_import_v2_btn")
            ) {
                Text("Dry-Run Import", maxLines = 1)
            }
        }

        dryRunReport?.let { rep ->
            Surface(
                shape = MaterialTheme.shapes.small,
                color = ElevatedGunmetal,
                border = BorderStroke(
                    1.dp,
                    if (rep.signatureStatus == "VERIFIED") RegenEmerald else ThermalAmber
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "DRY-RUN PREVIEW • Schema ${rep.schemaVersionDetected} • Signature: ${rep.signatureStatus}",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (rep.signatureStatus == "VERIFIED") RegenEmerald else ThermalAmber
                    )
                    Text(
                        text = "Ready to commit: ${rep.tripsReady} trips • ${rep.chargeSessionsReady} charges • ${rep.shiftAuditsReady} FLSA shifts • ${rep.custodyDaysReady} custody days • Baseline: ${if (rep.hasVehicleBaseline) "YES" else "NO"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = CockpitTextPrimary
                    )
                    rep.warnings.take(3).forEach { w ->
                        Text("Warning: $w", style = MaterialTheme.typography.labelSmall, color = ThermalAmber)
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { viewModel.commitPendingMasterBundleImport() },
                            enabled = rep.parsedBundle != null && !isBusy,
                            modifier = Modifier.weight(1f).height(48.dp).testTag("commit_v2_import_btn")
                        ) {
                            Text("Commit to Room")
                        }
                        OutlinedButton(
                            onClick = { viewModel.clearDryRunImportReport() },
                            modifier = Modifier.weight(0.7f).height(48.dp).testTag("cancel_v2_import_btn")
                        ) {
                            Text("Cancel")
                        }
                    }
                }
            }
        }
    }
}
