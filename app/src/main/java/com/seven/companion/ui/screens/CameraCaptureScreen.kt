package com.seven.companion.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FlashAuto
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.seven.companion.R
import com.seven.companion.sensors.InMemoryCameraSnapshot
import com.seven.companion.ui.SevenViewModel
import com.seven.companion.ui.theme.LocalSevenColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.roundToInt

/**
 * Interactive CameraX preview and in-memory capture screen.
 * Strictly honors Seven's privacy rules:
 * - Gated behind the user's Camera Snapshot toggle (OFF by default) and CAMERA runtime permission.
 * - Captures via ImageCapture.takePicture -> ImageProxy strictly in memory (<= 1024 px, zero disk writes).
 * - Unbinds CameraX use cases immediately on review or screen disposal.
 */
@Composable
fun CameraCaptureScreen(
    viewModel: SevenViewModel,
    onNavigateBack: () -> Unit,
    onSnapshotAttached: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()
    val settings by viewModel.settings.collectAsStateWithLifecycle()

    val colors = MaterialTheme.colorScheme
    val successColor = LocalSevenColors.current.success

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.CAMERA
            ) == PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        if (granted && !settings.sensorCameraSnapshotEnabled) {
            viewModel.setSensorCameraSnapshot(true)
        }
    }

    var lensFacing by remember { mutableIntStateOf(CameraSelector.LENS_FACING_BACK) }
    var flashMode by remember { mutableIntStateOf(ImageCapture.FLASH_MODE_OFF) }
    var canSwitchLens by remember { mutableStateOf(false) }
    var hasFlashUnit by remember { mutableStateOf(false) }
    var isCapturing by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var capturedSnapshot by remember { mutableStateOf<InMemoryCameraSnapshot?>(null) }
    var focusRingOffset by remember { mutableStateOf<Offset?>(null) }

    var cameraProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }

    val previewView = remember(context) {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    // Auto-hide tap-to-focus indicator
    LaunchedEffect(focusRingOffset) {
        if (focusRingOffset != null) {
            delay(1100L)
            focusRingOffset = null
        }
    }

    // Bind / unbind CameraX whenever permission, sensor toggle, lens, or review state changes
    val shouldRunPreview = settings.sensorCameraSnapshotEnabled &&
        hasCameraPermission &&
        capturedSnapshot == null

    LaunchedEffect(shouldRunPreview, lensFacing) {
        if (!shouldRunPreview) {
            cameraProvider?.unbindAll()
            boundCamera = null
            imageCapture = null
            return@LaunchedEffect
        }

        errorMessage = null
        try {
            val provider = cameraProvider ?: awaitCameraProvider(context).also {
                cameraProvider = it
            }

            val hasBack = provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)
            val hasFront = provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)
            canSwitchLens = hasBack && hasFront

            val resolvedSelector = when {
                lensFacing == CameraSelector.LENS_FACING_BACK && hasBack -> CameraSelector.DEFAULT_BACK_CAMERA
                lensFacing == CameraSelector.LENS_FACING_FRONT && hasFront -> CameraSelector.DEFAULT_FRONT_CAMERA
                hasBack -> {
                    lensFacing = CameraSelector.LENS_FACING_BACK
                    CameraSelector.DEFAULT_BACK_CAMERA
                }
                hasFront -> {
                    lensFacing = CameraSelector.LENS_FACING_FRONT
                    CameraSelector.DEFAULT_FRONT_CAMERA
                }
                else -> throw IllegalStateException("No camera hardware detected on this device.")
            }

            val previewUseCase = Preview.Builder().build().also {
                it.surfaceProvider = previewView.surfaceProvider
            }

            val captureUseCase = ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                .setFlashMode(flashMode)
                .build()

            provider.unbindAll()
            val camera = provider.bindToLifecycle(
                lifecycleOwner,
                resolvedSelector,
                previewUseCase,
                captureUseCase
            )
            boundCamera = camera
            imageCapture = captureUseCase
            hasFlashUnit = camera.cameraInfo.hasFlashUnit()
            if (!hasFlashUnit) {
                flashMode = ImageCapture.FLASH_MODE_OFF
            }
        } catch (e: Exception) {
            errorMessage = e.message ?: "Unable to start camera preview."
        }
    }

    // Keep flash mode synchronized without rebinding the camera session
    LaunchedEffect(flashMode, imageCapture) {
        imageCapture?.flashMode = flashMode
    }

    // Always release CameraX hardware when leaving this screen
    DisposableEffect(Unit) {
        onDispose {
            try {
                cameraProvider?.unbindAll()
            } catch (_: Exception) {
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
            .testTag("camera_capture_screen")
    ) {
        // Top HUD Header
        Surface(
            color = colors.surface,
            tonalElevation = 2.dp,
            modifier = Modifier
                .fillMaxWidth()
                .border(0.5.dp, colors.outline)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                IconButton(
                    onClick = onNavigateBack,
                    modifier = Modifier.testTag("camera_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.camera_back_desc),
                        tint = colors.primary
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.camera_screen_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.primary
                    )
                    Text(
                        text = stringResource(R.string.camera_screen_subtitle),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant
                    )
                }

                if (shouldRunPreview && hasFlashUnit) {
                    IconButton(
                        onClick = {
                            flashMode = when (flashMode) {
                                ImageCapture.FLASH_MODE_OFF -> ImageCapture.FLASH_MODE_AUTO
                                ImageCapture.FLASH_MODE_AUTO -> ImageCapture.FLASH_MODE_ON
                                else -> ImageCapture.FLASH_MODE_OFF
                            }
                        },
                        modifier = Modifier.testTag("camera_flash_button")
                    ) {
                        val (flashIcon, flashTint) = when (flashMode) {
                            ImageCapture.FLASH_MODE_ON -> Icons.Default.FlashOn to colors.tertiary
                            ImageCapture.FLASH_MODE_AUTO -> Icons.Default.FlashAuto to colors.primary
                            else -> Icons.Default.FlashOff to colors.onSurfaceVariant
                        }
                        Icon(
                            imageVector = flashIcon,
                            contentDescription = stringResource(R.string.camera_flash_desc),
                            tint = flashTint
                        )
                    }
                }

                if (shouldRunPreview && canSwitchLens) {
                    IconButton(
                        onClick = {
                            lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK) {
                                CameraSelector.LENS_FACING_FRONT
                            } else {
                                CameraSelector.LENS_FACING_BACK
                            }
                        },
                        modifier = Modifier.testTag("camera_switch_lens_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Cameraswitch,
                            contentDescription = stringResource(R.string.camera_switch_lens_desc),
                            tint = colors.primary
                        )
                    }
                }
            }
        }

        // Error Banner (if any)
        errorMessage?.let { err ->
            Surface(
                color = colors.surfaceVariant,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .border(1.dp, colors.error.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.error,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = { errorMessage = null },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Dismiss camera error",
                            tint = colors.error
                        )
                    }
                }
            }
        }

        // Main Content Area
        when {
            !settings.sensorCameraSnapshotEnabled -> {
                CameraGatePanel(
                    title = stringResource(R.string.camera_disabled_title),
                    body = stringResource(R.string.camera_disabled_body),
                    buttonText = stringResource(R.string.camera_enable_button),
                    buttonTestTag = "camera_enable_button",
                    onAction = {
                        if (hasCameraPermission) {
                            viewModel.setSensorCameraSnapshot(true)
                        } else {
                            permissionLauncher.launch(Manifest.permission.CAMERA)
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                )
            }

            !hasCameraPermission -> {
                CameraGatePanel(
                    title = stringResource(R.string.camera_permission_title),
                    body = stringResource(R.string.camera_permission_body),
                    buttonText = stringResource(R.string.camera_grant_permission_button),
                    buttonTestTag = "camera_grant_permission_button",
                    onAction = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                )
            }

            capturedSnapshot != null -> {
                val snap = capturedSnapshot!!
                CapturedSnapshotReview(
                    snapshot = snap,
                    successColor = successColor,
                    onRetake = { capturedSnapshot = null },
                    onAttach = {
                        viewModel.attachCapturedSnapshot(snap)
                        onSnapshotAttached()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                )
            }

            else -> {
                // Live CameraX Preview + Reticle Overlay
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(12.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .border(1.dp, colors.primary.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                        .background(Color.Black)
                        .pointerInput(boundCamera) {
                            detectTapGestures { tapOffset ->
                                focusRingOffset = tapOffset
                                val camera = boundCamera ?: return@detectTapGestures
                                val point = previewView.meteringPointFactory.createPoint(
                                    tapOffset.x,
                                    tapOffset.y
                                )
                                val action = FocusMeteringAction.Builder(point).build()
                                camera.cameraControl.startFocusAndMetering(action)
                            }
                        }
                ) {
                    AndroidView(
                        factory = { previewView },
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("camera_preview_view")
                    )

                    // Subtle tactical corner brackets
                    ViewfinderReticleOverlay(
                        accentColor = colors.primary.copy(alpha = 0.7f),
                        modifier = Modifier.fillMaxSize()
                    )

                    // Tap-to-focus indicator ring
                    focusRingOffset?.let { offset ->
                        val ringSizePx = with(LocalDensity.current) { 56.dp.toPx() }
                        Box(
                            modifier = Modifier
                                .offset {
                                    IntOffset(
                                        x = (offset.x - ringSizePx / 2f).roundToInt(),
                                        y = (offset.y - ringSizePx / 2f).roundToInt()
                                    )
                                }
                                .size(56.dp)
                                .border(1.5.dp, colors.tertiary, CircleShape)
                        )
                    }

                    // Lens & flash status pill
                    Surface(
                        color = colors.surface.copy(alpha = 0.78f),
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(12.dp)
                            .border(0.5.dp, colors.primary.copy(alpha = 0.45f), RoundedCornerShape(999.dp))
                    ) {
                        val lensLabel = if (lensFacing == CameraSelector.LENS_FACING_FRONT) "FRONT" else "REAR"
                        val flashLabel = when (flashMode) {
                            ImageCapture.FLASH_MODE_ON -> "FLASH ON"
                            ImageCapture.FLASH_MODE_AUTO -> "FLASH AUTO"
                            else -> "FLASH OFF"
                        }
                        Text(
                            text = "$lensLabel • $flashLabel",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.primary,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }

                    androidx.compose.animation.AnimatedVisibility(
                        visible = isCapturing,
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier.align(Alignment.Center)
                    ) {
                        Surface(
                            color = colors.surface.copy(alpha = 0.88f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.border(1.dp, colors.primary.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = colors.primary
                                )
                                Text(
                                    text = "CAPTURING IN MEMORY...",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.primary
                                )
                            }
                        }
                    }
                }

                // Bottom Shutter Bar
                Surface(
                    color = colors.surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(0.5.dp, colors.outline)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 16.dp, horizontal = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ShutterButton(
                            enabled = !isCapturing && imageCapture != null,
                            isCapturing = isCapturing,
                            accentColor = colors.primary,
                            onClick = {
                                val capture = imageCapture ?: return@ShutterButton
                                isCapturing = true
                                errorMessage = null
                                coroutineScope.launch {
                                    viewModel.captureFromPreview(capture).fold(
                                        onSuccess = { snapshot ->
                                            capturedSnapshot = snapshot
                                        },
                                        onFailure = { err ->
                                            errorMessage = err.message ?: "Capture failed."
                                        }
                                    )
                                    isCapturing = false
                                }
                            }
                        )
                        Text(
                            text = "Tap preview to focus • Tap shutter to capture in memory",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ShutterButton(
    enabled: Boolean,
    isCapturing: Boolean,
    accentColor: Color,
    onClick: () -> Unit
) {
    val shutterDescription = stringResource(R.string.camera_shutter_desc)
    val scale by animateFloatAsState(
        targetValue = if (isCapturing) 0.88f else 1f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = 420f),
        label = "shutter_scale"
    )

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(72.dp)
            .scale(scale)
            .clip(CircleShape)
            .border(3.dp, if (enabled) accentColor else accentColor.copy(alpha = 0.35f), CircleShape)
            .clickable(
                enabled = enabled,
                role = Role.Button,
                onClickLabel = shutterDescription,
                onClick = onClick
            )
            .semantics {
                contentDescription = shutterDescription
            }
            .testTag("camera_shutter_button")
    ) {
        Box(
            modifier = Modifier
                .size(54.dp)
                .background(
                    color = if (enabled) accentColor else accentColor.copy(alpha = 0.3f),
                    shape = CircleShape
                )
        )
    }
}

@Composable
private fun CapturedSnapshotReview(
    snapshot: InMemoryCameraSnapshot,
    successColor: Color,
    onRetake: () -> Unit,
    onAttach: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val previewBitmap: ImageBitmap? = remember(snapshot.base64Jpeg) {
        runCatching {
            val bytes = Base64.decode(snapshot.base64Jpeg, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
        }.getOrNull()
    }

    Column(
        modifier = modifier.padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .widthIn(max = 560.dp)
                .clip(RoundedCornerShape(14.dp))
                .border(1.dp, successColor.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
                .background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            if (previewBitmap != null) {
                Image(
                    bitmap = previewBitmap,
                    contentDescription = "Captured in-memory snapshot preview",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = Icons.Default.CameraAlt,
                    contentDescription = null,
                    tint = colors.onSurfaceVariant,
                    modifier = Modifier.size(48.dp)
                )
            }

            Surface(
                color = colors.surface.copy(alpha = 0.85f),
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(12.dp)
                    .border(0.5.dp, successColor.copy(alpha = 0.6f), RoundedCornerShape(999.dp))
            ) {
                Text(
                    text = "${snapshot.width} × ${snapshot.height} PX • IN-MEMORY ONLY",
                    style = MaterialTheme.typography.labelSmall,
                    color = successColor,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 560.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedButton(
                onClick = onRetake,
                modifier = Modifier
                    .weight(1f)
                    .height(50.dp)
                    .semantics(mergeDescendants = true) {}
                    .testTag("camera_retake_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.camera_retake))
            }

            Button(
                onClick = onAttach,
                modifier = Modifier
                    .weight(1f)
                    .height(50.dp)
                    .semantics(mergeDescendants = true) {}
                    .testTag("camera_attach_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.camera_attach_to_chat))
            }
        }
    }
}

@Composable
private fun CameraGatePanel(
    title: String,
    body: String,
    buttonText: String,
    buttonTestTag: String,
    onAction: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = modifier.padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = colors.surface,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp)
                .border(1.dp, colors.primary.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Security,
                    contentDescription = null,
                    tint = colors.primary,
                    modifier = Modifier.size(40.dp)
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.onSurface,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(4.dp))
                Button(
                    onClick = onAction,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag(buttonTestTag)
                ) {
                    Text(buttonText)
                }
            }
        }
    }
}

@Composable
private fun ViewfinderReticleOverlay(
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val margin = 20.dp.toPx()
        val bracket = 22.dp.toPx()
        val stroke = 2.dp.toPx()

        val w = size.width
        val h = size.height

        // Top-left
        drawLine(accentColor, Offset(margin, margin), Offset(margin + bracket, margin), stroke, StrokeCap.Round)
        drawLine(accentColor, Offset(margin, margin), Offset(margin, margin + bracket), stroke, StrokeCap.Round)
        // Top-right
        drawLine(accentColor, Offset(w - margin, margin), Offset(w - margin - bracket, margin), stroke, StrokeCap.Round)
        drawLine(accentColor, Offset(w - margin, margin), Offset(w - margin, margin + bracket), stroke, StrokeCap.Round)
        // Bottom-left
        drawLine(accentColor, Offset(margin, h - margin), Offset(margin + bracket, h - margin), stroke, StrokeCap.Round)
        drawLine(accentColor, Offset(margin, h - margin), Offset(margin, h - margin - bracket), stroke, StrokeCap.Round)
        // Bottom-right
        drawLine(accentColor, Offset(w - margin, h - margin), Offset(w - margin - bracket, h - margin), stroke, StrokeCap.Round)
        drawLine(accentColor, Offset(w - margin, h - margin), Offset(w - margin, h - margin - bracket), stroke, StrokeCap.Round)

        // Subtle center reticle dot
        drawCircle(
            color = accentColor.copy(alpha = 0.45f),
            radius = 12.dp.toPx(),
            center = Offset(w / 2f, h / 2f),
            style = Stroke(width = 1.dp.toPx())
        )
    }
}

private suspend fun awaitCameraProvider(context: android.content.Context): ProcessCameraProvider {
    return suspendCancellableCoroutine { cont ->
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener(
            {
                try {
                    if (cont.isActive) cont.resume(future.get())
                } catch (e: Exception) {
                    if (cont.isActive) cont.resumeWithException(e)
                }
            },
            ContextCompat.getMainExecutor(context)
        )
    }
}
