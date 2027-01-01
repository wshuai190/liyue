package com.wshuai.liyue.player

import android.content.Context
import android.content.SharedPreferences
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.util.Log
import com.wshuai.liyue.tr
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** One equalizer band as the device reports it. Levels are in millibels (100 mB = 1 dB). */
data class EqBand(val centerHz: Int, val levelMb: Int, val minMb: Int, val maxMb: Int)

/** [id] is what gets saved; [name] is what the listener sees, in the interface language. */
data class EqPreset(val id: String) {
    val name: String get() = AudioEffects.nameOf(id)
}

data class AudioEffectsState(
    /** The equalizer is attached to the player and can be adjusted. */
    val available: Boolean = false,
    /** Not attached yet (the player is not running), as opposed to unsupported by the device. */
    val waiting: Boolean = true,
    /** Why it is unavailable, when the device refused it; show [reasonText]. */
    val reason: String? = null,
    val enabled: Boolean = false,
    val bands: List<EqBand> = emptyList(),
    val presets: List<EqPreset> = emptyList(),
    val presetId: String = AudioEffects.FLAT,
    val bassAvailable: Boolean = false,
    val bassStrength: Int = 0,
    val loudnessAvailable: Boolean = false,
    val loudnessGainMb: Int = 0,
) {
    val presetName: String get() = AudioEffects.nameOf(presetId)
    val reasonText: String? get() = when (reason) {
        AudioEffects.NO_BANDS -> tr("系统没有提供可调节的频段", "The system offers no adjustable bands")
        AudioEffects.REFUSED -> tr("系统拒绝创建音效", "The system refused to create the effect")
        else -> reason
    }
}

/**
 * Equalizer, bass boost and loudness for the player's audio session, using the platform's own
 * effects. Call everything from the main thread.
 */
object AudioEffects {
    const val CUSTOM = "custom"
    const val FLAT = "own:平直"
    internal const val NO_BANDS = "no adjustable bands"
    internal const val REFUSED = "effect refused"
    const val MAX_BASS = 1000
    const val MAX_LOUDNESS_MB = 1000

    private const val TAG = "LiyueEffects"
    private const val DEVICE = "device:"
    private const val OWN = "own:"
    private const val K_ENABLED = "enabled"
    private const val K_PRESET = "preset"
    private const val K_CUSTOM = "custom_levels"
    private const val K_BASS = "bass"
    private const val K_LOUDNESS = "loudness"

    private val _state = MutableStateFlow(AudioEffectsState())
    val state: StateFlow<AudioEffectsState> = _state.asStateFlow()

    private var prefs: SharedPreferences? = null
    private var sessionId = 0
    private var equalizer: Equalizer? = null
    private var bass: BassBoost? = null
    private var loudness: LoudnessEnhancer? = null

    /** Reads the saved choices so they can be shown before the player starts. Safe to repeat. */
    fun load(ctx: Context) {
        if (prefs != null) return
        val p = ctx.applicationContext.getSharedPreferences("audio_effects", Context.MODE_PRIVATE)
        prefs = p
        val id = p.getString(K_PRESET, FLAT) ?: FLAT
        _state.value = _state.value.copy(
            enabled = p.getBoolean(K_ENABLED, false),
            presetId = id,
            bassStrength = p.getInt(K_BASS, 0).coerceIn(0, MAX_BASS),
            loudnessGainMb = p.getInt(K_LOUDNESS, 0).coerceIn(0, MAX_LOUDNESS_MB),
        )
    }

