package com.wshuai.liyue.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.wshuai.liyue.player.AudioEffects
import com.wshuai.liyue.player.AudioEffectsState
import com.wshuai.liyue.player.EqBand
import com.wshuai.liyue.player.EqMath
import com.wshuai.liyue.player.PlayerConnection
import com.wshuai.liyue.tr
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

private val SPEEDS = listOf(0.75f, 1f, 1.25f, 1.5f, 2f)
private val THUMB_RADIUS = 10.dp

/** 1x, 1.25x. */
private fun speedLabel(speed: Float): String {
    val hundredths = (speed * 100).roundToInt()
    val fraction = (hundredths % 100).toString().padStart(2, '0').trimEnd('0')
    return if (fraction.isEmpty()) "${hundredths / 100}x" else "${hundredths / 100}.${fraction}x"
}

/** Only the speed: the full player state changes all the time while music plays. */
@Composable
private fun currentSpeed(): Float {
    val speeds = remember { PlayerConnection.state.map { it.speed }.distinctUntilChanged() }
    val speed by speeds.collectAsStateWithLifecycle(initialValue = PlayerConnection.state.value.speed)
    return speed
}

@Composable
private fun effectsState(): AudioEffectsState {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { AudioEffects.load(ctx) }
    val state by AudioEffects.state.collectAsStateWithLifecycle()
    return state
}

/** Settings row that opens [EqualizerSheet]. */
@Composable
fun EqualizerEntryRow(onOpen: () -> Unit) {
    val s = effectsState()
    val speed = currentSpeed()
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onOpen)
            .heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(tr("均衡器与播放速度", "Equalizer and playback speed"))
            Text(
                "${if (s.enabled) s.presetName else tr("均衡器已关闭", "Equalizer off")} · ${speedLabel(speed)}",
                color = Muted, style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EqualizerSheet(onDismiss: () -> Unit) {
    val s = effectsState()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp),
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(tr("均衡器", "Equalizer"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                if (s.available) {
                    TextButton(onClick = AudioEffects::reset, enabled = s.enabled) { Text(tr("重置", "Reset")) }
                    Spacer(Modifier.width(8.dp))
                    Switch(
                        checked = s.enabled, onCheckedChange = AudioEffects::setEnabled,
                        modifier = Modifier.semantics { contentDescription = tr("启用均衡器", "Enable equalizer") },
                    )
                }
            }
            if (s.available) EqualizerControls(s) else Unavailable(s)

            Text(tr("播放速度", "Playback speed"), style = MaterialTheme.typography.titleMedium)
            SpeedControl(currentSpeed()) { PlayerConnection.setSpeed(it) }
        }
    }
}

/** Playback speed chips. Nothing is selected when the speed is not one of the choices. */
@Composable
fun SpeedControl(speed: Float, onSpeed: (Float) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SPEEDS.forEach { choice ->
            FilterChip(
                selected = abs(choice - speed) < 0.01f,
                onClick = { onSpeed(choice) },
                label = { Text(speedLabel(choice)) },
            )
        }
    }
}

