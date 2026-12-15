package com.example.overbolt.sentry

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.net.Uri
import android.util.Log
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.Executors
import javax.net.ssl.SSLSocketFactory
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * =========================================================================================
 * OVERBOLT OS — CAMERAX MOTION, THEFT VIDEO, 5-MIN ROLLING BUFFER & TRAFFIC STOP ENGINE
 * =========================================================================================
 *
 * BEGINNER EXPLANATION:
 * Android's Jetpack CameraX lets one physical phone camera run up to 3 parallel "UseCases"
 * simultaneously without writing raw Camera2 boilerplate:
 *   1. `Preview`       -> Shows the live viewfinder inside the app (`PreviewView`).
 *   2. `ImageAnalysis` -> Hands us every incoming video frame (`ImageProxy`) on a single
 *                         background thread (`cameraExecutor`). We downsample the Y (brightness)
 *                         plane into an 8x8 luminance grid and compare it to the previous frame
 *                         to detect human/vehicle motion without draining the battery or needing
 *                         an ML model!
 *   3. `ImageCapture`  -> Snaps crisp JPEG snapshots for Sentry periodic check-ins or motion alerts.
 *   4. `VideoCapture`  -> Records compressed H.264 MP4 clips:
 *                         • Video-only 10s clips for Theft Emergency Sentry alerts
 *                         • Rolling circular 5-minute local pre-stop buffer (prunes oldest clips
 *                           automatically so phone storage never fills up)
 *                         • Continuous 15s Video+Audio evidence segments during Police Traffic Stop
 *                           Mode (only requests `RECORD_AUDIO` when explicitly activated).
 */
data class CameraPipelineState(
    val cameraBound: Boolean = false,
    val useFrontCamera: Boolean = false,
    val isRecordingVideo: Boolean = false,
    val motionScorePercent: Int = 0,
    val liveAudioLevelDb: Int = -60,
    val preStopBufferSegmentsCount: Int = 0,
    val rtmpsPrimaryStatus: String = "Standby",
    val rtmpsBackupStatus: String = "Standby",
    val lastCaptureFilePath: String? = null,
    val statusDetail: String = "Camera ready — grant CAMERA permission to bind live pipeline"
)