    /** Attaches to the player's audio session; repeating the current session does nothing. */
    fun attach(ctx: Context, audioSessionId: Int) {
        load(ctx)
        if (audioSessionId == sessionId && equalizer != null) return
        release()
        // Session 0 is the whole device's output, which must not be touched.
        if (audioSessionId <= 0) return
        try {
            val eq = Equalizer(0, audioSessionId)
            equalizer = eq
            val range = eq.bandLevelRange
            val min = range[0].toInt()
            val max = range[1].toInt()
            val bands = (0 until eq.numberOfBands.toInt()).map { i ->
                EqBand(eq.getCenterFreq(i.toShort()) / 1000, 0, min, max)
            }
            if (bands.isEmpty() || min >= max) throw UnsupportedOperationException(NO_BANDS)
            sessionId = audioSessionId
            bass = attempt("bass boost") { BassBoost(0, audioSessionId) }
            loudness = attempt("loudness") { LoudnessEnhancer(audioSessionId) }
            _state.value = _state.value.copy(
                available = true, waiting = false, reason = null, bands = bands,
                presets = EqMath.curves.keys.map { EqPreset(OWN + it) } + devicePresets(eq) +
                    EqPreset(CUSTOM),
                bassAvailable = bass != null, loudnessAvailable = loudness != null,
            )
            applyPreset(_state.value.presetId)
            applyBass()
            applyLoudness()
            applyEnabled()
        } catch (e: RuntimeException) {
            Log.w(TAG, "equalizer unavailable", e)
            release()
            _state.value = _state.value.copy(waiting = false, reason = e.message ?: REFUSED)
        }
    }

    /** Frees the effects; saved settings stay and come back with the next [attach]. */
    fun release() {
        equalizer?.let { attempt("release") { it.release() } }
        bass?.let { attempt("release") { it.release() } }
        loudness?.let { attempt("release") { it.release() } }
        equalizer = null
        bass = null
        loudness = null
        sessionId = 0
        _state.value = _state.value.copy(
            available = false, waiting = true, reason = null, bands = emptyList(), presets = emptyList(),
            bassAvailable = false, loudnessAvailable = false,
        )
    }

    fun setEnabled(on: Boolean) {
        _state.value = _state.value.copy(enabled = on)
        prefs?.edit()?.putBoolean(K_ENABLED, on)?.apply()
        applyEnabled()
    }

    fun selectPreset(id: String) {
        if (equalizer == null) return
        applyPreset(id)
        prefs?.edit()?.putString(K_PRESET, _state.value.presetId)?.apply()
    }

    /** Moving one band turns the current sound into the custom setting. */
    fun setBandLevel(index: Int, levelMb: Int) {
        val eq = equalizer ?: return
        val bands = _state.value.bands
        val band = bands.getOrNull(index) ?: return
        val level = EqMath.clamp(levelMb, band.minMb, band.maxMb)
        if (level == band.levelMb) return
        attempt("band") { eq.setBandLevel(index.toShort(), level.toShort()) }
        val changed = bands.mapIndexed { i, b -> if (i == index) b.copy(levelMb = level) else b }
        _state.value = _state.value.copy(bands = changed, presetId = CUSTOM)
        prefs?.edit()
            ?.putString(K_PRESET, CUSTOM)
            ?.putString(K_CUSTOM, EqMath.encodeLevels(changed.map { it.levelMb }))
            ?.apply()
    }

    fun setBassStrength(strength: Int) {
        val value = strength.coerceIn(0, MAX_BASS)
        if (value == _state.value.bassStrength) return
        _state.value = _state.value.copy(bassStrength = value)
        prefs?.edit()?.putInt(K_BASS, value)?.apply()
        applyBass()
    }

    fun setLoudnessGain(gainMb: Int) {
        val value = gainMb.coerceIn(0, MAX_LOUDNESS_MB)
        if (value == _state.value.loudnessGainMb) return
        _state.value = _state.value.copy(loudnessGainMb = value)
        prefs?.edit()?.putInt(K_LOUDNESS, value)?.apply()
        applyLoudness()
    }

    /** Back to a neutral sound. The on/off switch and the saved custom levels are kept. */
    fun reset() {
        selectPreset(FLAT)
        setBassStrength(0)
        setLoudnessGain(0)
    }

