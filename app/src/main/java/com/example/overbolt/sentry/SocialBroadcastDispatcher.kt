package com.example.overbolt.sentry

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import com.example.overbolt.data.prefs.OverBoltSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

/**
 * =========================================================================================
 * OVERBOLT OS — AUTOMATED MULTI-PLATFORM SOCIAL MEDIA BROADCASTER
 * =========================================================================================
 *
 * BEGINNER EXPLANATION:
 * When Police Traffic Stop Mode is triggered, every second counts. Instead of posting to
 * Bluesky, waiting, then posting to Threads, waiting, then X, waiting... we use Kotlin
 * structured concurrency (`coroutineScope { async { ... }; tasks.awaitAll() }`) to fire ALL
 * enabled social media API calls **in parallel** at the exact same instant!
 *
 * Platform Reality Check (Why some platforms are automatic and some use 1-tap Share):
 *  - AUTOMATIC REST APIs:
 *      • Bluesky  (AT Protocol `createSession` -> `createRecord` + UTF-8 byte link facet)
 *      • Threads  (Meta Threads Graph API two-step container -> publish)
 *      • Facebook Page (Meta Graph API `/feed` with clickable stream URL)
 *      • X / Twitter (API v2 `POST /2/tweets`)
 *      • Reddit   (OAuth2 `POST /api/submit` to profile or chosen subreddit)
 *      • Instagram Business (Meta Graph API image-card container -> publish)
 *      • Universal Webhook (Make.com / Zapier / IFTTT / n8n / Buffer JSON fan-out)
 *  - MANUAL 1-TAP SHARE FALLBACK:
 *      • TikTok & personal Instagram accounts intentionally block third-party apps from
 *        posting unattended text/links. Rather than faking success, we transparently mark
 *        them `MANUAL_SHARE_ONLY` and provide a 1-tap Clipboard + Android Share Sheet button.
 *
 * Practice / Test Drill Firewall:
 *  When `isTestMode = true`, copy is clearly tagged `[OverBolt OS Test]` (no emergency wording!)
 *  and `dryRunOnly` is strictly enforced so `SocialBroadcastDispatcher` NEVER dispatches live
 *  public social posts during a practice drill.
 */
enum class SocialDeliveryStatus {
    POSTED_LIVE,
    DRY_RUN_READY,
    NEEDS_CREDENTIALS,
    MANUAL_SHARE_ONLY,
    ERROR
}

data class SocialPostResult(
    val platform: String,
    val status: SocialDeliveryStatus,
    val httpCode: Int = 0,
    val latencyMs: Long = 0L,
    val detail: String
)

class SocialBroadcastDispatcher {

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    fun buildBroadcastCopy(
        publicViewerUrl: String,
        lat: Double,
        lon: Double,
        isTestMode: Boolean
    ): String {
        val cleanUrl = publicViewerUrl.trim().ifBlank { "https://youtube.com/@YourHandle/live" }
        val locText = if (lat != 0.0 || lon != 0.0) {
            val mapsUrl = String.format(Locale.US, "https://maps.google.com/?q=%.5f,%.5f", lat, lon)
            " Location: $mapsUrl"
        } else {
            ""
        }
        return if (isTestMode) {
            "[OverBolt OS Test] Practice broadcast drill active (no emergency — testing link & social dispatch).$locText Watch test stream: $cleanUrl"
        } else {
            "TRAFFIC STOP MODE ACTIVATED — Multi-camera live stream with full audio is now LIVE.$locText Watch live: $cleanUrl"
        }
    }

