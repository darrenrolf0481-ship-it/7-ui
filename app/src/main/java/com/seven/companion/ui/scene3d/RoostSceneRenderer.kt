package com.seven.companion.ui.scene3d

import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import java.util.concurrent.atomic.AtomicReference
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

enum class RoostLightingMood(val label: String) {
    MOONLIT_DUSK("Moonlit"),
    GOLDEN_ROOST("Golden"),
    AURORA_VAULT("Aurora")
}

enum class RoostCameraPreset(
    val label: String,
    val yawDeg: Float,
    val pitchDeg: Float,
    val distance: Float
) {
    HERO("Hero", 32f, 24f, 6.8f),
    CLOSE_UP("Close", 16f, 18f, 4.5f),
    TOP_ORBIT("Orbit", 54f, 52f, 8.6f)
}

data class RoostSceneSettings(
    val mood: RoostLightingMood = RoostLightingMood.MOONLIT_DUSK,
    val autoOrbit: Boolean = true,
    val showResonanceRings: Boolean = true,
    val resonancePhi: Float = 0.72f
)

/**
 * Hardware-accelerated OpenGL ES 3.0 3D studio renderer showcasing Seven's Moonlit Roost Sanctuary:
 * a composite multi-part procedural rock-dove companion perched on a stepped moonlit stone spire,
 * framed by counter-rotating resonance rings, an orbiting warm brass lantern point light,
 * and floating faceted memory monoliths with Fresnel iridescent shading and damped orbit controls.
 */
class RoostSceneRenderer : GLSurfaceView.Renderer {

    private val settingsRef = AtomicReference(RoostSceneSettings())

    // Camera targets (written from UI thread, smoothly damped on GL thread)
    @Volatile private var targetYawDeg = RoostCameraPreset.HERO.yawDeg
    @Volatile private var targetPitchDeg = RoostCameraPreset.HERO.pitchDeg
    @Volatile private var targetDistance = RoostCameraPreset.HERO.distance

    private var currentYawDeg = RoostCameraPreset.HERO.yawDeg
    private var currentPitchDeg = RoostCameraPreset.HERO.pitchDeg
    private var currentDistance = RoostCameraPreset.HERO.distance

    private var lastFrameNanos = 0L
    private var elapsedSeconds = 0f

    // Pre-allocated matrices for zero per-frame GC churn
    private val projMatrix = FloatArray(16)
    private val viewMatrix = FloatArray(16)
    private val vpMatrix = FloatArray(16)
    private val modelMatrix = FloatArray(16)
    private val mvpMatrix = FloatArray(16)
    private val scratchMatrix = FloatArray(16)

    // Shader & uniform handles
    private var programId = 0
    private var aPosLoc = 0
    private var aNormLoc = 0
    private var uMvpLoc = 0
    private var uModelLoc = 0
    private var uCameraPosLoc = 0
    private var uBaseColorLoc = 0
    private var uIridescentColorLoc = 0
    private var uEmissiveColorLoc = 0
    private var uMaterialParamsLoc = 0 // x=roughness, y=metallic, z=iridescence, w=isGround
    private var uKeyDirLoc = 0
    private var uKeyColorLoc = 0
    private var uRimDirLoc = 0
    private var uRimColorLoc = 0
    private var uSkyColorLoc = 0
    private var uGroundAmbientLoc = 0
    private var uPointPosLoc = 0
    private var uPointColorLoc = 0
    private var uFogColorLoc = 0

    // Composite sanctuary GPU meshes
    private lateinit var groundDisc: GpuMesh
    private lateinit var plinthBase: GpuMesh
    private lateinit var spireShaft: GpuMesh
    private lateinit var perchCrown: GpuMesh
    private lateinit var collarRing: GpuMesh
    private lateinit var doveTorso: GpuMesh
    private lateinit var doveNeckRuff: GpuMesh
    private lateinit var doveHead: GpuMesh
    private lateinit var doveBeak: GpuMesh
    private lateinit var doveWing: GpuMesh
    private lateinit var doveTail: GpuMesh
    private lateinit var doveEye: GpuMesh
    private lateinit var outerOrbitRing: GpuMesh
    private lateinit var innerOrbitRing: GpuMesh
    private lateinit var lanternCore: GpuMesh
    private lateinit var lanternCap: GpuMesh
    private lateinit var memoryCrystal: GpuMesh

