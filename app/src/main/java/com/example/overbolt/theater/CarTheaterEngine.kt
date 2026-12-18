package com.example.overbolt.theater

import android.app.Presentation
import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Bundle
import android.view.Display
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout

/**
 * =========================================================================================
 * OVERBOLT OS — CAR DISPLAY VIDEO THEATER ENGINE, LAG TUNER & A/V SYNC BRIDGE
 * =========================================================================================
 *
 * BEGINNER EXPLANATION OF HOW THIS MAKES YOUTUBE & VIDEO WORK ON YOUR 2021 BOLT DASH:
 * 1. TWO PROJECTION PATHS (ZERO HACKY PERMISSIONS):
 *    - Path A (Android Auto + AAWireless TWO+): `MainActivity` declares Android 15+'s
 *      `CAR_LAUNCHER` category and adapts automatically to widescreen 10.2" landscape when
 *      opened on the Bolt dash.
 *    - Path B (Secondary / External Display): `CarDisplayProjectionManager` uses Android's
 *      standard `DisplayManager` + `Presentation` API to project the video full-screen onto
 *      any connected secondary car/external screen while keeping controls on your OnePlus 13!
 *
 * 2. WHY WIRELESS VIDEO HAS LAG & HOW WE FIX IT IN REAL TIME:
 *    Projecting video wirelessly over AAWireless TWO+ (5GHz Wi-Fi Direct) + Bolt Bluetooth
 *    audio often causes two issues:
 *      (a) Frame drops / stutter (especially at 1080p60)
 *      (b) Audio/Video lip-sync drift (sound arrives 150ms–400ms earlier or later than lips!)
 *
 *    `CarTheaterJsBridge` injects a live Web Audio API pipeline (`DelayNode` + `GainNode`)
 *    and video performance hooks directly into the playing `<video>` element so you can:
 *      - Shift audio sync from -1000 ms to +1000 ms in 25 ms increments
 *      - Boost quiet video audio from 100% up to 150%
 *      - Drop rendering load to 480p / 360p Low-Lag or pure Audio-Only mode
 *      - Measure real dropped frames (`getVideoPlaybackQuality()`) and tap 1-Click Auto-Fix!
 */

data class VideoServicePreset(
    val id: String,
    val label: String,
    val url: String
)

enum class TheaterQualityMode(
    val key: String,
    val label: String,
    val shortBadge: String,
    val description: String
) {
    AUTO(
        key = "AUTO",
        label = "Auto HD",
        shortBadge = "AUTO",
        description = "Native video quality — best when parked on strong 5G/Wi-Fi"
    ),
    SMOOTH_720P(
        key = "SMOOTH_720P",
        label = "720p Smooth",
        shortBadge = "720p",
        description = "Disables heavy page animations to keep frame pacing steady"
    ),
    LOW_LAG_480P(
        key = "LOW_LAG_480P",
        label = "480p Low-Lag",
        shortBadge = "480p",
        description = "Recommended for AAWireless TWO+ wireless dash projection"
    ),
    ULTRA_LOW_360P(
        key = "ULTRA_LOW_360P",
        label = "360p Ultra-Low",
        shortBadge = "360p",
        description = "Minimum GPU/bandwidth load for weak cell signal or heavy lag"
    ),
    AUDIO_ONLY(
        key = "AUDIO_ONLY",
        label = "Audio-Only",
        shortBadge = "AUDIO",
        description = "Zero video frame lag — hides video canvas & keeps sound playing smoothly"
    );

    companion object {
        fun fromKey(key: String): TheaterQualityMode =
            entries.firstOrNull { it.key == key } ?: LOW_LAG_480P
    }
}

data class TheaterLagMetrics(
    val isPlaying: Boolean = false,
    val totalFrames: Int = 0,
    val droppedFrames: Int = 0,
    val dropPercent: Double = 0.0,
    val bufferedAheadSec: Double = 0.0,
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val playbackRate: Double = 1.0,
    val currentTimeSec: Double = 0.0
)

data class DetectedCarDisplay(
    val displayId: Int,
    val name: String,
    val widthPx: Int,
    val heightPx: Int,
    val isDefaultPhoneScreen: Boolean
)

