package com.seven.companion.sensors

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Base64
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.seven.companion.network.EistTtsClient
import com.seven.companion.network.PiperTtsClient
import com.seven.companion.security.DiagnosticAction
import com.seven.companion.security.DiagnosticLog
import com.seven.companion.security.EncryptedSettingsManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class DeviceStatusReading(
    val batteryPercent: Int?,
    val isCharging: Boolean?,
    val ambientLightLux: Float?,
    val pressureHpa: Float?,
    val orientationPitchDeg: Float?,
    val orientationRollDeg: Float?
) {
    fun toSummaryText(): String = buildString {
        append("battery=")
        append(batteryPercent?.let { "$it%" } ?: "unavailable")
        append(", charging=")
        append(isCharging ?: "unknown")
        append(", light_lux=")
        append(ambientLightLux?.let { "%.1f".format(Locale.US, it) } ?: "unavailable")
        append(", pressure_hpa=")
        append(pressureHpa?.let { "%.1f".format(Locale.US, it) } ?: "unavailable")
        append(", pitch_deg=")
        append(orientationPitchDeg?.let { "%.1f".format(Locale.US, it) } ?: "unavailable")
        append(", roll_deg=")
        append(orientationRollDeg?.let { "%.1f".format(Locale.US, it) } ?: "unavailable")
    }
}

data class CoarseLocationReading(
    val latitudeRounded: Double,
    val longitudeRounded: Double
) {
    fun toSummaryText(): String =
        "coarse_lat=%.2f, coarse_lon=%.2f (~1 km accuracy)".format(Locale.US, latitudeRounded, longitudeRounded)
}

data class InMemoryCameraSnapshot(
    val base64Jpeg: String,
    val width: Int,
    val height: Int
)