class SentryAndTrafficCameraEngine(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onMotionDetected: (motionScorePercent: Int) -> Unit,
    private val onVideoSegmentFinalized: (file: File, isTrafficStop: Boolean) -> Unit
) {
    private val cameraExecutor = Executors.newSingleThreadExecutor()

    private val _state = MutableStateFlow(CameraPipelineState())
    val state: StateFlow<CameraPipelineState> = _state.asStateFlow()

    private var imageCapture: ImageCapture? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var activeRecording: Recording? = null
    private var audioMeterJob: Job? = null
    private var rollingLoopJob: Job? = null

    private var previousLumaGrid: IntArray? = null
    private var motionSensitivity: Int = 65
    private var motionCooldownMs: Long = 30_000L
    private var lastMotionAlertMs: Long = 0L
    private var motionDetectionEnabled: Boolean = false

    val sentryMediaDir: File
        get() = File(context.filesDir, "sentry_media").apply { mkdirs() }

    val preStopBufferDir: File
        get() = File(context.filesDir, "prestop_buffer").apply { mkdirs() }

    fun updateMotionConfig(enabled: Boolean, sensitivity: Int, cooldownSeconds: Int) {
        motionDetectionEnabled = enabled
        motionSensitivity = sensitivity.coerceIn(10, 100)
        motionCooldownMs = (cooldownSeconds.coerceIn(5, 300) * 1000L)
    }

    fun refreshPreStopBufferCount() {
        val count = preStopBufferDir.listFiles { f -> f.isFile && f.extension.equals("mp4", true) }?.size ?: 0
        _state.value = _state.value.copy(preStopBufferSegmentsCount = count)
    }

    fun getPreStopBufferFiles(): List<File> {
        return preStopBufferDir.listFiles { f -> f.isFile && f.extension.equals("mp4", true) }
            ?.sortedBy { it.lastModified() }
            ?: emptyList()
    }

    fun bindCamera(
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView?,
        useFrontCamera: Boolean = false
    ) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            _state.value = _state.value.copy(
                cameraBound = false,
                statusDetail = "CAMERA permission not granted yet."
            )
            return
        }

        val providerFuture = ProcessCameraProvider.getInstance(context)
        providerFuture.addListener({
            runCatching {
                val provider = providerFuture.get()
                val selector = if (useFrontCamera && provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)) {
                    CameraSelector.DEFAULT_FRONT_CAMERA
                } else if (provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) {
                    CameraSelector.DEFAULT_BACK_CAMERA
                } else {
                    CameraSelector.DEFAULT_FRONT_CAMERA
                }

                val preview = Preview.Builder().build().also { p ->
                    previewView?.let { pv -> p.surfaceProvider = pv.surfaceProvider }
                }
                val capture = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .setJpegQuality(78)
                    .build()

                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                    .also { ia ->
                        ia.setAnalyzer(cameraExecutor) { proxy ->
                            analyzeFrameForMotion(proxy)
                        }
                    }

                val recorder = Recorder.Builder()
                    .setQualitySelector(QualitySelector.from(Quality.HD))
                    .build()
                val videoCap = VideoCapture.withOutput(recorder)

                provider.unbindAll()
                if (previewView != null) {
                    provider.bindToLifecycle(lifecycleOwner, selector, preview, capture, analysis, videoCap)
                } else {
                    provider.bindToLifecycle(lifecycleOwner, selector, capture, analysis, videoCap)
                }

                imageCapture = capture
                videoCapture = videoCap
                refreshPreStopBufferCount()
                _state.value = _state.value.copy(
                    cameraBound = true,
                    useFrontCamera = useFrontCamera,
                    statusDetail = "CameraX live (${if (useFrontCamera) "Front Cabin" else "Rear/Windshield"} HD)"
                )
            }.onFailure { err ->
                Log.w(TAG, "CameraX bind failed: ${err.message}")
                _state.value = _state.value.copy(
                    cameraBound = false,
                    statusDetail = "Camera unavailable on this device/emulator (${err.message})"
                )
            }
        }, ContextCompat.getMainExecutor(context))
    }

    fun captureSnapshot(prefix: String, onSaved: (File?) -> Unit) {
        val cap = imageCapture
        if (cap == null) {
            onSaved(null)
            return
        }
        val outFile = File(sentryMediaDir, "${prefix}_${System.currentTimeMillis()}.jpg")
        val options = ImageCapture.OutputFileOptions.Builder(outFile).build()
        cap.takePicture(
            options,
            cameraExecutor,
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    _state.value = _state.value.copy(lastCaptureFilePath = outFile.absolutePath)
                    onSaved(outFile)
                }

                override fun onError(exception: ImageCaptureException) {
                    Log.w(TAG, "Snapshot capture error: ${exception.message}")
                    onSaved(null)
                }
            }
        )
    }

    fun recordShortVideoClip(
        durationSeconds: Int,
        withAudio: Boolean,
        isTrafficStop: Boolean,
        saveToPreStopBuffer: Boolean = false
    ) {
        val vc = videoCapture ?: return
        if (activeRecording != null) return

        val dir = if (saveToPreStopBuffer) preStopBufferDir else sentryMediaDir
        val prefix = when {
            saveToPreStopBuffer -> "PRESTOP"
            isTrafficStop -> "TRAFFIC_STOP"
            else -> "SENTRY_THEFT"
        }
        val outFile = File(dir, "${prefix}_${System.currentTimeMillis()}.mp4")
        val outputOptions = FileOutputOptions.Builder(outFile).build()

        val hasAudioPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

        runCatching {
            var pending = vc.output.prepareRecording(context, outputOptions)
            if (withAudio && hasAudioPerm) {
                @Suppress("MissingPermission")
                pending = pending.withAudioEnabled()
            }
            activeRecording = pending.start(ContextCompat.getMainExecutor(context)) { event ->
                when (event) {
                    is VideoRecordEvent.Start -> {
                        _state.value = _state.value.copy(isRecordingVideo = true)
                    }
                    is VideoRecordEvent.Finalize -> {
                        activeRecording = null
                        _state.value = _state.value.copy(
                            isRecordingVideo = false,
                            lastCaptureFilePath = outFile.absolutePath
                        )
                        if (saveToPreStopBuffer) {
                            prunePreStopBufferTo5Segments()
                            refreshPreStopBufferCount()
                        } else if (!event.hasError() && outFile.exists() && outFile.length() > 0L) {
                            onVideoSegmentFinalized(outFile, isTrafficStop)
                        }
                    }
                }
            }

            scope.launch {
                delay(durationSeconds.coerceIn(5, 65) * 1000L)
                stopActiveVideoRecording()
            }
        }.onFailure { err ->
            Log.w(TAG, "Video recording error: ${err.message}")
            activeRecording = null
            _state.value = _state.value.copy(isRecordingVideo = false)
        }
    }

    fun startTrafficStopContinuousLoop() {
        rollingLoopJob?.cancel()
        startLiveAudioMeter()
        rollingLoopJob = scope.launch {
            while (isActive) {
                if (videoCapture != null && activeRecording == null) {
                    recordShortVideoClip(
                        durationSeconds = 15,
                        withAudio = true,
                        isTrafficStop = true,
                        saveToPreStopBuffer = false
                    )
                }
                delay(16_500L)
            }
        }
    }

    fun stopTrafficStopContinuousLoop() {
        rollingLoopJob?.cancel()
        rollingLoopJob = null
        stopActiveVideoRecording()
        stopLiveAudioMeter()
    }

    fun stopActiveVideoRecording() {
        runCatching { activeRecording?.stop() }
        activeRecording = null
    }

    suspend fun probeRtmpsTarget(rawUrl: String, isPrimary: Boolean): String = withContext(Dispatchers.IO) {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) {
            val status = "Not Configured"
            updateRtmpsStatus(isPrimary, status)
            return@withContext status
        }
        val result = runCatching {
            val uri = Uri.parse(trimmed)
            val scheme = uri.scheme?.lowercase().orEmpty()
            val host = uri.host.orEmpty()
            val port = if (uri.port > 0) uri.port else if (scheme == "rtmps") 443 else 1935
            if (host.isBlank() || (scheme != "rtmp" && scheme != "rtmps")) {
                "Invalid RTMP/RTMPS URL"
            } else {
                val start = System.currentTimeMillis()
                if (scheme == "rtmps") {
                    (SSLSocketFactory.getDefault().createSocket() as Socket).use { sock ->
                        sock.connect(InetSocketAddress(host, port), 5000)
                    }
                } else {
                    Socket().use { sock ->
                        sock.connect(InetSocketAddress(host, port), 5000)
                    }
                }
                val ms = System.currentTimeMillis() - start
                "Ingest Reachable ($host:$port • ${ms}ms)"
            }
        }.getOrElse { err ->
            "Ingest Unreachable (${err.message?.take(42) ?: "timeout"})"
        }
        updateRtmpsStatus(isPrimary, result)
        result
    }

    private fun updateRtmpsStatus(isPrimary: Boolean, status: String) {
        _state.value = if (isPrimary) {
            _state.value.copy(rtmpsPrimaryStatus = status)
        } else {
            _state.value.copy(rtmpsBackupStatus = status)
        }
    }

    private fun startLiveAudioMeter() {
        audioMeterJob?.cancel()
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            _state.value = _state.value.copy(liveAudioLevelDb = -60)
            return
        }
        audioMeterJob = scope.launch(Dispatchers.IO) {
            val sampleRate = 16000
            val bufSize = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(2048)
            var recorder: AudioRecord? = null
            try {
                @Suppress("MissingPermission")
                recorder = AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufSize
                )
                if (recorder.state != AudioRecord.STATE_INITIALIZED) return@launch
                recorder.startRecording()
                val pcm = ShortArray(bufSize / 2)
                while (isActive) {
                    val read = recorder.read(pcm, 0, pcm.size)
                    if (read > 0) {
                        var sumSq = 0.0
                        for (i in 0 until read) {
                            sumSq += pcm[i].toDouble() * pcm[i].toDouble()
                        }
                        val rms = sqrt(sumSq / read).coerceAtLeast(1.0)
                        val db = (20.0 * log10(rms / 32767.0)).toInt().coerceIn(-60, 0)
                        _state.value = _state.value.copy(liveAudioLevelDb = db)
                    }
                    delay(180L)
                }
            } catch (_: Exception) {
                // Emulator or mic locked by VideoCapture
            } finally {
                runCatching { recorder?.stop() }
                runCatching { recorder?.release() }
            }
        }
    }

    private fun stopLiveAudioMeter() {
        audioMeterJob?.cancel()
        audioMeterJob = null
        _state.value = _state.value.copy(liveAudioLevelDb = -60)
    }

    private fun analyzeFrameForMotion(proxy: ImageProxy) {
        try {
            if (!motionDetectionEnabled) return
            val yPlane = proxy.planes.firstOrNull() ?: return
            val buffer = yPlane.buffer
            val w = proxy.width
            val h = proxy.height
            val rowStride = yPlane.rowStride
            val cols = 8
            val rows = 6
            val grid = IntArray(cols * rows)

            for (gy in 0 until rows) {
                val py = ((gy + 0.5) * h / rows).toInt().coerceIn(0, h - 1)
                for (gx in 0 until cols) {
                    val px = ((gx + 0.5) * w / cols).toInt().coerceIn(0, w - 1)
                    val idx = py * rowStride + px
                    if (idx in 0 until buffer.limit()) {
                        grid[gy * cols + gx] = buffer.get(idx).toInt() and 0xFF
                    }
                }
            }

            val prev = previousLumaGrid
            previousLumaGrid = grid
            if (prev == null) return

            var diffSum = 0
            for (i in grid.indices) {
                diffSum += abs(grid[i] - prev[i])
            }
            val avgDiff = diffSum / grid.size.toDouble() // 0..255
            val scorePct = ((avgDiff / 45.0) * 100.0).toInt().coerceIn(0, 100)
            _state.value = _state.value.copy(motionScorePercent = scorePct)

            // Higher sensitivity (e.g. 85) -> lower trigger threshold (~15%)
            val threshold = (110 - motionSensitivity).coerceIn(12, 85)
            val now = System.currentTimeMillis()
            if (scorePct >= threshold && now - lastMotionAlertMs >= motionCooldownMs) {
                lastMotionAlertMs = now
                onMotionDetected(scorePct)
            }
        } finally {
            proxy.close()
        }
    }

    private fun prunePreStopBufferTo5Segments() {
        val files = preStopBufferDir.listFiles { f -> f.isFile && f.extension.equals("mp4", true) }
            ?.sortedByDescending { it.lastModified() } ?: return
        if (files.size > 5) {
            files.drop(5).forEach { runCatching { it.delete() } }
        }
    }

    fun release() {
        stopTrafficStopContinuousLoop()
        runCatching { cameraExecutor.shutdown() }
    }

    companion object {
        private const val TAG = "OverBoltCameraEngine"
    }
}