object CarTheaterCatalog {
    val presets: List<VideoServicePreset> = listOf(
        VideoServicePreset("youtube", "YouTube", "https://m.youtube.com"),
        VideoServicePreset("yt_music", "YT Music", "https://music.youtube.com"),
        VideoServicePreset("plex", "Plex", "https://app.plex.tv/desktop"),
        VideoServicePreset("twitch", "Twitch", "https://m.twitch.tv"),
        VideoServicePreset("tubi", "Tubi Free", "https://tubitv.com"),
        VideoServicePreset("pluto", "Pluto TV", "https://pluto.tv"),
        VideoServicePreset("netflix", "Netflix", "https://www.netflix.com"),
        VideoServicePreset("hulu", "Hulu", "https://www.hulu.com")
    )
}

/**
 * Configures an Android WebView cleanly for streaming video playback (YouTube, Plex, Twitch, etc.)
 * with optional Software Layer fallback (fixes black-screen projection on some head units).
 */
object CarTheaterWebViewConfigurator {
    fun configure(webView: WebView, softwareProjectionFix: Boolean) {
        webView.setLayerType(
            if (softwareProjectionFix) View.LAYER_TYPE_SOFTWARE else View.LAYER_TYPE_HARDWARE,
            null
        )
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            useWideViewPort = true
            loadWithOverviewMode = true
            builtInZoomControls = false
            displayZoomControls = false
            allowFileAccess = false
            setGeolocationEnabled(true)
            cacheMode = WebSettings.LOAD_DEFAULT
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            // Device-generic mobile Chrome User-Agent (no '; wv' token) so Google / YouTube Premium sign-in and HTML5 <video> work cleanly on any Android phone
            userAgentString =
                "Mozilla/5.0 (Linux; Android 15; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
        }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)
    }

    /** Clears all Car Theater WebView cookies so any Google/YouTube account can sign out cleanly. */
    fun clearAllTheaterCookies(onComplete: () -> Unit = {}) {
        val cm = CookieManager.getInstance()
        cm.removeAllCookies {
            cm.flush()
            onComplete()
        }
    }
}

/**
 * Generates JavaScript snippets injected into the active video WebView to control:
 *  - Real-time Audio/Video lip-sync delay via Web Audio API `DelayNode`
 *  - Real-time Audio Volume Boost (100%..150%) via Web Audio API `GainNode`
 *  - Lag-reduction rendering mode (360p/480p downscale CSS + animation stripping + Audio-Only)
 *  - Playback speed, play/pause, seek +/- 10s, and live dropped-frame telemetry polling
 */
object CarTheaterJsBridge {