    suspend fun broadcastAllEnabled(
        settings: OverBoltSettings,
        publicViewerUrl: String,
        lat: Double,
        lon: Double,
        isTestMode: Boolean
    ): List<SocialPostResult> = withContext(Dispatchers.IO) {
        val message = buildBroadcastCopy(publicViewerUrl, lat, lon, isTestMode)
        val cleanUrl = publicViewerUrl.trim()
        // Strict Practice Test Drill firewall: NEVER dispatch live public social HTTP posts in test mode.
        val dryRunOnly = isTestMode

        val jobs = coroutineScope {
            val tasks = mutableListOf<kotlinx.coroutines.Deferred<SocialPostResult>>()

            if (settings.socialBlueskyEnabled) {
                tasks += async {
                    if (settings.socialBlueskyHandle.isBlank() || settings.socialBlueskyAppPassword.isBlank()) {
                        SocialPostResult("Bluesky", SocialDeliveryStatus.NEEDS_CREDENTIALS, detail = "Enter Bluesky handle & App Password")
                    } else if (dryRunOnly) {
                        SocialPostResult("Bluesky", SocialDeliveryStatus.DRY_RUN_READY, 200, 1L, "Dry-run ready for @${settings.socialBlueskyHandle.trim()}")
                    } else {
                        postToBluesky(settings.socialBlueskyHandle.trim(), settings.socialBlueskyAppPassword.trim(), message, cleanUrl)
                    }
                }
            }

            if (settings.socialThreadsEnabled) {
                tasks += async {
                    if (settings.socialThreadsUserId.isBlank() || settings.socialThreadsAccessToken.isBlank()) {
                        SocialPostResult("Threads", SocialDeliveryStatus.NEEDS_CREDENTIALS, detail = "Enter Threads User ID & Access Token")
                    } else if (dryRunOnly) {
                        SocialPostResult("Threads", SocialDeliveryStatus.DRY_RUN_READY, 200, 1L, "Dry-run ready (Threads Graph API)")
                    } else {
                        postToThreads(settings.socialThreadsUserId.trim(), settings.socialThreadsAccessToken.trim(), message)
                    }
                }
            }

            if (settings.socialFacebookEnabled) {
                tasks += async {
                    if (settings.socialFacebookPageId.isBlank() || settings.socialFacebookPageToken.isBlank()) {
                        SocialPostResult("Facebook Page", SocialDeliveryStatus.NEEDS_CREDENTIALS, detail = "Enter Facebook Page ID & Page Access Token")
                    } else if (dryRunOnly) {
                        SocialPostResult("Facebook Page", SocialDeliveryStatus.DRY_RUN_READY, 200, 1L, "Dry-run ready for Page ${settings.socialFacebookPageId.trim()}")
                    } else {
                        postToFacebookPage(settings.socialFacebookPageId.trim(), settings.socialFacebookPageToken.trim(), message, cleanUrl)
                    }
                }
            }

            if (settings.socialTwitterEnabled) {
                tasks += async {
                    if (settings.socialTwitterBearerUserToken.isBlank()) {
                        SocialPostResult("X / Twitter", SocialDeliveryStatus.NEEDS_CREDENTIALS, detail = "Enter X API v2 OAuth2 User Token")
                    } else if (dryRunOnly) {
                        SocialPostResult("X / Twitter", SocialDeliveryStatus.DRY_RUN_READY, 200, 1L, "Dry-run ready (X API v2 /2/tweets)")
                    } else {
                        postToX(settings.socialTwitterBearerUserToken.trim(), message)
                    }
                }
            }

            if (settings.socialRedditEnabled) {
                tasks += async {
                    if (settings.socialRedditOauthToken.isBlank() || settings.socialRedditSubreddit.isBlank()) {
                        SocialPostResult("Reddit", SocialDeliveryStatus.NEEDS_CREDENTIALS, detail = "Enter Reddit OAuth Token & subreddit (e.g. u_YourName)")
                    } else if (dryRunOnly) {
                        SocialPostResult("Reddit", SocialDeliveryStatus.DRY_RUN_READY, 200, 1L, "Dry-run ready for r/${settings.socialRedditSubreddit.trim()}")
                    } else {
                        postToReddit(
                            token = settings.socialRedditOauthToken.trim(),
                            subreddit = settings.socialRedditSubreddit.trim(),
                            title = if (isTestMode) "[OverBolt OS Test] Traffic Stop Link Drill" else "Traffic Stop Live Stream Active",
                            url = cleanUrl,
                            bodyText = message
                        )
                    }
                }
            }

            if (settings.socialInstagramEnabled) {
                tasks += async {
                    if (settings.socialInstagramUserId.isBlank() ||
                        settings.socialInstagramAccessToken.isBlank() ||
                        settings.socialInstagramCardImageUrl.isBlank()
                    ) {
                        SocialPostResult(
                            "Instagram",
                            SocialDeliveryStatus.MANUAL_SHARE_ONLY,
                            detail = "IG API requires Business ID + Token + hosted JPEG URL; use 1-tap Share fallback"
                        )
                    } else if (dryRunOnly) {
                        SocialPostResult("Instagram", SocialDeliveryStatus.DRY_RUN_READY, 200, 1L, "Dry-run ready (IG Business image card)")
                    } else {
                        postToInstagramBusiness(
                            igUserId = settings.socialInstagramUserId.trim(),
                            token = settings.socialInstagramAccessToken.trim(),
                            imageUrl = settings.socialInstagramCardImageUrl.trim(),
                            caption = message
                        )
                    }
                }
            }

            if (settings.socialWebhookEnabled) {
                tasks += async {
                    if (settings.socialWebhookUrl.isBlank()) {
                        SocialPostResult("Webhook Relay", SocialDeliveryStatus.NEEDS_CREDENTIALS, detail = "Enter Make / Zapier / IFTTT / n8n Webhook URL")
                    } else if (dryRunOnly) {
                        SocialPostResult("Webhook Relay", SocialDeliveryStatus.DRY_RUN_READY, 200, 1L, "Dry-run ready for Webhook JSON relay")
                    } else {
                        postToWebhook(settings.socialWebhookUrl.trim(), message, cleanUrl, lat, lon, isTestMode)
                    }
                }
            }

            tasks.awaitAll()
        }

        // Always report TikTok transparently as 1-tap share fallback (TikTok API blocks unattended text/link posts)
        val out = jobs.toMutableList()
        if (out.isEmpty()) {
            out += SocialPostResult(
                platform = "Social Auto-Poster",
                status = SocialDeliveryStatus.NEEDS_CREDENTIALS,
                detail = "No social networks toggled on yet — enable Bluesky, Threads, X, FB Page, Reddit, or Webhook below."
            )
        }
        out += SocialPostResult(
            platform = "TikTok",
            status = SocialDeliveryStatus.MANUAL_SHARE_ONLY,
            detail = "TikTok blocks unattended link-post APIs — tap Share/Copy to post manually if desired."
        )
        out
    }

