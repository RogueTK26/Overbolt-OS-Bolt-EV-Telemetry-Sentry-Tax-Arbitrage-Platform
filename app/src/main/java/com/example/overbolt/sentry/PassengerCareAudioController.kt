package com.example.overbolt.sentry

import android.content.Context
import android.content.Intent
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.provider.Settings
import android.view.KeyEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets

/**
 * =========================================================================================
 * OVERBOLT OS — PASSENGER CARE & GUEST AUDIO CONTROLLER
 * =========================================================================================
 *
 * BEGINNER EXPLANATION:
 * When you leave a passenger (like your kid) comfortably in the car with climate control ON,
 * letting them hijack the car stereo usually leaves their phone permanently paired to the car's
 * Bluetooth—meaning next week when you start the car, it randomly steals their audio from inside
 * the house! This controller solves that with TWO selectable workflows:
 *
 *  1. Permanent Spare-Phone Guest Mode (Zero Pairing to Forget — Recommended!):
 *     The in-car spare phone stays paired to the car speakers. While Passenger Care Mode is ON,
 *     this class spins up a tiny, self-contained local HTTP web page (`http://<phone-ip>:8789`)
 *     using a standard Java `ServerSocket` on `Dispatchers.IO`. Guests simply scan the dash QR
 *     code to control Play/Pause/Next/Prev/Volume in their browser. The instant you return and
 *     turn Guest Mode OFF, `stopSparePhoneGuestDjServer()` closes the socket—zero Bluetooth
 *     entries left behind on the passenger's phone!
 *
 *  2. Guided Car Bluetooth Handoff:
 *     If there is no spare phone in the car, this controller queries Android's `AudioManager`
 *     (`AudioDeviceInfo.TYPE_BLUETOOTH_A2DP`) to detect when a passenger's Bluetooth speaker link
 *     connects, shows a live Now Playing + Volume deck, and displays a friendly "Forget Device"
 *     driver-return prompt when you get back.
 */
data class PassengerCareAudioState(
    val isBluetoothAudioConnected: Boolean = false,
    val connectedAudioDeviceName: String = "Car Speakers",
    val isMusicPlaying: Boolean = false,
    val volumePercent: Int = 50,
    val guestWebServerRunning: Boolean = false,
    val guestWebUrl: String = "",
    val guestStage: PassengerCareStage = PassengerCareStage.WELCOME_PROMPT,
    val nowPlayingTitle: String = "Car Speaker Audio Ready",
    val nowPlayingSubtitle: String = "Play from YouTube, Spotify, or any music app"
)

enum class PassengerCareStage {
    WELCOME_PROMPT,
    CONNECT_GUIDE,
    CONNECTED_NOW_PLAYING,
    DRIVER_RETURN_DISCONNECT
}