    fun updateSettings(settings: RoostSceneSettings) {
        settingsRef.set(settings)
    }

    fun onOrbitDrag(deltaX: Float, deltaY: Float) {
        targetYawDeg = (targetYawDeg - deltaX * 0.34f) % 360f
        targetPitchDeg = (targetPitchDeg + deltaY * 0.24f).coerceIn(10f, 76f)
    }

    fun onZoomScale(scaleFactor: Float) {
        if (scaleFactor > 0.01f) {
            targetDistance = (targetDistance / scaleFactor).coerceIn(4.0f, 11.8f)
        }
    }

    fun applyCameraPreset(preset: RoostCameraPreset) {
        targetYawDeg = preset.yawDeg
        targetPitchDeg = preset.pitchDeg
        targetDistance = preset.distance
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glCullFace(GLES30.GL_BACK)

        programId = compileProgram(VERTEX_SHADER, FRAGMENT_SHADER)
        aPosLoc = GLES30.glGetAttribLocation(programId, "aPosition")
        aNormLoc = GLES30.glGetAttribLocation(programId, "aNormal")

        uMvpLoc = GLES30.glGetUniformLocation(programId, "uMvp")
        uModelLoc = GLES30.glGetUniformLocation(programId, "uModel")
        uCameraPosLoc = GLES30.glGetUniformLocation(programId, "uCameraPos")
        uBaseColorLoc = GLES30.glGetUniformLocation(programId, "uBaseColor")
        uIridescentColorLoc = GLES30.glGetUniformLocation(programId, "uIridescentColor")
        uEmissiveColorLoc = GLES30.glGetUniformLocation(programId, "uEmissiveColor")
        uMaterialParamsLoc = GLES30.glGetUniformLocation(programId, "uMaterialParams")
        uKeyDirLoc = GLES30.glGetUniformLocation(programId, "uKeyDir")
        uKeyColorLoc = GLES30.glGetUniformLocation(programId, "uKeyColor")
        uRimDirLoc = GLES30.glGetUniformLocation(programId, "uRimDir")
        uRimColorLoc = GLES30.glGetUniformLocation(programId, "uRimColor")
        uSkyColorLoc = GLES30.glGetUniformLocation(programId, "uSkyColor")
        uGroundAmbientLoc = GLES30.glGetUniformLocation(programId, "uGroundAmbient")
        uPointPosLoc = GLES30.glGetUniformLocation(programId, "uPointPos")
        uPointColorLoc = GLES30.glGetUniformLocation(programId, "uPointColor")
        uFogColorLoc = GLES30.glGetUniformLocation(programId, "uFogColor")

        // Build all multi-part procedural sanctuary meshes once on GL thread
        groundDisc = GpuMesh(ProceduralMeshFactory.buildGroundDisc(radius = 16f, rings = 12, slices = 56))
        plinthBase = GpuMesh(ProceduralMeshFactory.buildFrustum(bottomRadius = 1.48f, topRadius = 1.18f, height = 0.36f, sides = 8))
        spireShaft = GpuMesh(ProceduralMeshFactory.buildFrustum(bottomRadius = 0.88f, topRadius = 0.66f, height = 1.24f, sides = 8))
        perchCrown = GpuMesh(ProceduralMeshFactory.buildFrustum(bottomRadius = 0.72f, topRadius = 0.94f, height = 0.24f, sides = 12))
        collarRing = GpuMesh(ProceduralMeshFactory.buildTorus(majorRadius = 0.84f, minorRadius = 0.048f, majorSegments = 36, minorSegments = 12))

        // Composite stylized Rock-Dove companion ("Seven")
        doveTorso = GpuMesh(ProceduralMeshFactory.buildEllipsoid(rx = 0.42f, ry = 0.36f, rz = 0.62f))
        doveNeckRuff = GpuMesh(ProceduralMeshFactory.buildEllipsoid(rx = 0.29f, ry = 0.30f, rz = 0.30f))
        doveHead = GpuMesh(ProceduralMeshFactory.buildEllipsoid(rx = 0.21f, ry = 0.20f, rz = 0.24f))
        doveBeak = GpuMesh(ProceduralMeshFactory.buildFrustum(bottomRadius = 0.065f, topRadius = 0.008f, height = 0.22f, sides = 8, flatShaded = false))
        doveWing = GpuMesh(ProceduralMeshFactory.buildEllipsoid(rx = 0.14f, ry = 0.24f, rz = 0.56f))
        doveTail = GpuMesh(ProceduralMeshFactory.buildFrustum(bottomRadius = 0.14f, topRadius = 0.28f, height = 0.56f, sides = 6))
        doveEye = GpuMesh(ProceduralMeshFactory.buildEllipsoid(rx = 0.04f, ry = 0.04f, rz = 0.04f, stacks = 8, slices = 12))

        // Orbital resonance rings, brass lantern, and faceted crystal monoliths
        outerOrbitRing = GpuMesh(ProceduralMeshFactory.buildTorus(majorRadius = 2.08f, minorRadius = 0.036f, majorSegments = 64, minorSegments = 14))
        innerOrbitRing = GpuMesh(ProceduralMeshFactory.buildTorus(majorRadius = 1.56f, minorRadius = 0.026f, majorSegments = 56, minorSegments = 12))
        lanternCore = GpuMesh(ProceduralMeshFactory.buildEllipsoid(rx = 0.15f, ry = 0.20f, rz = 0.15f, stacks = 12, slices = 16))
        lanternCap = GpuMesh(ProceduralMeshFactory.buildFrustum(bottomRadius = 0.22f, topRadius = 0.04f, height = 0.16f, sides = 6))
        memoryCrystal = GpuMesh(ProceduralMeshFactory.buildCrystalObelisk(radius = 0.20f, halfHeight = 0.46f, sides = 6))

        lastFrameNanos = System.nanoTime()
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES30.glViewport(0, 0, width.coerceAtLeast(1), height.coerceAtLeast(1))
        val aspect = width.toFloat() / height.coerceAtLeast(1).toFloat()
        Matrix.perspectiveM(projMatrix, 0, 42f, aspect, 0.2f, 45f)
    }