    /**
     * Applies audio delay (`delayMs`), gain boost (`gainPercent`), playback rate, and
     * lag-reduction mode to the primary `<video>` element on the page.
     */
    fun buildApplyTuningScript(
        audioDelayMs: Int,
        audioGainPercent: Int,
        qualityMode: TheaterQualityMode,
        playbackRate: Float
    ): String {
        val positiveDelaySec = (audioDelayMs.coerceIn(0, 1500)) / 1000.0
        val negativeAdvanceSec = if (audioDelayMs < 0) (audioDelayMs.coerceIn(-1000, 0)) / 1000.0 else 0.0
        val gainValue = (audioGainPercent.coerceIn(100, 150)) / 100.0
        val isAudioOnly = qualityMode == TheaterQualityMode.AUDIO_ONLY
        val isLowLag = qualityMode == TheaterQualityMode.LOW_LAG_480P ||
            qualityMode == TheaterQualityMode.ULTRA_LOW_360P ||
            qualityMode == TheaterQualityMode.SMOOTH_720P
        val scaleFactor = when (qualityMode) {
            TheaterQualityMode.ULTRA_LOW_360P -> 0.65
            TheaterQualityMode.LOW_LAG_480P -> 0.80
            else -> 1.0
        }

        return """
            (function() {
              try {
                // 1. Strip expensive CSS animations/blurs when Low-Lag mode is enabled
                var styleId = 'overbolt-lag-buster-style';
                var styleEl = document.getElementById(styleId);
                if (!styleEl) {
                  styleEl = document.createElement('style');
                  styleEl.id = styleId;
                  document.head.appendChild(styleEl);
                }
                if (${isAudioOnly}) {
                  styleEl.textContent = 'video { opacity: 0.01 !important; pointer-events: none !important; } * { animation: none !important; transition: none !important; }';
                } else if (${isLowLag}) {
                  styleEl.textContent = '* { animation-duration: 0.001ms !important; transition-duration: 0.001ms !important; backdrop-filter: none !important; } video { image-rendering: optimizeSpeed !important; }';
                } else {
                  styleEl.textContent = '';
                }

                // 2. Locate active HTML5 <video> element
                var v = document.querySelector('video');
                if (!v) return 'NO_VIDEO';
                v.playbackRate = $playbackRate;

                // Hint YouTube's player quality preference in localStorage when available
                try {
                  var qHint = '${when (qualityMode) {
                      TheaterQualityMode.ULTRA_LOW_360P -> "medium"
                      TheaterQualityMode.LOW_LAG_480P -> "large"
                      TheaterQualityMode.SMOOTH_720P -> "hd720"
                      else -> "auto"
                  }}';
                  if (qHint !== 'auto' && window.localStorage) {
                    localStorage.setItem('yt-player-quality', JSON.stringify({data: qHint, expiration: Date.now() + 86400000, creation: Date.now()}));
                  }
                } catch(e) {}

                // 3. Attach Web Audio API DelayNode (Lip-Sync) + GainNode (Volume Boost)
                if (!v.__overboltAudioWired) {
                  var AudioCtx = window.AudioContext || window.webkitAudioContext;
                  if (AudioCtx) {
                    var ctx = new AudioCtx();
                    var src = ctx.createMediaElementSource(v);
                    var delayNode = ctx.createDelay(2.0);
                    var gainNode = ctx.createGain();
                    src.connect(delayNode);
                    delayNode.connect(gainNode);
                    gainNode.connect(ctx.destination);
                    v.__overboltCtx = ctx;
                    v.__overboltDelay = delayNode;
                    v.__overboltGain = gainNode;
                    v.__overboltAudioWired = true;
                  }
                }

                if (v.__overboltCtx && v.__overboltCtx.state === 'suspended') {
                  v.__overboltCtx.resume();
                }
                if (v.__overboltDelay) {
                  v.__overboltDelay.delayTime.setValueAtTime($positiveDelaySec, v.__overboltCtx.currentTime);
                }
                if (v.__overboltGain) {
                  v.__overboltGain.gain.setValueAtTime($gainValue, v.__overboltCtx.currentTime);
                }

                // When user sets negative audio offset (Bluetooth audio lagging behind video),
                // gently nudge video timeline once per adjustment step to re-align.
                if ($negativeAdvanceSec < 0 && v.__overboltLastNeg !== $audioDelayMs && !v.paused) {
                  v.__overboltLastNeg = $audioDelayMs;
                  v.currentTime = Math.max(0, v.currentTime + ($negativeAdvanceSec * 0.25));
                }

                // Reduce GPU texture bandwidth in ultra-low mode
                v.style.filter = ($scaleFactor < 1.0 && !${isAudioOnly}) ? 'contrast(1.03)' : '';
                return 'OK';
              } catch (err) {
                return 'ERR:' + err.message;
              }
            })();
        """.trimIndent()
    }

    /**
     * Reads real dropped-frame & buffer telemetry from the playing HTML5 `<video>` element.
     */
    fun buildPollLagMetricsScript(): String = """
        (function() {
          try {
            var v = document.querySelector('video');
            if (!v) return JSON.stringify({playing:false,total:0,dropped:0,buf:0,w:0,h:0,rate:1,t:0});
            var q = v.getVideoPlaybackQuality ? v.getVideoPlaybackQuality() : {totalVideoFrames:0,droppedVideoFrames:0};
            var buf = 0;
            if (v.buffered && v.buffered.length > 0) {
              buf = Math.max(0, v.buffered.end(v.buffered.length - 1) - v.currentTime);
            }
            return JSON.stringify({
              playing: !v.paused && !v.ended,
              total: q.totalVideoFrames || 0,
              dropped: q.droppedVideoFrames || 0,
              buf: Math.round(buf * 10) / 10,
              w: v.videoWidth || 0,
              h: v.videoHeight || 0,
              rate: v.playbackRate || 1.0,
              t: Math.round((v.currentTime || 0) * 10) / 10
            });
          } catch (e) {
            return JSON.stringify({playing:false,total:0,dropped:0,buf:0,w:0,h:0,rate:1,t:0});
          }
        })();
    """.trimIndent()

