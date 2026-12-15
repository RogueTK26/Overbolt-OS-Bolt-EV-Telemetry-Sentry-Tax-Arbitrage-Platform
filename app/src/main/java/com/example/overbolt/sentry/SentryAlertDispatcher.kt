package com.example.overbolt.sentry

import com.example.overbolt.data.prefs.OverBoltSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * =========================================================================================
 * OVERBOLT OS — TELEGRAM BOT, DISCORD WEBHOOK & SPARE-PHONE REMOTE DISPATCHER
 * =========================================================================================
 *
 * BEGINNER EXPLANATION:
 * Instead of running a paid cloud server that stores your private car photos and videos,
 * OverBolt OS sends alerts DIRECTLY from your phone to YOUR own private Telegram Bot chat
 * and/or your own private Discord channel webhook using standard HTTPS (`OkHttpClient`).
 *
 * Why `withContext(Dispatchers.IO)`?
 *   Android forbids doing network requests on the Main UI thread (doing so freezes animations
 *   or throws `NetworkOnMainThreadException`). Wrapping every HTTP call in `Dispatchers.IO`
 *   moves uploads smoothly to a background worker thread while Compose stays 60fps.
 *
 * Supported targets:
 *  - Telegram Bot API: `sendMessage`, `sendPhoto`, `sendVideo` (supports up to 50 MB uploads)
 *  - Discord Webhook: JSON text or `multipart/form-data` with JPEG/MP4 file attachment
 *  - Spare Phone LAN/Cellular Sync: authenticated stop token & live status probe
 */
data class AlertDispatchResult(
    val ok: Boolean,
    val targetLabel: String,
    val bytesTransferred: Long,
    val httpCode: Int,
    val message: String
)

class SentryAlertDispatcher {

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(45, TimeUnit.SECONDS)
        .build()

    suspend fun dispatchTextAlert(
        settings: OverBoltSettings,
        messageText: String
    ): AlertDispatchResult = withContext(Dispatchers.IO) {
        val results = mutableListOf<AlertDispatchResult>()
        if (settings.telegramBotToken.isNotBlank() && settings.telegramChatId.isNotBlank()) {
            results += sendTelegramText(settings.telegramBotToken.trim(), settings.telegramChatId.trim(), messageText)
        }
        if (settings.discordWebhookUrl.isNotBlank()) {
            results += sendDiscordText(settings.discordWebhookUrl.trim(), messageText)
        }
        aggregateResults(results)
    }

    /**
     * Dispatches a photo (JPEG) or video clip (MP4) plus caption to all configured channels.
     * Falls back gracefully to a text-only alert if the media file is missing or unreadable.
     */
    suspend fun dispatchMediaAlert(
        settings: OverBoltSettings,
        caption: String,
        mediaFile: File?,
        isVideo: Boolean
    ): AlertDispatchResult = withContext(Dispatchers.IO) {
        if (mediaFile == null || !mediaFile.exists()) {
            return@withContext dispatchTextAlert(settings, caption)
        }
        val results = mutableListOf<AlertDispatchResult>()
        if (settings.telegramBotToken.isNotBlank() && settings.telegramChatId.isNotBlank()) {
            results += sendTelegramMedia(
                botToken = settings.telegramBotToken.trim(),
                chatId = settings.telegramChatId.trim(),
                caption = caption,
                file = mediaFile,
                isVideo = isVideo
            )
        }
        if (settings.discordWebhookUrl.isNotBlank()) {
            results += sendDiscordMedia(
                webhookUrl = settings.discordWebhookUrl.trim(),
                caption = caption,
                file = mediaFile,
                isVideo = isVideo
            )
        }
        aggregateResults(results)
    }

    suspend fun sendSparePhoneCommand(
        baseUrl: String,
        endpointPath: String,
        authToken: String,
        jsonBody: JSONObject = JSONObject()
    ): AlertDispatchResult = withContext(Dispatchers.IO) {
        val cleanBase = baseUrl.trim().trimEnd('/')
        if (cleanBase.isEmpty()) {
            return@withContext AlertDispatchResult(false, "Spare Phone", 0L, 0, "Spare phone sync URL is blank.")
        }
        val url = "$cleanBase$endpointPath"
        val payloadStr = jsonBody.toString()
        runCatching {
            val reqBuilder = Request.Builder()
                .url(url)
                .post(payloadStr.toRequestBody("application/json; charset=utf-8".toMediaType()))
            if (authToken.isNotBlank()) {
                reqBuilder.header("X-OverBolt-Token", authToken.trim())
            }
            client.newCall(reqBuilder.build()).execute().use { resp ->
                AlertDispatchResult(
                    ok = resp.isSuccessful,
                    targetLabel = "Spare Phone",
                    bytesTransferred = payloadStr.length.toLong(),
                    httpCode = resp.code,
                    message = if (resp.isSuccessful) "Spare phone acknowledged (HTTP ${resp.code})"
                    else "Spare phone HTTP ${resp.code}"
                )
            }
        }.getOrElse { err ->
            AlertDispatchResult(false, "Spare Phone", 0L, 0, "Spare phone offline: ${err.message}")
        }
    }