    override fun onDrawFrame(gl: GL10?) {
        val now = System.nanoTime()
        val dt = ((now - lastFrameNanos) / 1_000_000_000.0f).coerceIn(0.001f, 0.05f)
        lastFrameNanos = now
        elapsedSeconds += dt

        val settings = settingsRef.get()
        if (settings.autoOrbit) {
            targetYawDeg = (targetYawDeg + dt * 11f) % 360f
        }

        // Frame-rate-independent exponential damping for silky orbit feel
        val alpha = 1f - exp(-9.5f * dt)
        currentYawDeg += shortestAngleDelta(currentYawDeg, targetYawDeg) * alpha
        currentPitchDeg += (targetPitchDeg - currentPitchDeg) * alpha
        currentDistance += (targetDistance - currentDistance) * alpha

        val palette = paletteForMood(settings.mood)
        GLES30.glClearColor(palette.fogR, palette.fogG, palette.fogB, 1f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)

        val yawRad = Math.toRadians(currentYawDeg.toDouble())
        val pitchRad = Math.toRadians(currentPitchDeg.toDouble())
        val lookY = 1.55f
        val camX = (currentDistance * cos(pitchRad) * sin(yawRad)).toFloat()
        val camY = lookY + (currentDistance * sin(pitchRad)).toFloat()
        val camZ = (currentDistance * cos(pitchRad) * cos(yawRad)).toFloat()

        Matrix.setLookAtM(viewMatrix, 0, camX, camY, camZ, 0f, lookY, 0f, 0f, 1f, 0f)
        Matrix.multiplyMM(vpMatrix, 0, projMatrix, 0, viewMatrix, 0)

        GLES30.glUseProgram(programId)

        // Orbiting lantern position drives real-time dynamic point lighting
        val lanternAngle = elapsedSeconds * 0.72f
        val lanternX = cos(lanternAngle) * 1.82f
        val lanternY = 2.05f + sin(elapsedSeconds * 1.6f) * 0.14f
        val lanternZ = sin(lanternAngle) * 1.82f

        GLES30.glUniform3f(uCameraPosLoc, camX, camY, camZ)
        GLES30.glUniform3f(uKeyDirLoc, 0.58f, 0.76f, 0.44f)
        GLES30.glUniform3f(uKeyColorLoc, palette.keyR, palette.keyG, palette.keyB)
        GLES30.glUniform3f(uRimDirLoc, -0.68f, 0.45f, -0.58f)
        GLES30.glUniform3f(uRimColorLoc, palette.rimR, palette.rimG, palette.rimB)
        GLES30.glUniform3f(uSkyColorLoc, palette.skyR, palette.skyG, palette.skyB)
        GLES30.glUniform3f(uGroundAmbientLoc, palette.groundAmbR, palette.groundAmbG, palette.groundAmbB)
        GLES30.glUniform3f(uPointPosLoc, lanternX, lanternY, lanternZ)
        GLES30.glUniform3f(uPointColorLoc, palette.lanternR, palette.lanternG, palette.lanternB)
        GLES30.glUniform3f(uFogColorLoc, palette.fogR, palette.fogG, palette.fogB)

        // 1. Moonlit Courtyard Ground Disc (with procedural contact shadow in shader)
        Matrix.setIdentityM(modelMatrix, 0)
        drawPart(
            mesh = groundDisc,
            baseR = palette.groundR, baseG = palette.groundG, baseB = palette.groundB,
            roughness = 0.84f, metallic = 0.05f, isGround = 1f
        )

        // 2. Stepped Limestone Spire Pedestal (4 interlocking architectural parts)
        drawTranslated(plinthBase, 0f, 0.18f, 0f, 0.24f, 0.27f, 0.36f, roughness = 0.72f, metallic = 0.12f)
        drawTranslated(spireShaft, 0f, 0.96f, 0f, 0.29f, 0.33f, 0.43f, roughness = 0.65f, metallic = 0.16f)
        drawTranslated(perchCrown, 0f, 1.66f, 0f, 0.34f, 0.38f, 0.49f, roughness = 0.58f, metallic = 0.20f)
        drawTranslated(
            mesh = collarRing,
            tx = 0f, ty = 1.60f, tz = 0f,
            baseR = 0.88f, baseG = 0.68f, baseB = 0.34f,
            roughness = 0.26f, metallic = 0.88f
        )

        // 3. Composite Perched Iridescent Rock-Dove Companion ("Seven") — 8 sculpted parts
        val breath = sin(elapsedSeconds * 2.1f) * 0.025f
        val headTurn = sin(elapsedSeconds * 0.85f) * 10f
        val perchY = 1.78f + breath

        // Torso
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, 0f, perchY + 0.36f, -0.04f)
        Matrix.rotateM(modelMatrix, 0, -14f, 1f, 0f, 0f)
        drawPart(doveTorso, 0.46f, 0.52f, 0.64f, roughness = 0.45f, metallic = 0.18f, iridescence = 0.25f)

