package com.example.overbolt.diagnostics

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.FileProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * =========================================================================================
 * OVERBOLT OS — ALWAYS-ON FLIGHT RECORDER & DEBUG DIAGNOSTIC LOGGER
 * =========================================================================================
 *
 * BEGINNER EXPLANATION OF HOW THIS HELPS YOU DEBUG YOUR REAL CAR HARDWARE:
 * Whenever you press a button, scan for your Vgate iCar Pro 2S, send an OBD2 command to your
 * 2021 Chevrolet Bolt EV, open YouTube, or test Android Auto, OverBolt OS records a timestamped
 * entry both in memory (for instant on-screen viewing) AND in a persistent plain-text file
 * (`OverBolt_Debug_Log.txt`) inside the app's private files folder.
 *
 * With ONE TAP ("Share Debug Log"), Android's Share Sheet attaches that exact `.txt` file so
 * you can upload or paste it straight into chat and compare what the app *thought* happened
 * against what you saw in your car!
 *
 * PRIVACY & STORAGE SAFETY:
 *   - Automatically caps the log file at ~1.5 MB (trims oldest lines when exceeded) so it never
 *     eats up storage on your OnePlus 13.
 *   - Never logs passwords, OAuth tokens, or personal credentials.
 */
object OverBoltDebugLogger {

    private const val LOG_FILE_NAME = "OverBolt_Debug_Log.txt"
    private const val MAX_IN_MEMORY_LINES = 600
    private const val MAX_FILE_BYTES = 1_500_000L