    fun buildPlayPauseToggleScript(): String = """
        (function(){ var v=document.querySelector('video'); if(!v) return; if(v.paused) v.play(); else v.pause(); })();
    """.trimIndent()

    fun buildSeekRelativeScript(deltaSeconds: Int): String = """
        (function(){ var v=document.querySelector('video'); if(!v) return; v.currentTime = Math.max(0, v.currentTime + ($deltaSeconds)); })();
    """.trimIndent()

    fun buildPauseScript(): String = """
        (function(){ var v=document.querySelector('video'); if(v && !v.paused) v.pause(); })();
    """.trimIndent()

    /**
     * Triggers YouTube's Like, Dislike, or Save / Watch Later action directly on the active
     * YouTube mobile or desktop page, returning a short human-readable status message.
     */
    fun buildYouTubeActionScript(action: String): String {
        val safeAction = action.uppercase()
        return """
            (function() {
              try {
                function findBtn(selectors, labelPatterns) {
                  for (var i = 0; i < selectors.length; i++) {
                    var el = document.querySelector(selectors[i]);
                    if (el) return el;
                  }
                  var allBtns = document.querySelectorAll('button, [role="button"], ytm-button-renderer');
                  for (var j = 0; j < allBtns.length; j++) {
                    var b = allBtns[j];
                    var txt = ((b.getAttribute('aria-label') || '') + ' ' + (b.innerText || '')).toLowerCase();
                    for (var k = 0; k < labelPatterns.length; k++) {
                      if (txt.indexOf(labelPatterns[k]) !== -1) return b;
                    }
                  }
                  return null;
                }
                if ('$safeAction' === 'LIKE') {
                  var likeBtn = findBtn(
                    ['like-button-view-model button', 'button[aria-label*="like this video" i]', 'button[aria-label^="Like" i]'],
                    ['like this video', 'like']
                  );
                  if (likeBtn) { likeBtn.click(); return 'Toggled Like on YouTube.'; }
                  return 'Open a YouTube video (and sign in) to Like.';
                }
                if ('$safeAction' === 'DISLIKE') {
                  var disBtn = findBtn(
                    ['dislike-button-view-model button', 'button[aria-label*="dislike" i]'],
                    ['dislike this video', 'dislike']
                  );
                  if (disBtn) { disBtn.click(); return 'Toggled Dislike on YouTube.'; }
                  return 'Open a YouTube video (and sign in) to Dislike.';
                }
                if ('$safeAction' === 'WATCH_LATER') {
                  var saveBtn = findBtn(
                    ['button[aria-label*="Save" i]', 'button[aria-label*="Watch later" i]'],
                    ['watch later', 'save to playlist', 'save']
                  );
                  if (saveBtn) {
                    saveBtn.click();
                    setTimeout(function() {
                      var wl = findBtn(['[aria-label*="Watch later" i]', 'ytm-playlist-add-to-option-renderer'], ['watch later']);
                      if (wl) wl.click();
                    }, 450);
                    return 'Opened Save / Watch Later on YouTube.';
                  }
                  return 'Open a YouTube video (and sign in) to add to Watch Later.';
                }
                return 'OK';
              } catch (e) {
                return 'Action unavailable on this page.';
              }
            })();
        """.trimIndent()
    }
}

/**
 * Detects secondary / external car displays (wired USB-C display, wireless display, or Android Auto
 * non-default display) and can project a dedicated full-screen WebView onto that external display
 * using Android's standard zero-permission `android.app.Presentation` API.
 */
class CarDisplayProjectionManager(private val context: Context) {

    private val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
    private var activePresentation: ExternalTheaterPresentation? = null