    private fun applyPreset(wanted: String) {
        val eq = equalizer ?: return
        val now = _state.value
        // A saved preset can be missing after a system update.
        val preset = now.presets.firstOrNull { it.id == wanted } ?: EqPreset(FLAT)
        val levels: List<Int> = when {
            preset.id == CUSTOM -> EqMath.decodeLevels(prefs?.getString(K_CUSTOM, null), now.bands.size)
                ?: now.bands.map { it.levelMb }
            preset.id.startsWith(DEVICE) -> attempt("preset") {
                val raw = preset.id.removePrefix(DEVICE)
                val n = (0 until eq.numberOfPresets.toInt()).first { eq.getPresetName(it.toShort()) == raw }
                eq.usePreset(n.toShort())
                now.bands.indices.map { eq.getBandLevel(it.toShort()).toInt() }
            } ?: now.bands.map { 0 }
            else -> EqMath.levelsFor(EqMath.curves[preset.id.removePrefix(OWN)].orEmpty(), now.bands.map { it.centerHz })
        }
        val bands = now.bands.mapIndexed { i, b -> b.copy(levelMb = EqMath.clamp(levels[i], b.minMb, b.maxMb)) }
        bands.forEachIndexed { i, b ->
            attempt("band") { eq.setBandLevel(i.toShort(), b.levelMb.toShort()) }
        }
        _state.value = now.copy(bands = bands, presetId = preset.id)
    }

    private fun applyEnabled() {
        val on = _state.value.enabled
        equalizer?.let { attempt("enable") { it.setEnabled(on) } }
        applyBass()
        applyLoudness()
    }

    // At zero these two are switched off entirely, so they cannot colour the sound.
    private fun applyBass() {
        val fx = bass ?: return
        val s = _state.value
        attempt("bass boost") {
            fx.setStrength(s.bassStrength.toShort())
            fx.setEnabled(s.enabled && s.bassStrength > 0)
        }
    }

    private fun applyLoudness() {
        val fx = loudness ?: return
        val s = _state.value
        attempt("loudness") {
            fx.setTargetGain(s.loudnessGainMb)
            fx.setEnabled(s.enabled && s.loudnessGainMb > 0)
        }
    }

    private fun devicePresets(eq: Equalizer): List<EqPreset> = attempt("presets") {
        (0 until eq.numberOfPresets.toInt())
            .mapNotNull { eq.getPresetName(it.toShort())?.takeIf(String::isNotBlank) }
            .distinct()
            .map { EqPreset(DEVICE + it) }
    }.orEmpty()

    internal fun nameOf(id: String): String = when {
        id == CUSTOM -> tr("自定义", "Custom")
        id.startsWith(DEVICE) -> EqMath.deviceName(id.removePrefix(DEVICE))
        else -> EqMath.shownName(id.removePrefix(OWN))
    }

    /** Device effects can fail at any call (lost control, media server restart); never crash for it. */
    private inline fun <T> attempt(what: String, block: () -> T): T? = try {
        block()
    } catch (e: RuntimeException) {
        Log.w(TAG, "$what failed: ${e.message}")
        null
    }
}

/** The arithmetic behind the equalizer, free of Android classes. */
internal object EqMath {
    /** Own presets: frequency in Hz to gain in dB. The names are saved; [shownName] is for display. */
    val curves: Map<String, List<Pair<Int, Float>>> = linkedMapOf(
        "平直" to listOf(1000 to 0f),
        "低音增强" to listOf(60 to 6f, 150 to 4.5f, 400 to 1.5f, 1000 to 0f, 14000 to 0f),
        "人声增强" to listOf(60 to -2f, 230 to -0.5f, 910 to 2.5f, 2500 to 4f, 4500 to 2.5f, 14000 to 0f),
        "古风柔和" to listOf(60 to 1.5f, 230 to 2f, 910 to 1f, 3600 to 0f, 8000 to -1.5f, 14000 to -2f),
        "流行" to listOf(60 to -1f, 230 to 1.5f, 910 to 3f, 3600 to 1.5f, 14000 to -1f),
        "摇滚" to listOf(60 to 4.5f, 230 to 2f, 910 to -1f, 3600 to 2f, 14000 to 4f),
        "电子" to listOf(60 to 5f, 230 to 2.5f, 910 to -0.5f, 3600 to 1.5f, 14000 to 4.5f),
        "古典" to listOf(60 to 3f, 230 to 2f, 910 to -0.5f, 3600 to 1.5f, 14000 to 2.5f),
    )