class PhoneSensorsManager(
    private val context: Context,
    private val settings: EncryptedSettingsManager,
    private val diagnosticLog: DiagnosticLog,
    private val piperTtsClient: PiperTtsClient? = null,
    private val eistTtsClient: EistTtsClient? = null,
    private val bioStateProvider: () -> BioVoiceSnapshot = { BiometricVoiceStateBus.current() }
) {

    /**
     * 1. Device Status: reads battery, light, orientation, pressure once and unregisters immediately.
     */
    suspend fun readDeviceStatusOnce(): Result<DeviceStatusReading> {
        val snap = settings.state.value
        PhoneSensorsPolicy.requireSensorEnabled(snap.sensorDeviceStatusEnabled, "device_status")
            .onFailure {
                diagnosticLog.record(DiagnosticAction.SENSOR_DEVICE, false)
                return Result.failure(it)
            }

        return try {
            val reading = withContext(Dispatchers.Default) {
                val batteryIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
                val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
                val pct = if (level >= 0 && scale > 0) (level * 100) / scale else null
                val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
                val charging = if (status == -1) null else (
                    status == BatteryManager.BATTERY_STATUS_CHARGING ||
                        status == BatteryManager.BATTERY_STATUS_FULL
                    )

                val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
                val light = sensorManager?.let { readSingleSensor(it, Sensor.TYPE_LIGHT)?.firstOrNull() }
                val pressure = sensorManager?.let { readSingleSensor(it, Sensor.TYPE_PRESSURE)?.firstOrNull() }
                val rotVec = sensorManager?.let { readSingleSensor(it, Sensor.TYPE_ROTATION_VECTOR) }

                var pitchDeg: Float? = null
                var rollDeg: Float? = null
                if (rotVec != null && rotVec.size >= 3) {
                    val rotMat = FloatArray(9)
                    val orient = FloatArray(3)
                    SensorManager.getRotationMatrixFromVector(rotMat, rotVec)
                    SensorManager.getOrientation(rotMat, orient)
                    pitchDeg = Math.toDegrees(orient[1].toDouble()).toFloat()
                    rollDeg = Math.toDegrees(orient[2].toDouble()).toFloat()
                }

                DeviceStatusReading(
                    batteryPercent = pct,
                    isCharging = charging,
                    ambientLightLux = light,
                    pressureHpa = pressure,
                    orientationPitchDeg = pitchDeg,
                    orientationRollDeg = rollDeg
                )
            }
            diagnosticLog.record(DiagnosticAction.SENSOR_DEVICE, true)
            Result.success(reading)
        } catch (e: TimeoutCancellationException) {
            diagnosticLog.record(DiagnosticAction.SENSOR_DEVICE, false)
            Result.failure(e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            diagnosticLog.record(DiagnosticAction.SENSOR_DEVICE, false)
            Result.failure(e)
        }
    }

    private suspend fun readSingleSensor(manager: SensorManager, sensorType: Int): FloatArray? {
        val sensor = manager.getDefaultSensor(sensorType) ?: return null
        return withTimeoutOrNull(1500L) {
            suspendCancellableCoroutine { cont ->
                val listener = object : SensorEventListener {
                    override fun onSensorChanged(event: SensorEvent) {
                        manager.unregisterListener(this)
                        if (cont.isActive) cont.resume(event.values.copyOf())
                    }

                    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
                }
                val registered = manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_NORMAL)
                if (!registered) {
                    manager.unregisterListener(listener)
                    if (cont.isActive) cont.resume(null)
                }
                cont.invokeOnCancellation {
                    manager.unregisterListener(listener)
                }
            }
        }
    }

    /**
     * 2. Coarse Location: ACCESS_COARSE_LOCATION only, 10s timeout, rounded to 2 decimals (~1 km).
     * Never stored or logged.
     */
    @SuppressLint("MissingPermission")
    suspend fun readCoarseLocationOnce(): Result<CoarseLocationReading> {
        val snap = settings.state.value
        PhoneSensorsPolicy.requireSensorEnabled(snap.sensorCoarseLocationEnabled, "coarse_location")
            .onFailure {
                diagnosticLog.record(DiagnosticAction.SENSOR_LOCATION, false)
                return Result.failure(it)
            }

        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            diagnosticLog.record(DiagnosticAction.SENSOR_LOCATION, false)
            return Result.failure(SecurityException("Coarse location permission not granted."))
        }

        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return Result.failure(IllegalStateException("LocationManager unavailable."))

        return try {
            val location = withTimeout(PhoneSensorsPolicy.LOCATION_TIMEOUT_MS) {
                requestSingleCoarseFix(lm)
            }
            val reading = CoarseLocationReading(
                latitudeRounded = PhoneSensorsPolicy.roundCoarseCoordinate(location.latitude),
                longitudeRounded = PhoneSensorsPolicy.roundCoarseCoordinate(location.longitude)
            )
            diagnosticLog.record(DiagnosticAction.SENSOR_LOCATION, true)
            Result.success(reading)
        } catch (e: TimeoutCancellationException) {
            diagnosticLog.record(DiagnosticAction.SENSOR_LOCATION, false)
            Result.failure(e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            diagnosticLog.record(DiagnosticAction.SENSOR_LOCATION, false)
            Result.failure(e)
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun requestSingleCoarseFix(lm: LocationManager): Location {
        val provider = when {
            lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && lm.isProviderEnabled(LocationManager.FUSED_PROVIDER) ->
                LocationManager.FUSED_PROVIDER
            lm.isProviderEnabled(LocationManager.PASSIVE_PROVIDER) -> LocationManager.PASSIVE_PROVIDER
            else -> throw IllegalStateException("No coarse location provider enabled.")
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return suspendCancellableCoroutine { cont ->
                val cancellationSignal = android.os.CancellationSignal()
                cont.invokeOnCancellation { cancellationSignal.cancel() }
                lm.getCurrentLocation(
                    provider,
                    cancellationSignal,
                    ContextCompat.getMainExecutor(context)
                ) { loc ->
                    if (loc != null && cont.isActive) {
                        cont.resume(loc)
                    } else if (cont.isActive) {
                        val fallback = lm.getLastKnownLocation(provider)
                        if (fallback != null) {
                            cont.resume(fallback)
                        } else {
                            cont.resumeWithException(IllegalStateException("Coarse location unavailable."))
                        }
                    }
                }
            }
        }

        return suspendCancellableCoroutine { cont ->
            val listener = object : LocationListener {
                override fun onLocationChanged(loc: Location) {
                    lm.removeUpdates(this)
                    if (cont.isActive) cont.resume(loc)
                }

                @Deprecated("Deprecated in Java")
                override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit

                override fun onProviderEnabled(provider: String) = Unit

                override fun onProviderDisabled(provider: String) = Unit
            }
            @Suppress("DEPRECATION")
            lm.requestSingleUpdate(provider, listener, Looper.getMainLooper())
            cont.invokeOnCancellation { lm.removeUpdates(listener) }
        }
    }

    /**
     * 3. Speech / TTS: 1..400 chars.
     * Hybrid routing priority:
     * 1) Éist Cloud API (OpenAI-compatible natural voice) when enabled & keyed, with biometric speed/volume.
     * 2) Piper Local Neural TTS server when enabled.
     * 3) "Living Voice" on-device Android TextToSpeech with chunked streaming + live Biometric State-Modulation.
     * Releases MediaPlayer / TextToSpeech and deletes temporary audio files strictly in finally.
     */
    suspend fun speakOnce(rawText: String): Result<Unit> {
        val snap = settings.state.value
        PhoneSensorsPolicy.requireSensorEnabled(snap.sensorSpeechTtsEnabled, "speech_tts")
            .onFailure {
                diagnosticLog.record(DiagnosticAction.SENSOR_TTS, false)
                return Result.failure(it)
            }

        val validated = PhoneSensorsPolicy.validateTtsText(rawText).getOrElse {
            diagnosticLog.record(DiagnosticAction.SENSOR_TTS, false)
            return Result.failure(it)
        }

        val liveVocalParams = if (snap.biometricVoiceModulationEnabled) {
            BiometricVoiceModulator.modulate(bioStateProvider(), chunkIndex = 0)
        } else {
            VocalParameters.NEUTRAL
        }

        // Layer 1: Primary Cloud Bridge — Éist API
        if (snap.eistTtsEnabled && snap.hasEistTtsApiKey && eistTtsClient != null) {
            val eistResult = eistTtsClient.synthesizeSpeech(
                rawBaseUrl = snap.eistTtsEndpoint,
                apiKey = settings.getEistTtsApiKey(),
                text = validated,
                model = snap.eistTtsModel,
                voice = snap.eistTtsVoice,
                speed = liveVocalParams.speechRate,
                responseFormat = EistTtsClient.DEFAULT_FORMAT
            )
            if (eistResult.isSuccess) {
                val audio = eistResult.getOrThrow()
                val playResult = playAudioBytesOnce(
                    audioBytes = audio.bytes,
                    extension = audio.format,
                    volume = liveVocalParams.volume
                )
                if (playResult.isSuccess) {
                    diagnosticLog.record(DiagnosticAction.SENSOR_TTS, true)
                    return Result.success(Unit)
                }
                if (!snap.eistTtsFallbackToLivingVoice) {
                    diagnosticLog.record(DiagnosticAction.SENSOR_TTS, false)
                    return playResult
                }
            } else if (!snap.eistTtsFallbackToLivingVoice) {
                diagnosticLog.record(DiagnosticAction.SENSOR_TTS, false)
                val errMsg = eistResult.exceptionOrNull()?.message ?: "Éist TTS unavailable."
                return Result.failure(IllegalStateException("Éist TTS failed: $errMsg"))
            }
        }

        // Layer 2: Optional Local Piper Neural TTS Server
        if (snap.piperTtsEnabled && piperTtsClient != null) {
            val piperResult = piperTtsClient.synthesizeWav(
                rawBaseUrl = snap.piperTtsEndpoint,
                text = validated,
                voiceKey = snap.piperTtsVoice.takeIf { it.isNotBlank() },
                lengthScale = snap.piperTtsLengthScale
            )
            if (piperResult.isSuccess) {
                val playResult = playAudioBytesOnce(
                    audioBytes = piperResult.getOrThrow(),
                    extension = "wav",
                    volume = liveVocalParams.volume
                )
                if (playResult.isSuccess) {
                    diagnosticLog.record(DiagnosticAction.SENSOR_TTS, true)
                    return Result.success(Unit)
                }
                if (!snap.piperTtsFallbackToDevice) {
                    diagnosticLog.record(DiagnosticAction.SENSOR_TTS, false)
                    return playResult
                }
            } else if (!snap.piperTtsFallbackToDevice) {
                diagnosticLog.record(DiagnosticAction.SENSOR_TTS, false)
                val errMsg = piperResult.exceptionOrNull()?.message ?: "Piper TTS server unreachable."
                return Result.failure(IllegalStateException("Piper TTS failed: $errMsg"))
            }
        }

        // Layer 3: Sovereign "Living Voice" — Chunked Streaming Android TTS + Biometric State-Modulation
        return speakWithLivingDeviceTtsOnce(
            validated = validated,
            biometricModulationEnabled = snap.biometricVoiceModulationEnabled
        )
    }

    private suspend fun playAudioBytesOnce(
        audioBytes: ByteArray,
        extension: String = "mp3",
        volume: Float = 1.0f
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val safeExt = extension.lowercase().takeIf { it in setOf("mp3", "wav", "ogg", "opus") } ?: "mp3"
        val tempFile = File(context.cacheDir, "seven_tts_${UUID.randomUUID()}.$safeExt")
        var player: MediaPlayer? = null
        try {
            tempFile.writeBytes(audioBytes)
            val clampedVol = volume.coerceIn(0.1f, 1.0f)
            withTimeout(45_000L) {
                suspendCancellableCoroutine<Unit> { cont ->
                    val mp = MediaPlayer()
                    player = mp
                    mp.setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    mp.setDataSource(tempFile.absolutePath)
                    mp.setVolume(clampedVol, clampedVol)
                    mp.setOnCompletionListener {
                        if (cont.isActive) cont.resume(Unit)
                    }
                    mp.setOnErrorListener { _, what, extra ->
                        if (cont.isActive) {
                            cont.resumeWithException(
                                IllegalStateException("TTS audio playback error ($what/$extra).")
                            )
                        }
                        true
                    }
                    mp.prepare()
                    mp.start()
                    cont.invokeOnCancellation {
                        runCatching { if (mp.isPlaying) mp.stop() }
                        runCatching { mp.release() }
                    }
                }
            }
            Result.success(Unit)
        } catch (e: TimeoutCancellationException) {
            Result.failure(IllegalStateException("TTS audio playback timed out.", e))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            runCatching {
                player?.let { mp ->
                    if (mp.isPlaying) mp.stop()
                    mp.release()
                }
            }
            runCatching { tempFile.delete() }
        }
    }

    private suspend fun speakWithLivingDeviceTtsOnce(
        validated: String,
        biometricModulationEnabled: Boolean
    ): Result<Unit> {
        val chunks = BiometricVoiceModulator.chunkForStreaming(validated)
        if (chunks.isEmpty()) return Result.success(Unit)

        val ttsRef = AtomicReference<TextToSpeech?>(null)
        return try {
            // TextToSpeech requires a Looper on the creating thread; pin engine lifecycle to Main.
            withContext(Dispatchers.Main) {
                withTimeout(45_000L) {
                    val engine = suspendCancellableCoroutine<TextToSpeech> { cont ->
                        lateinit var created: TextToSpeech
                        created = TextToSpeech(context.applicationContext) { status ->
                            val active = ttsRef.get() ?: runCatching { created }.getOrNull()
                            if (status != TextToSpeech.SUCCESS || active == null) {
                                if (cont.isActive) cont.resumeWithException(IllegalStateException("TTS init failed."))
                            } else if (cont.isActive) {
                                cont.resume(active)
                            }
                        }
                        ttsRef.set(created)
                        cont.invokeOnCancellation {
                            val active = ttsRef.getAndSet(null)
                            runCatching { active?.stop() }
                            runCatching { active?.shutdown() }
                        }
                    }

                    // Stream chunks sequentially, re-sampling live CNS state on each chunk so voice breathes.
                    for ((index, chunkText) in chunks.withIndex()) {
                        val boundary = BiometricVoiceModulator.detectBoundary(chunkText)
                        val params = if (biometricModulationEnabled) {
                            BiometricVoiceModulator.modulate(
                                rawSnapshot = bioStateProvider(),
                                chunkIndex = index,
                                boundary = boundary
                            )
                        } else {
                            VocalParameters.NEUTRAL
                        }
                        engine.setSpeechRate(params.speechRate)
                        engine.setPitch(params.pitch)
                        val bundle = Bundle().apply {
                            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, params.volume)
                        }
                        val utteranceId = "seven_chunk_${index}_${UUID.randomUUID()}"
                        val queueMode = if (index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD

                        suspendCancellableCoroutine<Unit> { cont ->
                            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                                override fun onStart(id: String?) = Unit
                                override fun onDone(id: String?) {
                                    if (id == utteranceId && cont.isActive) cont.resume(Unit)
                                }

                                @Deprecated("Deprecated in Java")
                                override fun onError(id: String?) {
                                    if (id == utteranceId && cont.isActive) {
                                        cont.resumeWithException(IllegalStateException("TTS chunk playback error."))
                                    }
                                }
                            })
                            val res = engine.speak(chunkText, queueMode, bundle, utteranceId)
                            if (res != TextToSpeech.SUCCESS && cont.isActive) {
                                cont.resumeWithException(IllegalStateException("TTS speak call failed."))
                            }
                            cont.invokeOnCancellation {
                                runCatching { engine.stop() }
                            }
                        }

                        if (index < chunks.lastIndex && biometricModulationEnabled && params.interChunkPauseMs > 0L) {
                            delay(params.interChunkPauseMs)
                        }
                    }
                }
            }
            diagnosticLog.record(DiagnosticAction.SENSOR_TTS, true)
            Result.success(Unit)
        } catch (e: TimeoutCancellationException) {
            diagnosticLog.record(DiagnosticAction.SENSOR_TTS, false)
            Result.failure(IllegalStateException("Living Voice TTS playback timed out.", e))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            diagnosticLog.record(DiagnosticAction.SENSOR_TTS, false)
            Result.failure(e)
        } finally {
            val engine = ttsRef.getAndSet(null)
            try { engine?.stop() } catch (_: Exception) {}
            try { engine?.shutdown() } catch (_: Exception) {}
        }
    }

    /**
     * 4. Camera Snapshot: USER-BUTTON-TRIGGERED ONLY (NEVER exposed as a model tool).
     * Uses CameraX ImageCapture strictly in memory via ImageProxy, downscaled <= 1024 px long side,
     * zero disk or gallery writes, unbinds camera in finally.
     */
    suspend fun captureCameraSnapshotInMemory(
        lifecycleOwner: LifecycleOwner
    ): Result<InMemoryCameraSnapshot> {
        val snap = settings.state.value
        PhoneSensorsPolicy.requireSensorEnabled(snap.sensorCameraSnapshotEnabled, "camera_snapshot")
            .onFailure {
                diagnosticLog.record(DiagnosticAction.SENSOR_CAMERA, false)
                return Result.failure(it)
            }

        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            diagnosticLog.record(DiagnosticAction.SENSOR_CAMERA, false)
            return Result.failure(SecurityException("Camera permission not granted."))
        }

        var cameraProvider: ProcessCameraProvider? = null
        var boundCapture: ImageCapture? = null
        val executor = Executors.newSingleThreadExecutor()
        return try {
            val provider = suspendCancellableCoroutine<ProcessCameraProvider> { cont ->
                val future = ProcessCameraProvider.getInstance(context)
                future.addListener({
                    try {
                        if (cont.isActive) cont.resume(future.get())
                    } catch (e: Exception) {
                        if (cont.isActive) cont.resumeWithException(e)
                    }
                }, ContextCompat.getMainExecutor(context))
            }
            cameraProvider = provider

            val imageCapture = ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                .build()

            withContext(Dispatchers.Main) {
                val selector = if (provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) {
                    CameraSelector.DEFAULT_BACK_CAMERA
                } else {
                    CameraSelector.DEFAULT_FRONT_CAMERA
                }
                provider.bindToLifecycle(lifecycleOwner, selector, imageCapture)
                boundCapture = imageCapture
            }

            val proxy = suspendCancellableCoroutine<ImageProxy> { cont ->
                imageCapture.takePicture(
                    executor,
                    object : ImageCapture.OnImageCapturedCallback() {
                        override fun onCaptureSuccess(image: ImageProxy) {
                            if (cont.isActive) cont.resume(image) else image.close()
                        }

                        override fun onError(exception: ImageCaptureException) {
                            if (cont.isActive) cont.resumeWithException(exception)
                        }
                    }
                )
            }

            val result = withContext(Dispatchers.Default) {
                try {
                    encodeImageProxyInMemory(proxy)
                } finally {
                    proxy.close()
                }
            }

            diagnosticLog.record(DiagnosticAction.SENSOR_CAMERA, true)
            Result.success(result)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            diagnosticLog.record(DiagnosticAction.SENSOR_CAMERA, false)
            Result.failure(e)
        } finally {
            try {
                withContext(NonCancellable + Dispatchers.Main.immediate) {
                    try {
                        boundCapture?.let { cameraProvider?.unbind(it) }
                    } catch (_: Exception) {
                    }
                }
            } finally {
                executor.shutdown()
            }
        }
    }

    /**
     * Captures a single frame strictly in memory from an already-bound CameraX ImageCapture
     * (used by the interactive CameraCaptureScreen preview). Enforces the exact same sensor switch,
     * CAMERA permission check, <= 1024 px downscale, zero-disk-write guarantee, and closed-code
     * diagnostic logging. User-button-triggered only — NEVER exposed as a model tool.
     */
    suspend fun captureFromImageCaptureInMemory(
        imageCapture: ImageCapture
    ): Result<InMemoryCameraSnapshot> {
        val snap = settings.state.value
        PhoneSensorsPolicy.requireSensorEnabled(snap.sensorCameraSnapshotEnabled, "camera_snapshot")
            .onFailure {
                diagnosticLog.record(DiagnosticAction.SENSOR_CAMERA, false)
                return Result.failure(it)
            }

        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            diagnosticLog.record(DiagnosticAction.SENSOR_CAMERA, false)
            return Result.failure(SecurityException("Camera permission not granted."))
        }

        val executor = Executors.newSingleThreadExecutor()
        return try {
            val proxy = suspendCancellableCoroutine<ImageProxy> { cont ->
                imageCapture.takePicture(
                    executor,
                    object : ImageCapture.OnImageCapturedCallback() {
                        override fun onCaptureSuccess(image: ImageProxy) {
                            if (cont.isActive) cont.resume(image) else image.close()
                        }

                        override fun onError(exception: ImageCaptureException) {
                            if (cont.isActive) cont.resumeWithException(exception)
                        }
                    }
                )
            }

            val result = withContext(Dispatchers.Default) {
                try {
                    encodeImageProxyInMemory(proxy)
                } finally {
                    proxy.close()
                }
            }

            diagnosticLog.record(DiagnosticAction.SENSOR_CAMERA, true)
            Result.success(result)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            diagnosticLog.record(DiagnosticAction.SENSOR_CAMERA, false)
            Result.failure(e)
        } finally {
            executor.shutdown()
        }
    }

    private fun encodeImageProxyInMemory(proxy: ImageProxy): InMemoryCameraSnapshot {
        val jpegBytes = jpegBytesFromProxy(proxy)
        val decoded = BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size)
            ?: throw IllegalStateException("Could not decode camera frame in memory.")

        val rotation = proxy.imageInfo.rotationDegrees
        val rotated = if (rotation != 0) {
            val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
            Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true).also {
                if (it !== decoded) decoded.recycle()
            }
        } else {
            decoded
        }

        val (targetW, targetH) = PhoneSensorsPolicy.computeDownscaleDimensions(
            rotated.width,
            rotated.height,
            PhoneSensorsPolicy.MAX_CAMERA_LONG_SIDE_PX
        )
        val scaled = if (targetW != rotated.width || targetH != rotated.height) {
            Bitmap.createScaledBitmap(rotated, targetW, targetH, true).also {
                if (it !== rotated) rotated.recycle()
            }
        } else {
            rotated
        }

        val out = ByteArrayOutputStream()
        try {
            scaled.compress(Bitmap.CompressFormat.JPEG, 82, out)
            val b64 = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
            return InMemoryCameraSnapshot(base64Jpeg = b64, width = scaled.width, height = scaled.height)
        } finally {
            scaled.recycle()
        }
    }

    /**
     * Extracts JPEG bytes from the ImageProxy. ImageCapture normally delivers
     * [ImageFormat.JPEG] in plane 0; [ImageFormat.YUV_420_888] is converted via
     * NV21 + [YuvImage] so the pipeline never silently encodes a wrong plane.
     */
    private fun jpegBytesFromProxy(proxy: ImageProxy): ByteArray {
        return when (proxy.format) {
            ImageFormat.JPEG -> {
                val buffer = proxy.planes[0].buffer
                val bytes = ByteArray(buffer.remaining())
                buffer.get(bytes)
                bytes
            }
            ImageFormat.YUV_420_888 -> yuv420ToJpegBytes(proxy)
            else -> throw IllegalStateException("Unsupported camera image format: ${proxy.format}")
        }
    }

    private fun yuv420ToJpegBytes(proxy: ImageProxy): ByteArray {
        val width = proxy.width
        val height = proxy.height
        val yPlane = proxy.planes[0]
        val uPlane = proxy.planes[1]
        val vPlane = proxy.planes[2]

        val chromaWidth = (width + 1) / 2
        val chromaHeight = (height + 1) / 2
        val nv21 = ByteArray(width * height + 2 * chromaWidth * chromaHeight)
        var pos = 0

        val yBuffer = yPlane.buffer
        for (row in 0 until height) {
            val rowStart = row * yPlane.rowStride
            for (col in 0 until width) {
                nv21[pos++] = yBuffer.get(rowStart + col * yPlane.pixelStride)
            }
        }

        val uBuffer = uPlane.buffer
        val vBuffer = vPlane.buffer
        for (row in 0 until chromaHeight) {
            for (col in 0 until chromaWidth) {
                nv21[pos++] = vBuffer.get(row * vPlane.rowStride + col * vPlane.pixelStride)
                nv21[pos++] = uBuffer.get(row * uPlane.rowStride + col * uPlane.pixelStride)
            }
        }

        val yuvImage = YuvImage(nv21, ImageFormat.NV21, width, height, null)
        val out = ByteArrayOutputStream()
        yuvImage.compressToJpeg(Rect(0, 0, width, height), 90, out)
        return out.toByteArray()
    }
}