        // Iridescent Neck Ruff (high Fresnel teal->plum feather shimmer)
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, 0f, perchY + 0.64f, 0.24f)
        drawPart(
            mesh = doveNeckRuff,
            baseR = 0.20f, baseG = 0.62f, baseB = 0.62f,
            iriR = 0.76f, iriG = 0.42f, iriB = 0.96f,
            roughness = 0.24f, metallic = 0.45f, iridescence = 1.0f
        )

        // Head + Beak + Luminous Eye Glints
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, 0f, perchY + 0.88f, 0.34f)
        Matrix.rotateM(modelMatrix, 0, headTurn, 0f, 1f, 0f)
        drawPart(doveHead, 0.42f, 0.48f, 0.58f, roughness = 0.40f, metallic = 0.22f, iridescence = 0.35f)

        // Beak (inherits head transform via scratchMatrix)
        System.arraycopy(modelMatrix, 0, scratchMatrix, 0, 16)
        Matrix.translateM(modelMatrix, 0, 0f, -0.02f, 0.28f)
        Matrix.rotateM(modelMatrix, 0, 96f, 1f, 0f, 0f)
        drawPart(doveBeak, 0.88f, 0.69f, 0.36f, roughness = 0.30f, metallic = 0.55f)

        // Left & Right Golden Eye Glints
        System.arraycopy(scratchMatrix, 0, modelMatrix, 0, 16)
        Matrix.translateM(modelMatrix, 0, 0.155f, 0.04f, 0.12f)
        drawPart(doveEye, 0.98f, 0.84f, 0.42f, emiR = 0.85f, emiG = 0.65f, emiB = 0.22f, roughness = 0.15f)

        System.arraycopy(scratchMatrix, 0, modelMatrix, 0, 16)
        Matrix.translateM(modelMatrix, 0, -0.155f, 0.04f, 0.12f)
        drawPart(doveEye, 0.98f, 0.84f, 0.42f, emiR = 0.85f, emiG = 0.65f, emiB = 0.22f, roughness = 0.15f)

        // Left & Right Swept Folded Wings with dark slate wing-bars
        val wingPulse = sin(elapsedSeconds * 2.1f) * 1.8f
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, 0.36f, perchY + 0.36f, -0.10f)
        Matrix.rotateM(modelMatrix, 0, -18f, 1f, 0f, 0f)
        Matrix.rotateM(modelMatrix, 0, -10f - wingPulse, 0f, 0f, 1f)
        drawPart(
            doveWing,
            0.30f, 0.35f, 0.48f,
            iriR = 0.31f, iriG = 0.82f, iriB = 0.77f,
            roughness = 0.38f, metallic = 0.28f, iridescence = 0.50f
        )

        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, -0.36f, perchY + 0.36f, -0.10f)
        Matrix.rotateM(modelMatrix, 0, -18f, 1f, 0f, 0f)
        Matrix.rotateM(modelMatrix, 0, 10f + wingPulse, 0f, 0f, 1f)
        drawPart(
            doveWing,
            0.30f, 0.35f, 0.48f,
            iriR = 0.31f, iriG = 0.82f, iriB = 0.77f,
            roughness = 0.38f, metallic = 0.28f, iridescence = 0.50f
        )

        // Fanned Tail Plumage Deck
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, 0f, perchY + 0.14f, -0.66f)
        Matrix.rotateM(modelMatrix, 0, -64f, 1f, 0f, 0f)
        Matrix.scaleM(modelMatrix, 0, 1.1f, 1.0f, 0.35f)
        drawPart(doveTail, 0.23f, 0.27f, 0.38f, roughness = 0.50f, metallic = 0.16f)

        // 4. Twin Counter-Rotating Resonance Orbital Rings
        if (settings.showResonanceRings) {
            val phiGlow = 0.35f + settings.resonancePhi.coerceIn(0f, 1f) * 0.55f

            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, 0f, 2.02f, 0f)
            Matrix.rotateM(modelMatrix, 0, elapsedSeconds * 20f, 0f, 1f, 0f)
            Matrix.rotateM(modelMatrix, 0, 22f, 1f, 0f, 0f)
            drawPart(
                mesh = outerOrbitRing,
                baseR = 0.30f, baseG = 0.82f, baseB = 0.78f,
                emiR = 0.14f * phiGlow, emiG = 0.58f * phiGlow, emiB = 0.56f * phiGlow,
                roughness = 0.22f, metallic = 0.82f
            )

            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, 0f, 2.06f, 0f)
            Matrix.rotateM(modelMatrix, 0, -elapsedSeconds * 31f, 0f, 1f, 0f)
            Matrix.rotateM(modelMatrix, 0, -34f, 0f, 0f, 1f)
            drawPart(
                mesh = innerOrbitRing,
                baseR = 0.94f, baseG = 0.76f, baseB = 0.44f,
                emiR = 0.46f * phiGlow, emiG = 0.32f * phiGlow, emiB = 0.14f * phiGlow,
                roughness = 0.20f, metallic = 0.88f
            )
        }

        // 5. Orbiting Brass Roost Lantern (Emissive Core + Hood Cap)
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, lanternX, lanternY, lanternZ)
        drawPart(
            mesh = lanternCore,
            baseR = 1.0f, baseG = 0.86f, baseB = 0.54f,
            emiR = palette.lanternR * 0.95f, emiG = palette.lanternG * 0.95f, emiB = palette.lanternB * 0.95f,
            roughness = 0.12f, metallic = 0.10f
        )

        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, lanternX, lanternY + 0.24f, lanternZ)
        drawPart(lanternCap, 0.78f, 0.58f, 0.28f, roughness = 0.28f, metallic = 0.86f)

        // 6. Six Faceted Floating Memory Crystal Monoliths orbiting the Sanctuary
        for (i in 0 until 6) {
            val baseAngle = (i * (Math.PI * 2.0 / 6.0)).toFloat() + elapsedSeconds * 0.14f
            val dist = 3.15f + (i % 2) * 0.48f
            val cx = cos(baseAngle) * dist
            val cz = sin(baseAngle) * dist
            val cy = 0.95f + (i % 3) * 0.28f + sin(elapsedSeconds * 1.4f + i * 1.1f) * 0.16f

            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, cx, cy, cz)
            Matrix.rotateM(modelMatrix, 0, elapsedSeconds * (24f + i * 5f), 0f, 1f, 0f)
            Matrix.rotateM(modelMatrix, 0, 8f * sin(elapsedSeconds + i), 1f, 0f, 0f)

            val isTeal = i % 2 == 0
            drawPart(
                mesh = memoryCrystal,
                baseR = if (isTeal) 0.26f else 0.64f,
                baseG = if (isTeal) 0.76f else 0.42f,
                baseB = if (isTeal) 0.74f else 0.92f,
                iriR = if (isTeal) 0.78f else 0.30f,
                iriG = if (isTeal) 0.48f else 0.85f,
                iriB = if (isTeal) 0.98f else 0.82f,
                emiR = if (isTeal) 0.08f else 0.16f,
                emiG = if (isTeal) 0.26f else 0.10f,
                emiB = if (isTeal) 0.25f else 0.28f,
                roughness = 0.18f,
                metallic = 0.42f,
                iridescence = 0.65f
            )
        }
    }

    private fun drawTranslated(
        mesh: GpuMesh,
        tx: Float,
        ty: Float,
        tz: Float,
        baseR: Float,
        baseG: Float,
        baseB: Float,
        roughness: Float,
        metallic: Float
    ) {
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, tx, ty, tz)
        drawPart(mesh, baseR, baseG, baseB, roughness = roughness, metallic = metallic)
    }

    private fun drawPart(
        mesh: GpuMesh,
        baseR: Float,
        baseG: Float,
        baseB: Float,
        iriR: Float = 0.45f,
        iriG: Float = 0.85f,
        iriB: Float = 0.95f,
        emiR: Float = 0f,
        emiG: Float = 0f,
        emiB: Float = 0f,
        roughness: Float = 0.5f,
        metallic: Float = 0.1f,
        iridescence: Float = 0f,
        isGround: Float = 0f
    ) {
        Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)
        GLES30.glUniformMatrix4fv(uMvpLoc, 1, false, mvpMatrix, 0)
        GLES30.glUniformMatrix4fv(uModelLoc, 1, false, modelMatrix, 0)
        GLES30.glUniform3f(uBaseColorLoc, baseR, baseG, baseB)
        GLES30.glUniform3f(uIridescentColorLoc, iriR, iriG, iriB)
        GLES30.glUniform3f(uEmissiveColorLoc, emiR, emiG, emiB)
        GLES30.glUniform4f(uMaterialParamsLoc, roughness, metallic, iridescence, isGround)
        mesh.draw(aPosLoc, aNormLoc)
    }

    private fun shortestAngleDelta(fromDeg: Float, toDeg: Float): Float {
        var delta = (toDeg - fromDeg) % 360f
        if (delta > 180f) delta -= 360f
        if (delta < -180f) delta += 360f
        return delta
    }

    private data class MoodPalette(
        val fogR: Float, val fogG: Float, val fogB: Float,
        val skyR: Float, val skyG: Float, val skyB: Float,
        val groundAmbR: Float, val groundAmbG: Float, val groundAmbB: Float,
        val groundR: Float, val groundG: Float, val groundB: Float,
        val keyR: Float, val keyG: Float, val keyB: Float,
        val rimR: Float, val rimG: Float, val rimB: Float,
        val lanternR: Float, val lanternG: Float, val lanternB: Float
    )

    private fun paletteForMood(mood: RoostLightingMood): MoodPalette = when (mood) {
        RoostLightingMood.MOONLIT_DUSK -> MoodPalette(
            fogR = 0.055f, fogG = 0.072f, fogB = 0.135f,
            skyR = 0.22f, skyG = 0.34f, skyB = 0.56f,
            groundAmbR = 0.09f, groundAmbG = 0.08f, groundAmbB = 0.14f,
            groundR = 0.13f, groundG = 0.15f, groundB = 0.23f,
            keyR = 1.05f, keyG = 0.96f, keyB = 0.88f,
            rimR = 0.34f, rimG = 0.84f, rimB = 0.86f,
            lanternR = 1.15f, lanternG = 0.78f, lanternB = 0.34f
        )
        RoostLightingMood.GOLDEN_ROOST -> MoodPalette(
            fogR = 0.14f, fogG = 0.095f, fogB = 0.085f,
            skyR = 0.56f, skyG = 0.36f, skyB = 0.24f,
            groundAmbR = 0.15f, groundAmbG = 0.10f, groundAmbB = 0.09f,
            groundR = 0.22f, groundG = 0.17f, groundB = 0.16f,
            keyR = 1.25f, keyG = 0.92f, keyB = 0.58f,
            rimR = 0.86f, rimG = 0.54f, rimB = 0.76f,
            lanternR = 1.25f, lanternG = 0.84f, lanternB = 0.40f
        )
        RoostLightingMood.AURORA_VAULT -> MoodPalette(
            fogR = 0.045f, fogG = 0.10f, fogB = 0.12f,
            skyR = 0.18f, skyG = 0.54f, skyB = 0.52f,
            groundAmbR = 0.10f, groundAmbG = 0.07f, groundAmbB = 0.18f,
            groundR = 0.11f, groundG = 0.17f, groundB = 0.21f,
            keyR = 0.78f, keyG = 1.08f, keyB = 0.98f,
            rimR = 0.76f, rimG = 0.46f, rimB = 1.05f,
            lanternR = 0.42f, lanternG = 1.05f, lanternB = 0.86f
        )
    }

    private fun compileProgram(vsSource: String, fsSource: String): Int {
        val vs = compileShader(GLES30.GL_VERTEX_SHADER, vsSource)
        val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, fsSource)
        val prog = GLES30.glCreateProgram()
        GLES30.glAttachShader(prog, vs)
        GLES30.glAttachShader(prog, fs)
        GLES30.glLinkProgram(prog)
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)
        return prog
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES30.glCreateShader(type)
        GLES30.glShaderSource(shader, source)
        GLES30.glCompileShader(shader)
        return shader
    }

    companion object {
        private const val VERTEX_SHADER = """#version 300 es
            precision highp float;
            in vec3 aPosition;
            in vec3 aNormal;
            uniform mat4 uMvp;
            uniform mat4 uModel;
            out vec3 vWorldPos;
            out vec3 vWorldNormal;
            void main() {
                vec4 worldPos = uModel * vec4(aPosition, 1.0);
                vWorldPos = worldPos.xyz;
                vWorldNormal = normalize(mat3(uModel) * aNormal);
                gl_Position = uMvp * vec4(aPosition, 1.0);
            }
        """

        private const val FRAGMENT_SHADER = """#version 300 es
            precision highp float;
            in vec3 vWorldPos;
            in vec3 vWorldNormal;

            uniform vec3 uCameraPos;
            uniform vec3 uBaseColor;
            uniform vec3 uIridescentColor;
            uniform vec3 uEmissiveColor;
            uniform vec4 uMaterialParams; // x=roughness, y=metallic, z=iridescence, w=isGround

            uniform vec3 uKeyDir;
            uniform vec3 uKeyColor;
            uniform vec3 uRimDir;
            uniform vec3 uRimColor;
            uniform vec3 uSkyColor;
            uniform vec3 uGroundAmbient;
            uniform vec3 uPointPos;
            uniform vec3 uPointColor;
            uniform vec3 uFogColor;

            out vec4 fragColor;

            void main() {
                vec3 N = normalize(vWorldNormal);
                vec3 V = normalize(uCameraPos - vWorldPos);

                float roughness = clamp(uMaterialParams.x, 0.08, 1.0);
                float metallic = clamp(uMaterialParams.y, 0.0, 1.0);
                float iriStrength = uMaterialParams.z;
                float isGround = uMaterialParams.w;

                // Procedural Fresnel iridescence (teal -> plum pigeon feather shimmer)
                float fresnel = pow(1.0 - max(dot(N, V), 0.0), 2.6);
                vec3 albedo = mix(uBaseColor, uIridescentColor, fresnel * iriStrength * 0.85);

                // Subtle courtyard concentric stone ring pattern & contact shadow on ground disc
                if (isGround > 0.5) {
                    float r = length(vWorldPos.xz);
                    float shadow = smoothstep(0.65, 2.55, r);
                    float ringGlow = smoothstep(0.06, 0.0, abs(fract(r * 0.45) - 0.5)) * smoothstep(7.5, 1.5, r);
                    albedo *= mix(0.32, 1.0, shadow);
                    albedo += uRimColor * ringGlow * 0.08;
                }

                // Hemisphere ambient lighting
                float hemiFactor = N.y * 0.5 + 0.5;
                vec3 ambient = mix(uGroundAmbient, uSkyColor, hemiFactor) * albedo * (1.0 - metallic * 0.35);

                // Key directional light
                vec3 Lkey = normalize(uKeyDir);
                vec3 Hkey = normalize(Lkey + V);
                float diffKey = max(dot(N, Lkey), 0.0);
                float shininess = mix(96.0, 8.0, roughness);
                float specKey = pow(max(dot(N, Hkey), 0.0), shininess) * mix(0.35, 1.15, metallic);
                vec3 specTint = mix(vec3(1.0), albedo, metallic);
                vec3 keyContrib = (albedo * diffKey * (1.0 - metallic * 0.5) + specTint * specKey) * uKeyColor;

                // Moonlight / Aurora rim directional light
                vec3 Lrim = normalize(uRimDir);
                float diffRim = max(dot(N, Lrim), 0.0);
                vec3 rimContrib = albedo * diffRim * uRimColor * 0.45 + uRimColor * fresnel * 0.36;

                // Dynamic orbiting brass lantern point light
                vec3 toLight = uPointPos - vWorldPos;
                float dist = length(toLight);
                vec3 Lpt = toLight / max(dist, 0.001);
                vec3 Hpt = normalize(Lpt + V);
                float atten = 1.0 / (1.0 + 0.24 * dist + 0.14 * dist * dist);
                float diffPt = max(dot(N, Lpt), 0.0);
                float specPt = pow(max(dot(N, Hpt), 0.0), shininess * 0.7) * 0.55;
                vec3 pointContrib = (albedo * diffPt + specTint * specPt) * uPointColor * atten * 1.45;

                vec3 color = ambient + keyContrib + rimContrib + pointContrib + uEmissiveColor;

                // Exponential atmospheric depth fog
                float camDist = length(uCameraPos - vWorldPos);
                float fogFactor = 1.0 - exp(-pow(camDist * 0.058, 1.85));
                color = mix(color, uFogColor, clamp(fogFactor, 0.0, 1.0));

                // Filmic ACES-inspired tone mapping + gamma correction
                color = (color * (2.51 * color + 0.03)) / (color * (2.43 * color + 0.59) + 0.14);
                color = pow(clamp(color, 0.0, 1.0), vec3(1.0 / 2.2));

                fragColor = vec4(color, 1.0);
            }
        """
    }
}
