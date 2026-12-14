package com.seven.companion.avatar

import com.seven.companion.sensors.HapticPulsePattern
import com.seven.companion.sensors.HapticPulsePolicy
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory

enum class AvatarMode { PORTRAIT, GEOMETRIC }

enum class PortraitStyle { FLOWING, STRUCTURED, ETHEREAL, CYBER }

enum class HairStyle { LONG_WAVE, SLEEK_BOB, HIGH_PONY, SHORT_CROP, BRAIDED_CROWN }

enum class AvatarAttire { TACTICAL_COLLAR, CYBER_JACKET, ETHEREAL_DRAPE, MINIMAL_TURTLENECK }

enum class GeometricForm { CRYSTAL, ORB, STAR, HEX, PULSE_RING }

enum class AvatarMood { CALM, FOCUSED, WARM, CURIOUS, ALERT, MYSTIC }

enum class AvatarPalette { NEON_CYAN, COSMIC_VIOLET, AMBER_PULSE, EMERALD_VOID, CRIMSON_SYNTH, SILVER_LUNAR }

enum class AvatarAura { NONE, HALO_RING, ORBIT_PARTICLES, SOLAR_FLARE, PRISM_SHIELD }

data class AvatarConfig(
    val mode: AvatarMode = AvatarMode.PORTRAIT,
    val portraitStyle: PortraitStyle = PortraitStyle.CYBER,
    val hairStyle: HairStyle = HairStyle.LONG_WAVE,
    val attire: AvatarAttire = AvatarAttire.CYBER_JACKET,
    val geometricForm: GeometricForm = GeometricForm.CRYSTAL,
    val mood: AvatarMood = AvatarMood.CALM,
    val palette: AvatarPalette = AvatarPalette.NEON_CYAN,
    val aura: AvatarAura = AvatarAura.HALO_RING,
    val energy: Float = 0.55f,
    val phi: Float = 0.50f
) {
    fun clamped(): AvatarConfig = copy(
        energy = if (energy.isFinite()) energy.coerceIn(0f, 1f) else 0.55f,
        phi = if (phi.isFinite()) phi.coerceIn(0f, 1f) else 0.50f
    )

    companion object {
        private val moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
        private val adapter = moshi.adapter(AvatarConfig::class.java)

        fun toJson(config: AvatarConfig): String = adapter.toJson(config.clamped())

        fun fromJson(json: String): AvatarConfig {
            if (json.isBlank()) return AvatarConfig()
            return try {
                adapter.fromJson(json)?.clamped() ?: AvatarConfig()
            } catch (_: Exception) {
                AvatarConfig()
            }
        }
    }
}

data class AvatarDirectiveResult(
    val cleanedText: String,
    val config: AvatarConfig,
    val directiveFound: Boolean,
    val applied: Boolean,
    val requestedHaptic: HapticPulsePattern? = null
)

object AvatarDirectiveParser {

    private val DIRECTIVE_REGEX = Regex("""\[\[\s*avatar\s*:\s*([^\]]*)\]\]""", RegexOption.IGNORE_CASE)
    private val PAIR_REGEX = Regex("""([A-Za-z_]+)\s*=\s*([A-Za-z0-9_.\-]+)""")

    fun parseAndStrip(
        rawText: String,
        current: AvatarConfig,
        allowAiControl: Boolean
    ): AvatarDirectiveResult {
        val matches = DIRECTIVE_REGEX.findAll(rawText).toList()
        if (matches.isEmpty()) {
            return AvatarDirectiveResult(
                cleanedText = rawText,
                config = current.clamped(),
                directiveFound = false,
                applied = false,
                requestedHaptic = null
            )
        }

        val cleaned = DIRECTIVE_REGEX.replace(rawText, "")
            .replace(Regex("""[ \t]+\n"""), "\n")
            .replace(Regex("""\n{3,}"""), "\n\n")
            .trim()

        if (!allowAiControl) {
            return AvatarDirectiveResult(
                cleanedText = cleaned,
                config = current.clamped(),
                directiveFound = true,
                applied = false,
                requestedHaptic = null
            )
        }

        var next = current.clamped()
        var anyApplied = false
        var requestedHaptic: HapticPulsePattern? = null

        for (match in matches) {
            val payload = match.groupValues[1]
            for (pair in PAIR_REGEX.findAll(payload)) {
                val key = pair.groupValues[1].lowercase()
                val rawVal = pair.groupValues[2].trim()
                val enumKey = rawVal.uppercase().replace('-', '_')

                when (key) {
                    "mode" -> parseEnum<AvatarMode>(enumKey)?.let { next = next.copy(mode = it); anyApplied = true }
                    "style", "portrait_style" -> parseEnum<PortraitStyle>(enumKey)?.let {
                        next = next.copy(portraitStyle = it, mode = AvatarMode.PORTRAIT)
                        anyApplied = true
                    }
                    "hair", "hairstyle", "hair_style" -> parseEnum<HairStyle>(enumKey)?.let {
                        next = next.copy(hairStyle = it)
                        anyApplied = true
                    }
                    "attire", "outfit" -> parseEnum<AvatarAttire>(enumKey)?.let {
                        next = next.copy(attire = it)
                        anyApplied = true
                    }
                    "form", "shape", "geometric", "geometric_form" -> parseEnum<GeometricForm>(enumKey)?.let {
                        next = next.copy(geometricForm = it, mode = AvatarMode.GEOMETRIC)
                        anyApplied = true
                    }
                    "mood" -> parseEnum<AvatarMood>(enumKey)?.let { next = next.copy(mood = it); anyApplied = true }
                    "palette", "color" -> parseEnum<AvatarPalette>(enumKey)?.let {
                        next = next.copy(palette = it)
                        anyApplied = true
                    }
                    "aura" -> parseEnum<AvatarAura>(enumKey)?.let { next = next.copy(aura = it); anyApplied = true }
                    "energy" -> rawVal.toFloatOrNull()?.takeIf { it.isFinite() }?.let { parsed ->
                        next = next.copy(energy = parsed.coerceIn(0f, 1f))
                        anyApplied = true
                    }
                    "phi", "resonance" -> rawVal.toFloatOrNull()?.takeIf { it.isFinite() }?.let { parsed ->
                        next = next.copy(phi = parsed.coerceIn(0f, 1f))
                        anyApplied = true
                    }
                    "haptic", "pulse" -> HapticPulsePolicy.parsePattern(rawVal)?.let { pattern ->
                        requestedHaptic = pattern
                    }
                }
            }
        }

        return AvatarDirectiveResult(
            cleanedText = cleaned,
            config = next.clamped(),
            directiveFound = true,
            applied = anyApplied,
            requestedHaptic = requestedHaptic
        )
    }

    private inline fun <reified T : Enum<T>> parseEnum(value: String): T? =
        enumValues<T>().firstOrNull { it.name == value }
}