    private fun postToBluesky(
        handle: String,
        appPassword: String,
        text: String,
        linkUrl: String
    ): SocialPostResult {
        val start = System.currentTimeMillis()
        return runCatching {
            val loginJson = JSONObject()
                .put("identifier", handle)
                .put("password", appPassword)
                .toString()
            val loginReq = Request.Builder()
                .url("https://bsky.social/xrpc/com.atproto.server.createSession")
                .post(loginJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            val (did, accessJwt) = client.newCall(loginReq).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return SocialPostResult("Bluesky", SocialDeliveryStatus.ERROR, resp.code, System.currentTimeMillis() - start, "Auth failed HTTP ${resp.code}")
                }
                val parsed = JSONObject(raw)
                parsed.getString("did") to parsed.getString("accessJwt")
            }

            val trimmedText = text.take(298)
            val isoFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
            val record = JSONObject()
                .put("\$type", "app.bsky.feed.post")
                .put("text", trimmedText)
                .put("createdAt", isoFormat.format(Date()))

            // BEGINNER NOTE: Bluesky (ATProto) does NOT auto-link plain URLs like Twitter does.
            // Instead, you must tell it the exact UTF-8 byte range (`byteStart`..`byteEnd`) of
            // the URL inside the post text so the viewer link becomes blue and tappable!
            if (linkUrl.startsWith("http")) {
                val charIdx = trimmedText.indexOf(linkUrl)
                if (charIdx >= 0) {
                    val byteStart = trimmedText.substring(0, charIdx).toByteArray(Charsets.UTF_8).size
                    val byteEnd = byteStart + linkUrl.toByteArray(Charsets.UTF_8).size
                    val facet = JSONObject()
                        .put("index", JSONObject().put("byteStart", byteStart).put("byteEnd", byteEnd))
                        .put(
                            "features",
                            JSONArray().put(
                                JSONObject()
                                    .put("\$type", "app.bsky.richtext.facet#link")
                                    .put("uri", linkUrl)
                            )
                        )
                    record.put("facets", JSONArray().put(facet))
                }
            }

            val postBody = JSONObject()
                .put("repo", did)
                .put("collection", "app.bsky.feed.post")
                .put("record", record)
                .toString()
            val postReq = Request.Builder()
                .url("https://bsky.social/xrpc/com.atproto.repo.createRecord")
                .header("Authorization", "Bearer $accessJwt")
                .post(postBody.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            client.newCall(postReq).execute().use { resp ->
                val elapsed = System.currentTimeMillis() - start
                if (resp.isSuccessful) {
                    SocialPostResult("Bluesky", SocialDeliveryStatus.POSTED_LIVE, resp.code, elapsed, "Posted to @$handle (HTTP ${resp.code})")
                } else {
                    SocialPostResult("Bluesky", SocialDeliveryStatus.ERROR, resp.code, elapsed, "Post failed HTTP ${resp.code}")
                }
            }
        }.getOrElse { err ->
            SocialPostResult("Bluesky", SocialDeliveryStatus.ERROR, 0, System.currentTimeMillis() - start, err.message ?: "Network error")
        }
    }