    fun clamp(levelMb: Int, minMb: Int, maxMb: Int): Int = levelMb.coerceIn(minMb, maxMb)

    /**
     * Millibel level of [curve] (sorted by frequency) at each centre frequency. Interpolates over
     * log frequency, as pitch is heard; beyond either end the nearest point's gain holds.
     */
    fun levelsFor(curve: List<Pair<Int, Float>>, centersHz: List<Int>): List<Int> = centersHz.map { hz ->
        if (curve.isEmpty()) return@map 0
        val after = curve.indexOfFirst { it.first >= hz }
        val db = when (after) {
            -1 -> curve.last().second
            0 -> curve.first().second
            else -> {
                val (f0, g0) = curve[after - 1]
                val (f1, g1) = curve[after]
                val t = (ln(hz.toDouble()) - ln(f0.toDouble())) / (ln(f1.toDouble()) - ln(f0.toDouble()))
                g0 + (g1 - g0) * t.toFloat()
            }
        }
        (db * 100).roundToInt()
    }

    fun encodeLevels(levelsMb: List<Int>): String = levelsMb.joinToString(",")

    /** Null when the text is damaged or was saved for a different number of bands. */
    fun decodeLevels(text: String?, bandCount: Int): List<Int>? {
        val parts = text?.split(',') ?: return null
        val levels = parts.mapNotNull { it.trim().toIntOrNull() }
        return levels.takeIf { it.size == parts.size && it.size == bandCount }
    }

    /** 60 Hz, 1 kHz, 3.6 kHz, 14 kHz. */
    fun frequencyLabel(hz: Int): String {
        if (hz < 1000) return "$hz Hz"
        val tenths = (hz + 50) / 100
        return if (tenths % 10 == 0) "${tenths / 10} kHz" else "${tenths / 10}.${tenths % 10} kHz"
    }

    /** +3 dB, 0 dB, -1.5 dB. */
    fun decibelLabel(levelMb: Int): String {
        val tenths = (abs(levelMb) + 5) / 10
        val sign = if (tenths == 0) "" else if (levelMb > 0) "+" else "-"
        val number = if (tenths % 10 == 0) "${tenths / 10}" else "${tenths / 10}.${tenths % 10}"
        return "$sign$number dB"
    }

    /** A preset name from [curves] or [deviceName] in the interface language; unknown names stay as they are. */
    fun shownName(name: String): String = when (name) {
        "平直" -> tr("平直", "Flat")
        "低音增强" -> tr("低音增强", "Bass boost")
        "人声增强" -> tr("人声增强", "Vocal boost")
        "古风柔和" -> tr("古风柔和", "Soft traditional")
        "流行" -> tr("流行", "Pop")
        "摇滚" -> tr("摇滚", "Rock")
        "电子" -> tr("电子", "Electronic")
        "古典" -> tr("古典", "Classical")
        "标准" -> tr("标准", "Normal")
        "舞曲" -> tr("舞曲", "Dance")
        "民谣" -> tr("民谣", "Folk")
        "重金属" -> tr("重金属", "Heavy metal")
        "嘻哈" -> tr("嘻哈", "Hip hop")
        "爵士" -> tr("爵士", "Jazz")
        else -> name
    }

    /** Shown name for Android's stock presets; ones named like our own are marked. */
    fun deviceName(raw: String): String {
        val name = when (raw.trim().lowercase()) {
            "normal" -> "标准"
            "classical" -> "古典"
            "dance" -> "舞曲"
            "flat" -> "平直"
            "folk" -> "民谣"
            "heavy metal" -> "重金属"
            "hip hop" -> "嘻哈"
            "jazz" -> "爵士"
            "pop" -> "流行"
            "rock" -> "摇滚"
            else -> raw.trim()
        }
        val shown = shownName(name)
        return if (name in curves) tr("$shown（系统）", "$shown (system)") else shown
    }
}