@Composable
private fun Unavailable(s: AudioEffectsState) = Panel {
    if (s.waiting) {
        Text(tr("播放器还没有启动", "The player has not started yet"))
        Text(tr("开始播放一首歌后就可以调节均衡器", "Play a song to adjust the equalizer"), color = Muted, style = MaterialTheme.typography.bodySmall)
    } else {
        Text(tr("这台设备不支持均衡器", "This device does not support the equalizer"))
        s.reasonText?.let { Text(tr("原因：$it", "Reason: $it"), color = Muted, style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
private fun EqualizerControls(s: AudioEffectsState) {
    val presetList = rememberLazyListState(
        initialFirstVisibleItemIndex = s.presets.indexOfFirst { it.id == s.presetId }.coerceAtLeast(0),
    )
    LazyRow(state = presetList, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(s.presets, key = { it.id }) { preset ->
            FilterChip(
                selected = preset.id == s.presetId,
                enabled = s.enabled,
                onClick = { AudioEffects.selectPreset(preset.id) },
                label = { Text(preset.name) },
            )
        }
    }
    Panel {
        // Most devices have five bands, which share the width; longer rows scroll.
        val scrolls = s.bands.size > 6
        Row(if (scrolls) Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()) else Modifier.fillMaxWidth()) {
            s.bands.forEachIndexed { i, band ->
                BandSlider(
                    band, s.enabled, if (scrolls) Modifier.width(56.dp) else Modifier.weight(1f),
                ) { AudioEffects.setBandLevel(i, it) }
            }
        }
    }
    if (s.bassAvailable || s.loudnessAvailable) Panel {
        if (s.bassAvailable) {
            EffectSlider(tr("低音增强", "Bass boost"), "${s.bassStrength / 10}%", s.bassStrength, AudioEffects.MAX_BASS, s.enabled) {
                AudioEffects.setBassStrength(it)
            }
        }
        if (s.loudnessAvailable) {
            EffectSlider(
                tr("响度增益", "Loudness gain"), EqMath.decibelLabel(s.loudnessGainMb),
                s.loudnessGainMb, AudioEffects.MAX_LOUDNESS_MB, s.enabled,
            ) { AudioEffects.setLoudnessGain(it) }
            Text(
                tr("数值过高可能导致声音失真，请先调低音量再尝试", "High values may distort the sound. Lower the volume before trying them."),
                color = if (s.loudnessGainMb > 500) Danger else Muted, style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun Panel(content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxWidth().background(Surface1, RoundedCornerShape(24.dp)).padding(16.dp),
    content = content,
)

@Composable
private fun EffectSlider(name: String, shown: String, value: Int, max: Int, enabled: Boolean, onChange: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth()) {
        Text(name, Modifier.weight(1f))
        Text(shown, color = Muted, style = MaterialTheme.typography.bodyMedium)
    }
    Slider(
        value = value.toFloat(),
        // Steps of 1% / 0.1 dB.
        onValueChange = { onChange((it / 10).roundToInt() * 10) },
        valueRange = 0f..max.toFloat(),
        enabled = enabled,
        modifier = Modifier.semantics {
            contentDescription = name
            stateDescription = shown
        },
    )
}

/** Vertical slider for one band: drag from anywhere on it, or tap to jump. Moves in 0.5 dB steps. */
@Composable
private fun BandSlider(band: EqBand, enabled: Boolean, modifier: Modifier, onLevel: (Int) -> Unit) {
    val level by rememberUpdatedState(band.levelMb)
    val min = band.minMb
    val max = band.maxMb
    val change by rememberUpdatedState { raw: Float -> onLevel(((raw / 50).roundToInt() * 50).coerceIn(min, max)) }
    val frequency = EqMath.frequencyLabel(band.centerHz)
    val decibels = EqMath.decibelLabel(band.levelMb)
    val active = Accent
    val track = Surface3
    Column(modifier.alpha(if (enabled) 1f else 0.4f), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(decibels, style = MaterialTheme.typography.labelSmall, maxLines = 1)
        Canvas(
            Modifier.fillMaxWidth().height(180.dp).padding(vertical = 8.dp)
                .semantics {
                    contentDescription = frequency
                    stateDescription = decibels
                    progressBarRangeInfo = ProgressBarRangeInfo(band.levelMb.toFloat(), min.toFloat()..max.toFloat())
                    if (enabled) setProgress { change(it); true } else disabled()
                }
                .pointerInput(enabled, min, max) {
                    if (!enabled) return@pointerInput
                    val pad = THUMB_RADIUS.toPx()
                    detectTapGestures { at ->
                        change(max - (at.y - pad) / (size.height - 2 * pad) * (max - min))
                    }
                }
                .pointerInput(enabled, min, max) {
                    if (!enabled) return@pointerInput
                    val pad = THUMB_RADIUS.toPx()
                    var raw = 0f
                    detectVerticalDragGestures(onDragStart = { raw = level.toFloat() }) { pointer, dy ->
                        pointer.consume()
                        raw = (raw - dy / (size.height - 2 * pad) * (max - min)).coerceIn(min.toFloat(), max.toFloat())
                        change(raw)
                    }
                },
        ) {
            val pad = THUMB_RADIUS.toPx()
            fun y(mb: Int) = pad + (max - mb).toFloat() / (max - min) * (size.height - 2 * pad)
            val x = size.width / 2
            val stroke = 5.dp.toPx()
            drawLine(track, Offset(x, y(max)), Offset(x, y(min)), stroke, StrokeCap.Round)
            drawLine(active, Offset(x, y(0.coerceIn(min, max))), Offset(x, y(band.levelMb)), stroke, StrokeCap.Round)
            drawCircle(active, pad, Offset(x, y(band.levelMb)))
        }
        Text(frequency, color = Muted, style = MaterialTheme.typography.labelSmall, maxLines = 1)
    }
}