    private val lock = Any()
    private val timeFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)

    private var appContext: Context? = null
    private var logFile: File? = null

    private val _recentLines = MutableStateFlow<List<String>>(emptyList())
    val recentLines: StateFlow<List<String>> = _recentLines.asStateFlow()

    /**
     * Initializes the persistent log file on app startup and loads any prior session lines
     * so crashes or restarts never erase what just happened in your car!
     */
    fun init(context: Context) {
        synchronized(lock) {
            if (appContext != null) return
            val ctx = context.applicationContext
            appContext = ctx
            val dir = File(ctx.filesDir, "diagnostics").apply { mkdirs() }
            val file = File(dir, LOG_FILE_NAME)
            logFile = file

            // Load tail of existing log file so previous car tests stay visible
            if (file.exists()) {
                runCatching {
                    val existing = file.readLines().takeLast(MAX_IN_MEMORY_LINES)
                    _recentLines.value = existing
                }
            }
            log(
                category = "SESSION",
                action = "APP_START",
                outcome = "OverBolt OS started on ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE}, API ${Build.VERSION.SDK_INT})"
            )
        }
    }

    private val redactionRules: List<Pair<Regex, String>> = listOf(
        // Telegram bot tokens inside URLs or strings (bot123456:ABC-DEF...)
        Regex("""bot\d{5,}:[A-Za-z0-9_-]{12,}""", RegexOption.IGNORE_CASE) to "bot[REDACTED]",
        // Discord / Slack webhook URLs
        Regex("""https?://(discord(?:app)?\.com/api/webhooks|hooks\.slack\.com/services)/[^\s"']+""", RegexOption.IGNORE_CASE) to "[REDACTED_WEBHOOK_URL]",
        // Bearer / OverBolt token headers
        Regex("""(Authorization|X-OverBolt-Token|X-OverBolt-Watch-Token)\s*[:=]\s*[^\s,;]+""", RegexOption.IGNORE_CASE) to "$1=[REDACTED]",
        Regex("""Bearer\s+[A-Za-z0-9._~+/=-]{8,}""", RegexOption.IGNORE_CASE) to "Bearer [REDACTED]",
        // Query parameters or key=value pairs for sensitive keys
        Regex("""\b(token|password|app_password|access_token|secret|api_key|webhookUrl)\s*[:=]\s*[^\s&"']+""", RegexOption.IGNORE_CASE) to "$1=[REDACTED]",
        // Personal email addresses
        Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}""") to "[REDACTED_EMAIL]"
    )

    internal fun sanitizeSensitiveData(raw: String): String {
        var scrubbed = raw.replace("\r", "\\r").replace("\n", "\\n").trim()
        for ((pattern, replacement) in redactionRules) {
            scrubbed = pattern.replace(scrubbed, replacement)
        }
        return scrubbed
    }

    /**
     * Appends one structured diagnostic line:
     *   `2026-12-14 11:30:15.120 [OBD_RX] PID 228334 -> raw="628334A4>" | outcome=Displayed SoC 64.3%`
     */
    fun log(category: String, action: String, outcome: String) {
        val ts = synchronized(lock) { timeFormat.format(Date()) }
        val cleanAction = sanitizeSensitiveData(action)
        val cleanOutcome = sanitizeSensitiveData(outcome)
        val line = "$ts [${category.uppercase()}] $cleanAction -> $cleanOutcome"

        synchronized(lock) {
            val updated = (_recentLines.value + line).takeLast(MAX_IN_MEMORY_LINES)
            _recentLines.value = updated

            val file = logFile ?: return
            runCatching {
                if (file.exists() && file.length() > MAX_FILE_BYTES) {
                    // Keep the newest half of lines when the log file reaches 1.5 MB
                    val keep = file.readLines().takeLast(2000)
                    file.writeText(keep.joinToString("\n") + "\n")
                }
                file.appendText(line + "\n")
            }
        }
    }

    /** Shortcut for logging every button tap or toggle in the UI. */
    fun logUiPress(buttonName: String, detail: String = "Pressed") {
        log("UI_TAP", buttonName, detail)
    }

    /** Shortcut for logging OBD2 raw commands & car replies. */
    fun logObd(step: String, detail: String) {
        log("OBD", step, detail)
    }

    /** Shortcut for logging Car Theater, YouTube, Custom Tabs & Cast outcomes. */
    fun logTheater(step: String, detail: String) {
        log("THEATER", step, detail)
    }

    /** Returns the full persistent log file text (for sharing, copying, or inspecting). */
    fun readFullLogText(): String {
        synchronized(lock) {
            val file = logFile
            if (file != null && file.exists()) {
                return runCatching { file.readText() }.getOrElse { _recentLines.value.joinToString("\n") }
            }
            return _recentLines.value.joinToString("\n")
        }
    }

    /** Returns the backing File (guaranteed to exist) for Android FileProvider sharing. */
    fun getOrCreateShareableLogFile(context: Context): File {
        init(context)
        synchronized(lock) {
            val file = logFile ?: File(File(context.filesDir, "diagnostics").apply { mkdirs() }, LOG_FILE_NAME)
            if (!file.exists()) {
                file.writeText(_recentLines.value.joinToString("\n") + "\n")
            }
            return file
        }
    }

    /** Clears both the on-disk log file and in-memory buffer cleanly. */
    fun clearLogs() {
        synchronized(lock) {
            _recentLines.value = emptyList()
            runCatching { logFile?.writeText("") }
            log("SESSION", "CLEAR_LOGS", "Diagnostic log file reset by user")
        }
    }

    /** Copies the full diagnostic log to the OnePlus 13 clipboard in one tap. */
    fun copyFullLogToClipboard(context: Context): Int {
        val text = readFullLogText()
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("OverBolt Debug Log", text))
        log("UI_TAP", "COPY_DEBUG_LOG", "Copied ${text.length} chars to clipboard")
        return text.lines().size
    }

    /**
     * Opens the standard Android Share Sheet attaching `OverBolt_Debug_Log.txt` via FileProvider
     * so you can save it to Files, send to Telegram/Gmail/Drive, or upload directly to chat!
     */
    fun shareLogFile(context: Context): Boolean {
        return runCatching {
            val file = getOrCreateShareableLogFile(context)
            log("UI_TAP", "SHARE_DEBUG_LOG", "Exporting ${file.name} (${file.length()} bytes)")
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "OverBolt OS Live Diagnostic Log")
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val chooser = Intent.createChooser(intent, "Share OverBolt Debug Log (.txt)").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            true
        }.getOrElse { err ->
            log("ERROR", "SHARE_DEBUG_LOG", "Failed to open share sheet: ${err.message}")
            false
        }
    }
}