    private fun sendTelegramText(botToken: String, chatId: String, text: String): AlertDispatchResult {
        val url = "https://api.telegram.org/bot$botToken/sendMessage"
        val json = JSONObject()
            .put("chat_id", chatId)
            .put("text", text)
            .put("disable_web_page_preview", false)
            .toString()
        return runCatching {
            val req = Request.Builder()
                .url(url)
                .post(json.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            client.newCall(req).execute().use { resp ->
                AlertDispatchResult(
                    ok = resp.isSuccessful,
                    targetLabel = "Telegram",
                    bytesTransferred = json.toByteArray().size.toLong(),
                    httpCode = resp.code,
                    message = if (resp.isSuccessful) "Telegram sent (HTTP ${resp.code})"
                    else "Telegram error HTTP ${resp.code}"
                )
            }
        }.getOrElse { err ->
            AlertDispatchResult(false, "Telegram", 0L, 0, "Telegram failed: ${err.message}")
        }
    }

    private fun sendTelegramMedia(
        botToken: String,
        chatId: String,
        caption: String,
        file: File,
        isVideo: Boolean
    ): AlertDispatchResult {
        val method = if (isVideo) "sendVideo" else "sendPhoto"
        val fieldName = if (isVideo) "video" else "photo"
        val mediaType = (if (isVideo) "video/mp4" else "image/jpeg").toMediaType()
        val url = "https://api.telegram.org/bot$botToken/$method"

        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("chat_id", chatId)
            .addFormDataPart("caption", caption.take(1000))
            .addFormDataPart(fieldName, file.name, file.asRequestBody(mediaType))
            .build()

        return runCatching {
            val req = Request.Builder().url(url).post(body).build()
            client.newCall(req).execute().use { resp ->
                AlertDispatchResult(
                    ok = resp.isSuccessful,
                    targetLabel = "Telegram",
                    bytesTransferred = file.length() + caption.length,
                    httpCode = resp.code,
                    message = if (resp.isSuccessful) "Telegram uploaded ${file.name} (HTTP ${resp.code})"
                    else "Telegram upload HTTP ${resp.code}"
                )
            }
        }.getOrElse { err ->
            AlertDispatchResult(false, "Telegram", 0L, 0, "Telegram media failed: ${err.message}")
        }
    }

    private fun sendDiscordText(webhookUrl: String, text: String): AlertDispatchResult {
        val json = JSONObject().put("content", text.take(1950)).toString()
        return runCatching {
            val req = Request.Builder()
                .url(webhookUrl)
                .post(json.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            client.newCall(req).execute().use { resp ->
                AlertDispatchResult(
                    ok = resp.isSuccessful,
                    targetLabel = "Discord",
                    bytesTransferred = json.toByteArray().size.toLong(),
                    httpCode = resp.code,
                    message = if (resp.isSuccessful) "Discord sent (HTTP ${resp.code})"
                    else "Discord error HTTP ${resp.code}"
                )
            }
        }.getOrElse { err ->
            AlertDispatchResult(false, "Discord", 0L, 0, "Discord failed: ${err.message}")
        }
    }

    private fun sendDiscordMedia(
        webhookUrl: String,
        caption: String,
        file: File,
        isVideo: Boolean
    ): AlertDispatchResult {
        val mediaType = (if (isVideo) "video/mp4" else "image/jpeg").toMediaType()
        val payloadJson = JSONObject().put("content", caption.take(1950)).toString()
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("payload_json", payloadJson)
            .addFormDataPart("files[0]", file.name, file.asRequestBody(mediaType))
            .build()

        return runCatching {
            val req = Request.Builder().url(webhookUrl).post(body).build()
            client.newCall(req).execute().use { resp ->
                AlertDispatchResult(
                    ok = resp.isSuccessful,
                    targetLabel = "Discord",
                    bytesTransferred = file.length() + payloadJson.length,
                    httpCode = resp.code,
                    message = if (resp.isSuccessful) "Discord uploaded ${file.name} (HTTP ${resp.code})"
                    else "Discord upload HTTP ${resp.code}"
                )
            }
        }.getOrElse { err ->
            AlertDispatchResult(false, "Discord", 0L, 0, "Discord media failed: ${err.message}")
        }
    }

    private fun aggregateResults(results: List<AlertDispatchResult>): AlertDispatchResult {
        if (results.isEmpty()) {
            return AlertDispatchResult(
                ok = false,
                targetLabel = "Unconfigured",
                bytesTransferred = 0L,
                httpCode = 0,
                message = "Configure a Telegram Bot Token + Chat ID or Discord Webhook URL to send remote alerts."
            )
        }
        val anyOk = results.any { it.ok }
        val totalBytes = results.sumOf { it.bytesTransferred }
        val targets = results.joinToString(" + ") { it.targetLabel }
        val summary = results.joinToString(" • ") { it.message }
        return AlertDispatchResult(
            ok = anyOk,
            targetLabel = targets,
            bytesTransferred = totalBytes,
            httpCode = results.firstOrNull { it.ok }?.httpCode ?: results.first().httpCode,
            message = summary
        )
    }
}