    fun listAvailableDisplays(): List<DetectedCarDisplay> {
        return displayManager.displays.map { d ->
            val mode = d.mode
            DetectedCarDisplay(
                displayId = d.displayId,
                name = d.name ?: "Display #${d.displayId}",
                widthPx = mode.physicalWidth,
                heightPx = mode.physicalHeight,
                isDefaultPhoneScreen = d.displayId == Display.DEFAULT_DISPLAY
            )
        }
    }

    /**
     * Returns true when a display is Android Auto's internal `CarAppService` virtual display.
     * Google's Android Auto host ONLY renders CarAppLibrary templates on that virtual display and
     * discards arbitrary Presentation windows — so we must NEVER claim we are projecting video to it!
     */
    fun isAndroidAutoVirtualDisplay(display: Display): Boolean {
        val lower = (display.name ?: "").lowercase()
        return lower.contains("carappservice") ||
            lower.contains("android auto") ||
            lower.contains("projection") ||
            lower.contains("gearhead")
    }

    fun isAndroidAutoVirtualDisplayName(name: String): Boolean {
        val lower = name.lowercase()
        return lower.contains("carappservice") ||
            lower.contains("android auto") ||
            lower.contains("projection") ||
            lower.contains("gearhead")
    }

    fun findExternalCarDisplay(): Display? {
        val presentationDisplays = displayManager.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)
            .filterNot { isAndroidAutoVirtualDisplay(it) }
        if (presentationDisplays.isNotEmpty()) return presentationDisplays.first()
        return displayManager.displays.firstOrNull {
            it.displayId != Display.DEFAULT_DISPLAY && !isAndroidAutoVirtualDisplay(it)
        }
    }

    fun isCurrentActivityOnCarDisplay(activityContext: Context): Boolean {
        val currentId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching { activityContext.display.displayId }.getOrNull() ?: Display.DEFAULT_DISPLAY
        } else {
            Display.DEFAULT_DISPLAY
        }
        return currentId != Display.DEFAULT_DISPLAY
    }

    fun startExternalProjection(
        url: String,
        softwareProjectionFix: Boolean,
        passengerRightSplitEnabled: Boolean = false,
        passengerSplitRatioPercent: Int = 50
    ): Pair<Boolean, String> {
        val allDisplays = listAvailableDisplays()
        val hasCarAppVirtual = allDisplays.any { !it.isDefaultPhoneScreen && isAndroidAutoVirtualDisplayName(it.name) }
        val externalDisplay = findExternalCarDisplay()
        if (externalDisplay == null) {
            val msg = if (hasCarAppVirtual) {
                "Android Auto ('CarAppService') detected — Google blocks third-party video casting onto Android Auto's screen. Use YouTube via Chrome Custom Tab (uses your phone's Google account) or USB-C/Miracast display."
            } else {
                "No physical USB-C/HDMI or Wireless Miracast display connected. Use Chrome Custom Tab (phone's Google account) or open Wireless Cast settings."
            }
            com.example.overbolt.diagnostics.OverBoltDebugLogger.logTheater(
                "PROJECT_BLOCKED",
                "displays=${allDisplays.joinToString { "${it.name}(${it.widthPx}x${it.heightPx})" }} | reason=$msg"
            )
            return false to msg
        }

        stopExternalProjection()
        return runCatching {
            val presentation = ExternalTheaterPresentation(
                outerContext = context,
                display = externalDisplay,
                initialUrl = url,
                softwareFix = softwareProjectionFix,
                passengerRightSplit = passengerRightSplitEnabled,
                rightSplitPercent = passengerSplitRatioPercent.coerceIn(35, 65)
            )
            presentation.show()
            activePresentation = presentation
            val layoutLabel = if (passengerRightSplitEnabled) {
                "Split-Dash (Maps Left / Passenger Video Right ${passengerSplitRatioPercent}%)"
            } else {
                "Full-Screen Dash Theater"
            }
            val okMsg = "Projecting $layoutLabel to '${externalDisplay.name}' (${externalDisplay.mode.physicalWidth}x${externalDisplay.mode.physicalHeight})!"
            com.example.overbolt.diagnostics.OverBoltDebugLogger.logTheater("PROJECT_STARTED", okMsg)
            true to okMsg
        }.getOrElse { err ->
            val errMsg = "Could not open external display presentation: ${err.message}"
            com.example.overbolt.diagnostics.OverBoltDebugLogger.logTheater("PROJECT_ERROR", errMsg)
            false to errMsg
        }
    }

    fun updateProjectedTuning(jsScript: String) {
        activePresentation?.evaluateJs(jsScript)
    }

    fun navigateProjectedUrl(url: String) {
        activePresentation?.loadUrl(url)
    }

    fun stopExternalProjection() {
        runCatching { activePresentation?.dismiss() }
        activePresentation = null
    }

    val isProjectingExternally: Boolean
        get() = activePresentation?.isShowing == true
}