class PassengerCareAudioController(
    private val context: Context,
    private val scope: CoroutineScope
) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private var serverSocket: ServerSocket? = null
    private var serverJob: Job? = null

    private val _state = MutableStateFlow(PassengerCareAudioState())
    val state: StateFlow<PassengerCareAudioState> = _state.asStateFlow()

    fun refreshAudioState() {
        val am = audioManager ?: return
        runCatching {
            val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            val curVol = am.getStreamVolume(AudioManager.STREAM_MUSIC)
            val pct = ((curVol * 100) / maxVol).coerceIn(0, 100)
            val btDevice = detectConnectedBluetoothSpeaker(am)
            val playing = am.isMusicActive

            _state.value = _state.value.copy(
                isBluetoothAudioConnected = btDevice != null,
                connectedAudioDeviceName = btDevice ?: "Bolt EV Speakers",
                isMusicPlaying = playing,
                volumePercent = pct,
                nowPlayingTitle = if (playing) "Playing on ${btDevice ?: "Bolt EV Speakers"}" else "Ready for Passenger Audio",
                nowPlayingSubtitle = if (btDevice != null) {
                    "Bluetooth speaker link active ($btDevice) • Volume $pct%"
                } else {
                    "Tap Connect below to control car speakers • Volume $pct%"
                }
            )
        }
    }

    fun setStage(stage: PassengerCareStage) {
        refreshAudioState()
        _state.value = _state.value.copy(guestStage = stage)
    }

    fun confirmGuestConnected(guestLabel: String = "Passenger Device") {
        refreshAudioState()
        _state.value = _state.value.copy(
            guestStage = PassengerCareStage.CONNECTED_NOW_PLAYING,
            nowPlayingTitle = "$guestLabel Connected!",
            nowPlayingSubtitle = "Enjoy music & volume controls on your 2021 Bolt EV speakers"
        )
    }

    fun sendMediaKey(keyCode: Int) {
        val am = audioManager ?: return
        runCatching {
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        }
        refreshAudioState()
    }

    fun adjustMusicVolume(stepUp: Boolean) {
        val am = audioManager ?: return
        val dir = if (stepUp) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
        runCatching {
            am.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, AudioManager.FLAG_SHOW_UI)
        }
        refreshAudioState()
    }

    fun openAndroidBluetoothSettings() {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    fun startSparePhoneGuestDjServer(port: Int = 8789) {
        if (_state.value.guestWebServerRunning) return
        stopSparePhoneGuestDjServer()
        val localIp = resolveLocalLanIp() ?: "192.168.43.1"
        val url = "http://$localIp:$port"

        serverJob = scope.launch(Dispatchers.IO) {
            try {
                val sock = ServerSocket(port)
                serverSocket = sock
                _state.value = _state.value.copy(
                    guestWebServerRunning = true,
                    guestWebUrl = url
                )
                while (isActive && !sock.isClosed) {
                    val client = runCatching { sock.accept() }.getOrNull() ?: break
                    launch(Dispatchers.IO) { handleGuestClient(client) }
                }
            } catch (_: Exception) {
                _state.value = _state.value.copy(guestWebServerRunning = false)
            } finally {
                _state.value = _state.value.copy(guestWebServerRunning = false)
            }
        }
    }

    fun stopSparePhoneGuestDjServer() {
        serverJob?.cancel()
        serverJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        _state.value = _state.value.copy(
            guestWebServerRunning = false,
            guestWebUrl = ""
        )
    }

    private fun handleGuestClient(client: Socket) {
        client.use { sock ->
            sock.soTimeout = 4000
            val reader = BufferedReader(InputStreamReader(sock.getInputStream(), StandardCharsets.UTF_8))
            val requestLine = reader.readLine() ?: return
            val path = requestLine.split(" ").getOrNull(1) ?: "/"

            when (path) {
                "/cmd/playpause" -> sendMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
                "/cmd/next" -> sendMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT)
                "/cmd/prev" -> sendMediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
                "/cmd/volup" -> adjustMusicVolume(true)
                "/cmd/voldown" -> adjustMusicVolume(false)
            }

            val html = buildGuestDjHtml()
            val bodyBytes = html.toByteArray(StandardCharsets.UTF_8)
            val writer = BufferedWriter(OutputStreamWriter(sock.getOutputStream(), StandardCharsets.UTF_8))
            writer.write("HTTP/1.1 200 OK\r\n")
            writer.write("Content-Type: text/html; charset=utf-8\r\n")
            writer.write("Content-Length: ${bodyBytes.size}\r\n")
            writer.write("Cache-Control: no-store\r\n")
            writer.write("Connection: close\r\n\r\n")
            writer.flush()
            sock.getOutputStream().write(bodyBytes)
            sock.getOutputStream().flush()
        }
    }

    private fun buildGuestDjHtml(): String {
        val st = _state.value
        return """
            <!doctype html>
            <html><head><meta name="viewport" content="width=device-width,initial-scale=1">
            <title>OverBolt Guest DJ</title>
            <style>
            body{background:#0B0E14;color:#F8FAFC;font-family:system-ui,sans-serif;text-align:center;padding:24px;margin:0}
            .card{background:#141923;border:1px solid #263143;border-radius:20px;padding:22px;max-width:420px;margin:auto}
            h2{color:#38BDF8;margin:0 0 8px}p{color:#94A3B8;font-size:14px}
            .row{display:flex;gap:12px;justify-content:center;margin-top:16px}
            a.btn{flex:1;background:#1E293B;color:#F8FAFC;text-decoration:none;padding:16px 12px;border-radius:14px;font-weight:700;font-size:16px;border:1px solid #334155}
            a.primary{background:#0284C7;border-color:#38BDF8}
            </style></head><body>
            <div class="card">
              <h2>OverBolt Guest Speakers</h2>
              <p>${st.nowPlayingTitle} • Vol ${st.volumePercent}%</p>
              <div class="row">
                <a class="btn" href="/cmd/prev">Prev</a>
                <a class="btn primary" href="/cmd/playpause">Play / Pause</a>
                <a class="btn" href="/cmd/next">Next</a>
              </div>
              <div class="row">
                <a class="btn" href="/cmd/voldown">Vol -</a>
                <a class="btn" href="/cmd/volup">Vol +</a>
              </div>
              <p style="margin-top:18px;font-size:12px">Zero Bluetooth pairing required — closes automatically when the driver returns.</p>
            </div></body></html>
        """.trimIndent()
    }

    private fun detectConnectedBluetoothSpeaker(am: AudioManager): String? {
        val outputs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val bt = outputs.firstOrNull { dev ->
            dev.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                dev.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && dev.type == AudioDeviceInfo.TYPE_BLE_HEADSET)
        }
        return bt?.productName?.toString()?.takeIf { it.isNotBlank() } ?: if (bt != null) "Bolt EV Bluetooth" else null
    }

    private fun resolveLocalLanIp(): String? {
        return runCatching {
            NetworkInterface.getNetworkInterfaces()?.toList()?.flatMap { it.inetAddresses.toList() }
                ?.firstOrNull { addr -> !addr.isLoopbackAddress && addr is Inet4Address }
                ?.hostAddress
        }.getOrNull()
    }
}
