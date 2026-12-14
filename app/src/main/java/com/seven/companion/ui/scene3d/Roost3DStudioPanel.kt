package com.seven.companion.ui.scene3d

import android.opengl.GLSurfaceView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.seven.companion.ui.theme.LocalSevenColors

/**
 * Full-bleed interactive 3D studio scene showcasing Seven's Moonlit Roost Sanctuary
 * with touch orbit, two-finger pinch zoom, and a compact collapsible floating control dock.
 */
@Composable
fun Roost3DStudioPanel(
    resonancePhi: Float,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val pigeon = LocalSevenColors.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val renderer = remember { RoostSceneRenderer() }
    var glSurfaceView by remember { mutableStateOf<GLSurfaceView?>(null) }

    var mood by rememberSaveable { mutableStateOf(RoostLightingMood.MOONLIT_DUSK) }
    var autoOrbit by rememberSaveable { mutableStateOf(true) }
    var showRings by rememberSaveable { mutableStateOf(true) }
    var dockExpanded by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(mood, autoOrbit, showRings, resonancePhi) {
        renderer.updateSettings(
            RoostSceneSettings(
                mood = mood,
                autoOrbit = autoOrbit,
                showResonanceRings = showRings,
                resonancePhi = resonancePhi
            )
        )
    }

    DisposableEffect(lifecycleOwner, glSurfaceView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> glSurfaceView?.onResume()
                Lifecycle.Event.ON_PAUSE -> glSurfaceView?.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            glSurfaceView?.onPause()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .testTag("studio_3d_viewport")
    ) {
        // Full-bleed hardware-accelerated OpenGL ES 3.0 3D canvas
        AndroidView(
            factory = { ctx ->
                GLSurfaceView(ctx).apply {
                    setEGLContextClientVersion(3)
                    setEGLConfigChooser(8, 8, 8, 8, 16, 0)
                    setRenderer(renderer)
                    renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
                    glSurfaceView = this
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        if (pan.x != 0f || pan.y != 0f) {
                            autoOrbit = false
                            renderer.onOrbitDrag(pan.x, pan.y)
                        }
                        if (zoom != 1f) {
                            renderer.onZoomScale(zoom)
                        }
                    }
                }
        )

        // Subtle unobtrusive gesture hint pill (bottom-start)
        Surface(
            color = colors.surface.copy(alpha = 0.78f),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 14.dp, bottom = 14.dp)
                .border(0.8.dp, pigeon.iridescentTeal.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
        ) {
            Text(
                text = "Drag to orbit • Pinch to zoom",
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
            )
        }

        // Compact collapsible floating control dock (bottom-end, <= 15% viewport footprint)
        Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(14.dp)
        ) {
            AnimatedVisibility(
                visible = dockExpanded,
                enter = fadeIn() + slideInVertically(initialOffsetY = { it / 2 }),
                exit = fadeOut() + slideOutVertically(targetOffsetY = { it / 2 })
            ) {
                Surface(
                    color = colors.surface.copy(alpha = 0.88f),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .widthIn(max = 280.dp)
                        .border(1.dp, pigeon.iridescentTeal.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                        .testTag("studio_3d_control_dock")
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "ROOST 3D STUDIO",
                                style = MaterialTheme.typography.labelSmall,
                                color = pigeon.iridescentTeal
                            )
                            Spacer(Modifier.weight(1f))
                            IconButton(
                                onClick = {
                                    renderer.applyCameraPreset(RoostCameraPreset.HERO)
                                    autoOrbit = true
                                },
                                modifier = Modifier
                                    .size(32.dp)
                                    .testTag("studio_3d_reset_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = "Reset 3D camera",
                                    tint = pigeon.iridescentTeal,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            RoostLightingMood.entries.forEach { preset ->
                                FilterChip(
                                    selected = mood == preset,
                                    onClick = { mood = preset },
                                    label = {
                                        Text(
                                            text = preset.label,
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    },
                                    modifier = Modifier.testTag("studio_3d_mood_${preset.name.lowercase()}")
                                )
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            RoostCameraPreset.entries.forEach { cam ->
                                FilterChip(
                                    selected = false,
                                    onClick = { renderer.applyCameraPreset(cam) },
                                    label = {
                                        Text(
                                            text = cam.label,
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    }
                                )
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(
                                selected = autoOrbit,
                                onClick = { autoOrbit = !autoOrbit },
                                label = { Text("Auto-Orbit", style = MaterialTheme.typography.labelSmall) },
                                modifier = Modifier.testTag("studio_3d_auto_orbit_chip")
                            )
                            FilterChip(
                                selected = showRings,
                                onClick = { showRings = !showRings },
                                label = { Text("Rings", style = MaterialTheme.typography.labelSmall) },
                                modifier = Modifier.testTag("studio_3d_rings_chip")
                            )
                        }
                    }
                }
            }

            Surface(
                color = colors.surface.copy(alpha = 0.88f),
                shape = RoundedCornerShape(14.dp),
                onClick = { dockExpanded = !dockExpanded },
                modifier = Modifier
                    .border(1.dp, pigeon.iridescentPlum.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                    .testTag("studio_3d_dock_toggle")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Icon(
                        imageVector = if (dockExpanded) Icons.Default.Close else Icons.Default.Tune,
                        contentDescription = if (dockExpanded) "Collapse 3D controls" else "Expand 3D controls",
                        tint = pigeon.iridescentTeal,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = if (dockExpanded) "Hide" else "Controls",
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.onSurface
                    )
                }
            }
        }
    }
}