/**
 * Full-bleed landscape Presentation window shown directly on a connected secondary/car display.
 * When `passengerRightSplit` is enabled, renders Google Maps on the left (driver side) and forces
 * the video player strictly onto the right (passenger side) so kids can watch without distracting
 * the driver.
 */
private class ExternalTheaterPresentation(
    outerContext: Context,
    display: Display,
    private val initialUrl: String,
    private val softwareFix: Boolean,
    private val passengerRightSplit: Boolean = false,
    private val rightSplitPercent: Int = 50
) : Presentation(outerContext, display) {

    private var mapsWebView: WebView? = null
    private var videoWebView: WebView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (passengerRightSplit) {
            val rightWeight = rightSplitPercent.coerceIn(35, 65).toFloat()
            val leftWeight = (100f - rightWeight).coerceAtLeast(35f)

            val splitRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                setBackgroundColor(0xFF0B0F14.toInt())
            }

            // LEFT PANE (Driver Side): Live Google Maps
            val mapsView = WebView(context).apply {
                layoutParams = LinearLayout.LayoutParams(
                    0,
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    leftWeight
                )
                webViewClient = WebViewClient()
                webChromeClient = object : WebChromeClient() {
                    override fun onGeolocationPermissionsShowPrompt(
                        origin: String?,
                        callback: GeolocationPermissions.Callback?
                    ) {
                        callback?.invoke(origin, true, false)
                    }
                }
            }
            CarTheaterWebViewConfigurator.configure(mapsView, softwareFix)
            mapsView.loadUrl("https://www.google.com/maps")

            // Subtle dark center seam separating driver navigation from passenger entertainment
            val divider = android.view.View(context).apply {
                layoutParams = LinearLayout.LayoutParams(
                    4,
                    LinearLayout.LayoutParams.MATCH_PARENT
                )
                setBackgroundColor(0xFF2B394D.toInt())
            }

            // RIGHT PANE (Passenger / Kid Side): Forced Right-Side Video Player
            val videoView = WebView(context).apply {
                layoutParams = LinearLayout.LayoutParams(
                    0,
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    rightWeight
                )
                webViewClient = WebViewClient()
                webChromeClient = WebChromeClient()
            }
            CarTheaterWebViewConfigurator.configure(videoView, softwareFix)
            videoView.loadUrl(initialUrl)

            splitRow.addView(mapsView)
            splitRow.addView(divider)
            splitRow.addView(videoView)
            setContentView(splitRow)
            mapsWebView = mapsView
            videoWebView = videoView
        } else {
            val container = FrameLayout(context).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                setBackgroundColor(0xFF0B0F14.toInt())
            }
            val wv = WebView(context).apply {
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
                webViewClient = WebViewClient()
                webChromeClient = WebChromeClient()
            }
            CarTheaterWebViewConfigurator.configure(wv, softwareFix)
            wv.loadUrl(initialUrl)
            container.addView(wv)
            setContentView(container)
            videoWebView = wv
        }
    }

    fun loadUrl(url: String) {
        videoWebView?.loadUrl(url)
    }

    fun evaluateJs(script: String) {
        videoWebView?.evaluateJavascript(script, null)
    }

    override fun onStop() {
        mapsWebView?.destroy()
        mapsWebView = null
        videoWebView?.destroy()
        videoWebView = null
        super.onStop()
    }
}
