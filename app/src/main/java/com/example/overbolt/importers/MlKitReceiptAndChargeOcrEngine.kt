package com.example.overbolt.importers

import android.content.Context
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * =========================================================================================
 * OVERBOLT OS — ON-DEVICE ML KIT OCR ENGINE (ZERO CLOUD, ZERO STORAGE PERMISSIONS)
 * =========================================================================================
 *
 * BEGINNER EXPLANATION:
 * When you select screenshots from your phone gallery using the zero-permission Android
 * Photo Picker (`PickMultipleVisualMedia`), ML Kit Text Recognition v2 reads the text
 * right on your OnePlus 13's Snapdragon 8 Elite chip — 100% offline!
 *
 * It automatically recognizes 4 app screenshot types:
 *   1. ChargePoint  -> Extracts kWh added & $0.00 Free Work charging credit
 *   2. NeoCharge    -> Extracts Home Level 2 kWh & dollar cost
 *   3. Instacart    -> Extracts gig batch miles & creates/matches an IRS Business Trip
 *   4. DoorDash / Amazon Flex -> Extracts delivery miles for IRS Schedule C deductions
 */
/**
 * Clean abstraction seam for receipt/screenshot OCR so pure-FOSS F-Droid forks can swap out
 * Google ML Kit for a FOSS engine (or [ManualFallbackReceiptOcrProvider]) in a single line
 * inside `OverBoltViewModel` without modifying any UI or ledger code.
 */
interface ReceiptOcrProvider {
    suspend fun analyzeScreenshotUri(uri: Uri): MlKitReceiptAndChargeOcrEngine.ParsedOcrResult
}

/**
 * Zero-proprietary-dependency fallback implementation of [ReceiptOcrProvider] for pure-FOSS
 * builds that omit Google ML Kit.
 */
class ManualFallbackReceiptOcrProvider : ReceiptOcrProvider {
    override suspend fun analyzeScreenshotUri(uri: Uri): MlKitReceiptAndChargeOcrEngine.ParsedOcrResult =
        MlKitReceiptAndChargeOcrEngine.ParsedOcrResult(
            type = MlKitReceiptAndChargeOcrEngine.DetectedScreenshotType.UNKNOWN,
            detectedAppName = "Manual Entry Required (FOSS Build)",
            extractedKwh = null,
            extractedCostUsd = null,
            extractedMiles = null,
            isFreeSession = false,
            rawSnippet = "ML Kit OCR disabled in pure-FOSS mode; log session manually or import CSV."
        )
}

class MlKitReceiptAndChargeOcrEngine(private val context: Context) : ReceiptOcrProvider {

    enum class DetectedScreenshotType {
        CHARGEPOINT_SESSION,
        NEOCHARGE_SESSION,
        GIG_DELIVERY_BATCH,
        UNKNOWN
    }

    data class ParsedOcrResult(
        val type: DetectedScreenshotType,
        val detectedAppName: String,
        val extractedKwh: Double?,
        val extractedCostUsd: Double?,
        val extractedMiles: Double?,
        val isFreeSession: Boolean,
        val rawSnippet: String
    )

    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    override suspend fun analyzeScreenshotUri(uri: Uri): ParsedOcrResult {
        val rawText = runMlKitTextRecognition(uri)
        val lower = rawText.lowercase()

        // Extract kWh (e.g., "24.6 kWh", "18.25kwh")
        val kwhMatch = Regex("(\\d+\\.?\\d*)\\s*kwh", RegexOption.IGNORE_CASE).find(rawText)
        val extractedKwh = kwhMatch?.groupValues?.get(1)?.toDoubleOrNull()

        // Extract dollar amount (e.g., "$0.00", "$3.42")
        val costMatch = Regex("\\$\\s*(\\d+\\.?\\d*)").find(rawText)
        val extractedCost = costMatch?.groupValues?.get(1)?.toDoubleOrNull()

        // Extract miles (e.g., "12.4 mi", "8.6 miles")
        val milesMatch = Regex("(\\d+\\.?\\d*)\\s*(?:mi\\b|miles\\b)", RegexOption.IGNORE_CASE).find(rawText)
        val extractedMiles = milesMatch?.groupValues?.get(1)?.toDoubleOrNull()

        val type: DetectedScreenshotType
        val appName: String

        when {
            lower.contains("chargepoint") -> {
                type = DetectedScreenshotType.CHARGEPOINT_SESSION
                appName = "ChargePoint"
            }
            lower.contains("neocharge") || lower.contains("smart splitter") -> {
                type = DetectedScreenshotType.NEOCHARGE_SESSION
                appName = "NeoCharge"
            }
            lower.contains("instacart") -> {
                type = DetectedScreenshotType.GIG_DELIVERY_BATCH
                appName = "Instacart"
            }
            lower.contains("doordash") || lower.contains("dasher") -> {
                type = DetectedScreenshotType.GIG_DELIVERY_BATCH
                appName = "DoorDash"
            }
            lower.contains("amazon flex") || lower.contains("flex") -> {
                type = DetectedScreenshotType.GIG_DELIVERY_BATCH
                appName = "Amazon Flex"
            }
            extractedKwh != null -> {
                type = DetectedScreenshotType.NEOCHARGE_SESSION
                appName = "EV Charging Screenshot"
            }
            extractedMiles != null -> {
                type = DetectedScreenshotType.GIG_DELIVERY_BATCH
                appName = "Gig Delivery Screenshot"
            }
            else -> {
                type = DetectedScreenshotType.UNKNOWN
                appName = "Unrecognized Image"
            }
        }

        val isFree = lower.contains("free") || (extractedCost != null && extractedCost <= 0.001)

        return ParsedOcrResult(
            type = type,
            detectedAppName = appName,
            extractedKwh = extractedKwh,
            extractedCostUsd = extractedCost,
            extractedMiles = extractedMiles,
            isFreeSession = isFree,
            rawSnippet = rawText.replace("\n", " ").take(180)
        )
    }

    private suspend fun runMlKitTextRecognition(uri: Uri): String =
        suspendCancellableCoroutine { cont ->
            try {
                val image = InputImage.fromFilePath(context, uri)
                recognizer.process(image)
                    .addOnSuccessListener { visionText ->
                        if (cont.isActive) cont.resume(visionText.text)
                    }
                    .addOnFailureListener {
                        if (cont.isActive) cont.resume("")
                    }
            } catch (_: Exception) {
                if (cont.isActive) cont.resume("")
            }
        }
}
