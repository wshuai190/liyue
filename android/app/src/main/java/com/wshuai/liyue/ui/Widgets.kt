package com.wshuai.liyue.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wshuai.liyue.label
import com.wshuai.liyue.player.LakeTime
import com.wshuai.liyue.player.LocalTrack
import com.wshuai.liyue.tr

// Pieces that every page is built from, so that they look and behave the same.

/** Room the floating dock takes at the bottom. Lists add it to their padding and scroll underneath. */
internal val LocalDockSpace = compositionLocalOf { 0.dp }

internal val FieldShape = RoundedCornerShape(24.dp)

/** A quiet filled field that only shows an outline while it is being typed in. */
@Composable
internal fun fieldColors(): TextFieldColors {
    val fill = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f)
    return OutlinedTextFieldDefaults.colors(
        focusedContainerColor = fill, unfocusedContainerColor = fill, disabledContainerColor = fill, errorContainerColor = fill,
        unfocusedBorderColor = Color.Transparent, disabledBorderColor = Color.Transparent, focusedBorderColor = Accent, cursorColor = Accent,
    )
}

/** The search box of a page. Without [onSearch] it filters while typing. [trailing] shows while it is empty. */
@Composable
internal fun SearchField(
    value: String, onChange: (String) -> Unit, hint: String, modifier: Modifier = Modifier, ready: Boolean = true,
    onSearch: (() -> Unit)? = null, trailing: (@Composable () -> Unit)? = null,
) {
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    fun go() {
        if (value.isBlank() || !ready) return
        focus.clearFocus()
        keyboard?.hide()
        onSearch?.invoke()
    }
    OutlinedTextField(
        value, onChange, modifier.fillMaxWidth(), singleLine = true, shape = FieldShape, colors = fieldColors(),
        placeholder = { Text(hint, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = {
            if (onSearch == null) Icon(Icons.Filled.Search, null, tint = Muted)
            else IconButton(enabled = value.isNotBlank() && ready, onClick = { go() }) { Icon(Icons.Filled.Search, tr("搜索", "Search"), tint = Accent) }
        },
        trailingIcon = if (value.isEmpty()) trailing else ({
            IconButton(onClick = { onChange("") }) { Icon(Icons.Filled.Close, tr("清空", "Clear")) }
        }),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { if (onSearch == null) focus.clearFocus() else go() }),
    )
}

/** Top of a page: its name, one line about its content, and its buttons. */
@Composable
internal fun PageHeader(title: String, detail: String?, onSettings: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().heightIn(min = 60.dp).padding(start = 20.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!detail.isNullOrEmpty()) Text(detail, color = Muted, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        actions()
        IconButton(onClick = onSettings) { Icon(Icons.Outlined.Settings, tr("设置", "Settings")) }
    }
}

/** Top of a page that was opened from another one. */
@Composable
internal fun InnerHeader(title: String, detail: String?, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().statusBarsPadding().heightIn(min = 60.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("返回", "Back")) }
        Column(Modifier.weight(1f).padding(start = 4.dp)) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!detail.isNullOrEmpty()) Text(detail, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
        }
        actions()
    }
}

/** A page over the one it was opened from; the dock stays where it is. */
@Composable
internal fun InnerPage(content: @Composable () -> Unit) =
    Box(Modifier.fillMaxSize().padding(horizontal = 12.dp)) { Column(Modifier.fillMaxSize()) { content() } }

@Composable
internal fun SectionTitle(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)

/** Tap and long press of something that stands for a song; the long press answers with a short vibration. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Modifier.songTap(onLong: (() -> Unit)?, longLabel: String = tr("更多操作", "More options"), onClick: (() -> Unit)?): Modifier {
    if (onLong == null && onClick == null) return this
    val haptics = LocalHapticFeedback.current
    return combinedClickable(
        onLongClickLabel = longLabel,
        onLongClick = onLong?.let { open -> { haptics.performHapticFeedback(HapticFeedbackType.LongPress); open() } },
        onClick = onClick ?: {},
    )
}

/**
 * One song in a list. [checked] is null unless songs are being selected. The heart is only shown on favourites;
 * everything else about a song is in the menu behind a long press or [onMore].
 */
@Composable
internal fun SongLine(
    title: String, detail: String, art: @Composable () -> Unit, onClick: (() -> Unit)?, onLong: (() -> Unit)?,
    modifier: Modifier = Modifier, playing: Boolean = false, starred: Boolean = false, checked: Boolean? = null,
    onMore: (() -> Unit)? = onLong, trailing: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (checked == true) Surface3 else Color.Transparent)
            .songTap(onLong, if (checked == null) tr("更多操作", "More options") else tr("多选", "Select"), onClick)
            .heightIn(min = 64.dp).padding(start = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        art()
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (playing) Accent else Color.Unspecified,
                fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyLarge)
            if (detail.isNotEmpty()) Text(detail, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
        }
        if (playing) Icon(Icons.Filled.GraphicEq, tr("正在播放", "Now playing"), Modifier.padding(start = 8.dp).size(20.dp), tint = Accent)
        if (starred && checked == null) Icon(Icons.Filled.Favorite, tr("已收藏", "Favourite"), Modifier.padding(start = 8.dp).size(16.dp), tint = Accent)
        trailing()
        if (checked != null) Icon(
            if (checked) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
            if (checked) tr("已选中", "Selected") else tr("未选中", "Not selected"), Modifier.padding(12.dp), tint = if (checked) Accent else Muted)
        else if (onMore != null) IconButton(onClick = onMore) { Icon(Icons.Filled.MoreVert, tr("更多操作", "More options"), tint = Muted) }
        else Spacer(Modifier.width(8.dp))
    }
}

/** [SongLine] for a file on the phone. */
@Composable
internal fun LocalSongLine(
    t: LocalTrack, onLong: () -> Unit, modifier: Modifier = Modifier, playing: Boolean = false, starred: Boolean = false,
    checked: Boolean? = null, folder: Boolean = false, onMore: (() -> Unit)? = onLong, trailing: @Composable RowScope.() -> Unit = {}, onClick: () -> Unit,
) = SongLine(
    t.title, listOfNotNull(t.artist.ifBlank { null }, LakeTime.formatTime(t.durationMs), if (folder) t.folder?.let(::label)?.takeIf { it != t.artist } else null).joinToString(" · "),
    { TrackArt(t.uri, 48.dp, 10.dp, maxPx = 144) }, onClick, onLong, modifier, playing, starred, checked, onMore, trailing,
)

/** A field of a dialog: looks like [SearchField], with its name inside. */
@Composable
internal fun InputField(
    value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, singleLine: Boolean = false,
    label: (@Composable () -> Unit)? = null, visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default, shape: Shape = RoundedCornerShape(18.dp),
) {
    val fill = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f)
    TextField(
        value, onValueChange, modifier, enabled, label = label, singleLine = singleLine, visualTransformation = visualTransformation,
        keyboardOptions = keyboardOptions, shape = shape,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = fill, unfocusedContainerColor = fill, disabledContainerColor = fill, cursorColor = Accent, focusedLabelColor = Accent,
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, disabledIndicatorColor = Color.Transparent,
        ),
    )
}