    private fun postToThreads(userId: String, accessToken: String, text: String): SocialPostResult {
        val start = System.currentTimeMillis()
        return runCatching {
            val createForm = FormBody.Builder()
                .add("media_type", "TEXT")
                .add("text", text.take(495))
                .add("access_token", accessToken)
                .build()
            val createReq = Request.Builder()
                .url("https://graph.threads.net/v1.0/$userId/threads")
                .post(createForm)
                .build()
            val creationId = client.newCall(createReq).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return SocialPostResult("Threads", SocialDeliveryStatus.ERROR, resp.code, System.currentTimeMillis() - start, "Container HTTP ${resp.code}")
                }
                JSONObject(raw).optString("id")
            }
            if (creationId.isBlank()) {
                return SocialPostResult("Threads", SocialDeliveryStatus.ERROR, 0, System.currentTimeMillis() - start, "Missing Threads creation_id")
            }
            val pubForm = FormBody.Builder()
                .add("creation_id", creationId)
                .add("access_token", accessToken)
                .build()
            val pubReq = Request.Builder()
                .url("https://graph.threads.net/v1.0/$userId/threads_publish")
                .post(pubForm)
                .build()
            client.newCall(pubReq).execute().use { resp ->
                val elapsed = System.currentTimeMillis() - start
                if (resp.isSuccessful) {
                    SocialPostResult("Threads", SocialDeliveryStatus.POSTED_LIVE, resp.code, elapsed, "Published on Threads (HTTP ${resp.code})")
                } else {
                    SocialPostResult("Threads", SocialDeliveryStatus.ERROR, resp.code, elapsed, "Publish HTTP ${resp.code}")
                }
            }
        }.getOrElse { err ->
            SocialPostResult("Threads", SocialDeliveryStatus.ERROR, 0, System.currentTimeMillis() - start, err.message ?: "Network error")
        }
    }

    private fun postToFacebookPage(pageId: String, pageToken: String, message: String, linkUrl: String): SocialPostResult {
        val start = System.currentTimeMillis()
        return runCatching {
            val form = FormBody.Builder()
                .add("message", message)
                .apply { if (linkUrl.startsWith("http")) add("link", linkUrl) }
                .add("access_token", pageToken)
                .build()
            val req = Request.Builder()
                .url("https://graph.facebook.com/v20.0/$pageId/feed")
                .post(form)
                .build()
            client.newCall(req).execute().use { resp ->
                val elapsed = System.currentTimeMillis() - start
                if (resp.isSuccessful) {
                    SocialPostResult("Facebook Page", SocialDeliveryStatus.POSTED_LIVE, resp.code, elapsed, "Posted to FB Page (HTTP ${resp.code})")
                } else {
                    SocialPostResult("Facebook Page", SocialDeliveryStatus.ERROR, resp.code, elapsed, "Graph API HTTP ${resp.code}")
                }
            }
        }.getOrElse { err ->
            SocialPostResult("Facebook Page", SocialDeliveryStatus.ERROR, 0, System.currentTimeMillis() - start, err.message ?: "Network error")
        }
    }

    private fun postToX(userBearerToken: String, text: String): SocialPostResult {
        val start = System.currentTimeMillis()
        return runCatching {
            val json = JSONObject().put("text", text.take(275)).toString()
            val req = Request.Builder()
                .url("https://api.twitter.com/2/tweets")
                .header("Authorization", "Bearer $userBearerToken")
                .post(json.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            client.newCall(req).execute().use { resp ->
                val elapsed = System.currentTimeMillis() - start
                if (resp.isSuccessful) {
                    SocialPostResult("X / Twitter", SocialDeliveryStatus.POSTED_LIVE, resp.code, elapsed, "Posted via X API v2 (HTTP ${resp.code})")
                } else {
                    SocialPostResult("X / Twitter", SocialDeliveryStatus.ERROR, resp.code, elapsed, "X API HTTP ${resp.code}")
                }
            }
        }.getOrElse { err ->
            SocialPostResult("X / Twitter", SocialDeliveryStatus.ERROR, 0, System.currentTimeMillis() - start, err.message ?: "Network error")
        }
    }

    private fun postToReddit(
        token: String,
        subreddit: String,
        title: String,
        url: String,
        bodyText: String
    ): SocialPostResult {
        val start = System.currentTimeMillis()
        val cleanSr = subreddit.removePrefix("r/").removePrefix("/r/")
        return runCatching {
            val formBuilder = FormBody.Builder()
                .add("api_type", "json")
                .add("sr", cleanSr)
                .add("title", title.take(280))
            if (url.startsWith("http")) {
                formBuilder.add("kind", "link").add("url", url)
            } else {
                formBuilder.add("kind", "self").add("text", bodyText)
            }
            val req = Request.Builder()
                .url("https://oauth.reddit.com/api/submit")
                .header("Authorization", "Bearer $token")
                .header("User-Agent", "android:com.aistudio.overboltos:v1.0")
                .post(formBuilder.build())
                .build()
            client.newCall(req).execute().use { resp ->
                val elapsed = System.currentTimeMillis() - start
                if (resp.isSuccessful) {
                    SocialPostResult("Reddit", SocialDeliveryStatus.POSTED_LIVE, resp.code, elapsed, "Submitted to $cleanSr (HTTP ${resp.code})")
                } else {
                    SocialPostResult("Reddit", SocialDeliveryStatus.ERROR, resp.code, elapsed, "Reddit HTTP ${resp.code}")
                }
            }
        }.getOrElse { err ->
            SocialPostResult("Reddit", SocialDeliveryStatus.ERROR, 0, System.currentTimeMillis() - start, err.message ?: "Network error")
        }
    }

    private fun postToInstagramBusiness(
        igUserId: String,
        token: String,
        imageUrl: String,
        caption: String
    ): SocialPostResult {
        val start = System.currentTimeMillis()
        return runCatching {
            val createForm = FormBody.Builder()
                .add("image_url", imageUrl)
                .add("caption", caption.take(2100))
                .add("access_token", token)
                .build()
            val createReq = Request.Builder()
                .url("https://graph.facebook.com/v20.0/$igUserId/media")
                .post(createForm)
                .build()
            val containerId = client.newCall(createReq).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return SocialPostResult("Instagram", SocialDeliveryStatus.ERROR, resp.code, System.currentTimeMillis() - start, "IG Media HTTP ${resp.code}")
                }
                JSONObject(raw).optString("id")
            }
            val pubForm = FormBody.Builder()
                .add("creation_id", containerId)
                .add("access_token", token)
                .build()
            val pubReq = Request.Builder()
                .url("https://graph.facebook.com/v20.0/$igUserId/media_publish")
                .post(pubForm)
                .build()
            client.newCall(pubReq).execute().use { resp ->
                val elapsed = System.currentTimeMillis() - start
                if (resp.isSuccessful) {
                    SocialPostResult("Instagram", SocialDeliveryStatus.POSTED_LIVE, resp.code, elapsed, "Published IG Business Card (HTTP ${resp.code})")
                } else {
                    SocialPostResult("Instagram", SocialDeliveryStatus.ERROR, resp.code, elapsed, "IG Publish HTTP ${resp.code}")
                }
            }
        }.getOrElse { err ->
            SocialPostResult("Instagram", SocialDeliveryStatus.ERROR, 0, System.currentTimeMillis() - start, err.message ?: "Network error")
        }
    }

    private fun postToWebhook(
        webhookUrl: String,
        message: String,
        publicViewerUrl: String,
        lat: Double,
        lon: Double,
        isTestMode: Boolean
    ): SocialPostResult {
        val start = System.currentTimeMillis()
        return runCatching {
            val payload = JSONObject()
                .put("event", if (isTestMode) "traffic_stop_test_drill" else "traffic_stop_activated")
                .put("isTestMode", isTestMode)
                .put("message", message)
                .put("publicViewerUrl", publicViewerUrl)
                .put("lat", lat)
                .put("lon", lon)
                .put("mapsUrl", if (lat != 0.0 || lon != 0.0) String.format(Locale.US, "https://maps.google.com/?q=%.5f,%.5f", lat, lon) else "")
                .put("timestampMs", System.currentTimeMillis())
                .toString()
            val req = Request.Builder()
                .url(webhookUrl)
                .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            client.newCall(req).execute().use { resp ->
                val elapsed = System.currentTimeMillis() - start
                if (resp.isSuccessful) {
                    SocialPostResult("Webhook Relay", SocialDeliveryStatus.POSTED_LIVE, resp.code, elapsed, "Webhook fired (HTTP ${resp.code})")
                } else {
                    SocialPostResult("Webhook Relay", SocialDeliveryStatus.ERROR, resp.code, elapsed, "Webhook HTTP ${resp.code}")
                }
            }
        }.getOrElse { err ->
            SocialPostResult("Webhook Relay", SocialDeliveryStatus.ERROR, 0, System.currentTimeMillis() - start, err.message ?: "Network error")
        }
    }

    companion object {
        fun serializeResults(results: List<SocialPostResult>): String {
            val arr = JSONArray()
            results.forEach { r ->
                arr.put(
                    JSONObject()
                        .put("platform", r.platform)
                        .put("status", r.status.name)
                        .put("httpCode", r.httpCode)
                        .put("latencyMs", r.latencyMs)
                        .put("detail", r.detail)
                )
            }
            return arr.toString()
        }

        fun copyAndLaunchShareSheet(context: Context, shareText: String) {
            runCatching {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.setPrimaryClip(ClipData.newPlainText("OverBolt Live Stream Link", shareText))
            }
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, shareText)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching {
                context.startActivity(
                    Intent.createChooser(intent, "Share Live Stream Link (TikTok / Instagram / Social)")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }
    }
}
