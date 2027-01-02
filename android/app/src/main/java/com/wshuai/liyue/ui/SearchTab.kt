package com.wshuai.liyue.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.outlined.DownloadDone
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Button
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.wshuai.liyue.DlState
import com.wshuai.liyue.DownloadItem
import com.wshuai.liyue.DownloadQueue
import com.wshuai.liyue.MainViewModel
import com.wshuai.liyue.SearchResult
import com.wshuai.liyue.SecondSource
import com.wshuai.liyue.SoundCloud
import com.wshuai.liyue.Source
import com.wshuai.liyue.Suggestion
import com.wshuai.liyue.Track
import com.wshuai.liyue.formatDuration
import com.wshuai.liyue.label
import com.wshuai.liyue.player.LocalTrack
import com.wshuai.liyue.player.PlayerConnection
import com.wshuai.liyue.player.StreamItem
import com.wshuai.liyue.player.libraryKey
import com.wshuai.liyue.player.libraryTerms
import com.wshuai.liyue.player.rememberLibraryWork
import com.wshuai.liyue.player.streamMediaId
import com.wshuai.liyue.suggest
import com.wshuai.liyue.suggestNames
import com.wshuai.liyue.tr
import com.wshuai.liyue.versionHint
import com.wshuai.liyue.videoHeight
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

// --------------------------------------------------------------------------- Search
@Composable
internal fun SearchTab(vm: MainViewModel, onSettings: () -> Unit) {
    val query by vm.query.collectAsStateWithLifecycle()
    val s by vm.search.collectAsStateWithLifecycle()
    val selected by vm.selected.collectAsStateWithLifecycle()
    val prep by vm.prepStatus.collectAsStateWithLifecycle()
    val library by vm.library.collectAsStateWithLifecycle()
    val local = rememberHits(library.orEmpty(), query)
    val history by vm.history.collectAsStateWithLifecycle()
    val desk = LocalSongDesk.current
    val dock = LocalDockSpace.current
    val focus = LocalFocusManager.current
    val clipboard = LocalClipboardManager.current
    val selecting = selected.isNotEmpty()
    BackHandler(enabled = selecting) { vm.unselect() }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            PageHeader(tr("搜索", "Search"), null, onSettings)
            SearchField(
                query, vm::editQuery, tr("歌名、歌手或链接", "Song, artist or link"), Modifier.padding(start = 16.dp, end = 16.dp, bottom = 6.dp),
                ready = !s.loading, onSearch = { vm.runSearch() },
                trailing = {
                    IconButton(onClick = {
                        clipboard.getText()?.text?.takeIf { it.isNotBlank() }?.let { vm.editQuery(it.take(2048)) }
                    }) { Icon(Icons.Filled.ContentPaste, tr("粘贴", "Paste")) }
                },
            )
            if (s.loading || prep != null) {
                LinearProgressIndicator(
                    Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp).clip(RoundedCornerShape(2.dp)),
                    color = Accent, trackColor = Surface3,
                )
                prep?.let {
                    Text(
                        tr("$it（首次启动可能需要一分钟）", "$it (the first launch can take a minute)"),
                        style = MaterialTheme.typography.bodySmall, color = Muted,
                        modifier = Modifier.padding(horizontal = 24.dp),
                    )
                }
            }
            s.error?.let { ErrorBanner(it) }

            val result = s.result
            if (result == null) {
                if (query.isBlank()) SearchHome(vm, library.orEmpty(), history)
                else {
                    val names = rememberLibraryWork(library.orEmpty(), "names") { suggestNames(library.orEmpty().map { it.artist } + library.orEmpty().map { it.title }) }
                    val suggestions = remember(query, history, names) { suggest(query, history, names.orEmpty()) }
                    LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = keyboardOrDock())) {
                        items(local, key = { "here:${it.id}" }) { t -> OnDeviceLine(t) { focus.clearFocus(); vm.play(local, local.indexOf(t)) } }
                        if (!s.loading && s.error == null) items(suggestions) { one ->
                            SuggestionLine(one, onForget = vm::forgetSearch) { focus.clearFocus(); vm.runSearch(it) }
                        }
                        if (suggestions.isEmpty() && s.error == null) item {
                            Text(if (s.loading) tr("正在查找相关歌曲…", "Searching for songs…") else tr("点放大镜或键盘搜索，查找在线结果", "Tap the magnifier or the keyboard's search key to look online"),
                                color = Muted, modifier = Modifier.padding(12.dp))
                        }
                    }
                }
                return@Column
            }
            Results(vm, result, local.firstOrNull(), selected)
        }

        AnimatedVisibility(
            visible = selecting, enter = scaleIn() + fadeIn(), exit = scaleOut() + fadeOut(),
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = dock + 12.dp),
        ) {
            ExtendedFloatingActionButton(
                onClick = { vm.downloadSelected(); desk.show(Page.TASKS) },
                containerColor = Accent, contentColor = MaterialTheme.colorScheme.onPrimary,
                icon = { Icon(Icons.Filled.Download, null) },
                text = { Text(tr("下载选中的 ${selected.size} 首", "Download ${songsText(selected.size)}"), fontWeight = FontWeight.SemiBold) },
            )
        }
    }
}

/** Up to three songs on the phone that have all the words of [query]. */
@Composable
internal fun rememberHits(library: List<LocalTrack>, query: String): List<LocalTrack> {
    val keys = rememberSearchKeys(library)
    return remember(library, keys, query) {
        val terms = libraryTerms(query)
        if (terms.isEmpty() || keys == null) emptyList()
        else library.asSequence().filter { t -> keys[t.id].orEmpty().let { key -> terms.all { it in key } } }.take(3).toList()
    }
}

/** Room below a list: the dock, or the keyboard while that is up. */
@Composable
private fun keyboardOrDock(): Dp = maxOf(WindowInsets.ime.asPaddingValues().calculateBottomPadding(), LocalDockSpace.current) + 12.dp

@Composable
private fun OnDeviceLine(t: LocalTrack, onPlay: () -> Unit) {
    val desk = LocalSongDesk.current
    LocalSongLine(t, onLong = { desk.open(t) }, trailing = { DownloadedChip() }, onClick = onPlay)
}

@Composable
private fun ColumnScope.Results(vm: MainViewModel, result: SearchResult, local: LocalTrack?, selected: Set<Long>) {
    val ctx = LocalContext.current.applicationContext
    val desk = LocalSongDesk.current
    val downloads by DownloadQueue.items.collectAsStateWithLifecycle()
    val downloaded by vm.downloaded.collectAsStateWithLifecycle()
    val video by vm.video.collectAsStateWithLifecycle()
    val playing = rememberPlayingId()
    val focus = LocalFocusManager.current
    // The state of a row's button is that of the kind of file it would fetch.
    val byTrack = remember(downloads, video) {
        downloads.filter { (videoHeight(it.quality) != null) == video || SoundCloud.owns(it.track.url.orEmpty()) }.groupBy { it.track.id }.mapValues { it.value.first() }
    }
    val selecting = selected.isNotEmpty()
    val sites = remember(result) { result.tracks.map { it.site }.distinct() }
    var site by rememberSaveable(vm.query.value) { mutableStateOf("") }
    val shown = remember(result, site) { if (site in sites) result.tracks.filter { it.site == site } else result.tracks }
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            if (selecting) tr("已选 ${selected.size} 首", "${selected.size} selected") else if (result.collection != null) result.title else tr("${shown.size} 条结果", pluralText(shown.size, "result")),
            Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        FilterChip(video, { vm.video.value = !video }, { Text(tr("存成 MP4", "As MP4")) }, leadingIcon = { Icon(Icons.Filled.Videocam, null, Modifier.size(18.dp)) })
        if (shown.size > 1) {
            val all = selecting && shown.all { it.id in selected }
            TextButton(onClick = { vm.toggleAll(shown) }) { Text(if (all) tr("取消全选", "Deselect all") else tr("全选", "Select all"), color = Accent) }
        }
        if (selecting) IconButton(onClick = vm::unselect) { Icon(Icons.Filled.Close, tr("退出多选", "Exit selection")) }
    }
    if (result.collection != null && !selecting && shown.any { it.url != null }) Row(
        Modifier.padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Button(onClick = { playList(ctx, shown) }) { Icon(Icons.Filled.PlayArrow, null); Spacer(Modifier.width(6.dp)); Text(tr("全部播放", "Play all")) }
        FilledTonalButton(onClick = { vm.download(shown); desk.show(Page.TASKS) }) { Icon(Icons.Filled.Download, null); Spacer(Modifier.width(6.dp)); Text(tr("全部下载", "Download all")) }
    }
    if (sites.size > 1) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = site !in sites, onClick = { site = "" }, label = { Text(tr("全部", "All")) })
        sites.forEach { one -> FilterChip(selected = site == one, onClick = { site = if (site == one) "" else one }, label = { Text(one) }) }
    }
    if (result.tracks.isEmpty()) Text(
        tr("没找到，试试歌手名加歌名，或去掉版本关键词。", "Nothing found. Try artist plus title, or leave out version words."),
        color = Muted, modifier = Modifier.padding(24.dp),
    )
    // With few results an AI key can suggest other ways to phrase the search.
    RewriteSuggestions(vm.query.collectAsStateWithLifecycle().value.trim(), visible = result.tracks.size < 5) { vm.runSearch(it) }
    LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 2.dp, bottom = LocalDockSpace.current + if (selecting) 84.dp else 12.dp)) {
        if (local != null && !selecting) item(key = "here") { OnDeviceLine(local) { vm.play(listOf(local)) } }
        items(shown, key = { it.id }) { t ->
            val here = libraryKey(t.fileName) in downloaded
            val page = t.url
            val stream: (() -> Unit)? = if (here) ({ vm.playDownloadedTrack(t) }) else if (page == null) null else ({
                // In a list the songs after it follow.
                if (result.collection != null) playList(ctx, shown, t)
                else { SecondSource.note(t); PlayerConnection.playStreams(ctx, listOf(StreamItem(t.title, t.artist, page))) }
            })
            fun menu() {
                focus.clearFocus()
                desk.open(MenuSong(
                    t.title, t.artist, online = t, find = if (here) ({ vm.saved(t) }) else null, onPlay = stream,
                    onSelect = { vm.toggle(t.id) }, onDownload = { picture -> vm.download(listOf(t), picture) },
                ))
            }
            ResultRow(
                t, checked = if (selecting) t.id in selected else null, dl = byTrack[t.id], onDevice = here && !(video && !SoundCloud.owns(page.orEmpty())), video = video && !SoundCloud.owns(page.orEmpty()),
                playing = page != null && playing == streamMediaId(page), onDownload = { vm.download(listOf(t)) },
                // A song without a page of its own can only be fetched, so a tap marks it for that.
                onClick = { if (selecting || stream == null) vm.toggle(t.id) else { focus.clearFocus(); stream() } },
                onLong = { if (selecting) vm.toggle(t.id) else menu() },
            )
        }
    }
}

/** Plays the songs of a list that have a page, from [first] on. */
private fun playList(ctx: android.content.Context, songs: List<Track>, first: Track? = null) {
    val all = songs.filter { it.url != null }
    all.forEach(SecondSource::note)
    PlayerConnection.playStreams(ctx, all.map { StreamItem(it.title, it.artist, it.url!!) }, all.indexOf(first).coerceAtLeast(0))
}

/** The search page before anything is typed: what was searched and heard last, and songs to start with. */
@Composable
private fun ColumnScope.SearchHome(vm: MainViewModel, library: List<LocalTrack>, history: List<String>) {
    val desk = LocalSongDesk.current
    val focus = LocalFocusManager.current
    val playing = rememberPlayingId()
    val recent = rememberRecent(library)
    val mix = rememberMix(library)
    // Without anything heard yet, the newest files are the best guess.
    val picks = remember(library, mix, recent) {
        val shown = recent.take(10).map { it.id }.toSet()
        (if (mix.isNotEmpty()) mix.filter { it.id !in shown } else library).take(6)
    }
    LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 4.dp, bottom = keyboardOrDock())) {
        // What is known last comes in above the rest; this line keeps the page at its top meanwhile.
        item(key = "top") { Spacer(Modifier.height(1.dp)) }
        if (history.isNotEmpty()) item(key = "history") {
            Column(Modifier.padding(horizontal = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SectionTitle(tr("最近搜索", "Recent searches"), Modifier.weight(1f))
                    TextButton(onClick = vm::clearHistory) { Text(tr("清空", "Clear"), color = Muted) }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    history.take(12).forEach { one ->
                        InputChip(
                            selected = false, onClick = { focus.clearFocus(); vm.runSearch(one) }, shape = RoundedCornerShape(50),
                            label = { Text(one, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 200.dp)) },
                            trailingIcon = {
                                Icon(Icons.Filled.Close, tr("删除 $one", "Remove $one"), Modifier.size(18.dp).clickable { vm.forgetSearch(one) }, tint = Muted)
                            },
                        )
                    }
                }
            }
        }
        if (recent.isNotEmpty()) item(key = "recent") {
            Column(Modifier.padding(top = 18.dp)) {
                SectionTitle(tr("最近播放", "Recently played"), Modifier.padding(start = 8.dp, bottom = 10.dp))
                LazyRow(contentPadding = PaddingValues(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(recent.take(12), key = { it.id }) { t ->
                        Column(Modifier.width(108.dp).clip(RoundedCornerShape(16.dp)).songTap(onLong = { desk.open(t) }) { vm.play(recent, recent.indexOf(t)) }) {
                            TrackArt(t.uri, 108.dp, 16.dp, maxPx = 320)
                            Text(t.title, Modifier.padding(start = 2.dp, end = 2.dp, top = 6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall,
                                color = if (t.id.toString() == playing) Accent else Color.Unspecified)
                            Text(t.artist.ifBlank { tr("本机音乐", "On this device") }, Modifier.padding(start = 2.dp, end = 2.dp, bottom = 6.dp), color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
        if (picks.isNotEmpty()) {
            item(key = "picks") { SectionTitle(if (mix.isNotEmpty()) tr("为你挑的", "Quick picks") else tr("最近添加", "Recently added"), Modifier.padding(start = 8.dp, top = 18.dp, bottom = 4.dp)) }
            items(picks, key = { "pick:${it.id}" }) { t ->
                LocalSongLine(t, onLong = { desk.open(t) }, playing = t.id.toString() == playing) { vm.play(picks, picks.indexOf(t)) }
            }
        }
        item(key = "help") {
            Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (library.isEmpty() && history.isEmpty()) SectionTitle(tr("搜一首歌，点一下就能听", "Search for a song, tap to listen"))
                Text(tr("也可以粘贴网易云、QQ 音乐、Spotify 的歌单、专辑、单曲链接，或 YouTube、哔哩哔哩、SoundCloud 的链接；在那些应用里点「分享」再选里乐也行。长按一首歌有更多操作。",
                    "You can also paste playlists, albums and songs from NetEase, QQ Music and Spotify, or links from YouTube, Bilibili and SoundCloud, or share them to Liyue from those apps. Press and hold a song for more."),
                    color = Muted, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun SuggestionLine(s: Suggestion, onForget: (String) -> Unit, onPick: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { onPick(s.text) }.heightIn(min = 48.dp).padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(if (s.fromHistory) Icons.Filled.History else Icons.Filled.Search, null, tint = Muted, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(16.dp))
        Text(s.text, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (s.fromHistory) IconButton(onClick = { onForget(s.text) }) {
            Icon(Icons.Filled.Close, tr("删除 ${s.text}", "Remove ${s.text}"), tint = Muted, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun ErrorBanner(msg: String) {
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.14f)),
        shape = RoundedCornerShape(14.dp),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.ErrorOutline, null, tint = MaterialTheme.colorScheme.error)
            Spacer(Modifier.width(10.dp))
            Text(msg, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
internal fun Thumb(url: String?, source: Source, width: Dp, height: Dp) {
    Box(
        Modifier.size(width, height).clip(RoundedCornerShape(14.dp))
            .background(
                if (source == Source.SPOTIFY) Brush.linearGradient(listOf(Color(0xFF1DB954), Color(0xFF0D3D20)))
                else Brush.linearGradient(listOf(Surface3, Surface1))
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Filled.MusicNote, null, tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
        if (url != null) {
            AsyncImage(
                model = url, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** [checked] is null unless songs are being selected. */
@Composable
private fun ResultRow(
    track: Track, checked: Boolean?, dl: DownloadItem?, onDevice: Boolean, video: Boolean, playing: Boolean,
    onDownload: () -> Unit, onClick: () -> Unit, onLong: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (checked == true) Surface3 else Color.Transparent)
            .then(if (checked != null) Modifier.semantics { toggleableState = ToggleableState(checked); role = Role.Checkbox } else Modifier)
            .songTap(onLong, if (checked == null) tr("更多操作", "More options") else tr("多选", "Select"), onClick)
            .padding(start = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(52.dp)) {
            Thumb(track.thumbnail, track.source, 52.dp, 52.dp)
            if (checked == true) Box(Modifier.fillMaxSize().clip(RoundedCornerShape(14.dp)).background(Color.Black.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) {
                // The row itself announces its checked state.
                Icon(Icons.Filled.CheckCircle, null, tint = Accent, modifier = Modifier.size(24.dp))
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(track.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall, color = if (playing) Accent else Color.Unspecified)
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (onDevice) {
                    DownloadedChip()
                    Spacer(Modifier.width(6.dp))
                }
                Text(track.site, color = Muted, maxLines = 1, style = MaterialTheme.typography.bodySmall)
                val hint = remember(track.title) { versionHint(track.title) }
                if (hint != null && track.source == Source.YOUTUBE) Text(" · ${label(hint)}", color = Accent, maxLines = 1, style = MaterialTheme.typography.bodySmall)
                val meta = listOf(formatDuration(track.durationSec), track.artist).filter { it.isNotBlank() }
                if (meta.isNotEmpty()) Text(" · " + meta.joinToString(" · "), color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
            }
        }
        if (checked == null) {
            if (!onDevice) RowAction(dl, video, onDownload)
            IconButton(onClick = onLong, modifier = Modifier.width(40.dp)) { Icon(Icons.Filled.MoreVert, tr("更多操作", "More options"), tint = Muted) }
        } else Spacer(Modifier.width(12.dp))
    }
}

/** Keeps a copy of the song, and shows how far that is. */
@Composable
private fun RowAction(dl: DownloadItem?, video: Boolean, onDownload: () -> Unit) {
    Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
        when (dl?.state) {
            DlState.QUEUED -> CircularProgressIndicator(Modifier.size(24.dp), color = Muted, strokeWidth = 2.5.dp)
            DlState.RUNNING ->
                if (dl.progress >= 0) CircularProgressIndicator(
                    progress = { dl.progress / 100f }, modifier = Modifier.size(24.dp),
                    color = Accent, trackColor = Surface3, strokeWidth = 2.5.dp,
                )
                else CircularProgressIndicator(Modifier.size(24.dp), color = Accent, strokeWidth = 2.5.dp)
            DlState.DONE, DlState.EXISTED -> Icon(Icons.Filled.CheckCircle, tr("已保存", "Saved"), tint = Accent, modifier = Modifier.size(24.dp))
            else -> {
                val failed = dl?.state == DlState.FAILED
                IconButton(onClick = onDownload) {
                    Icon(
                        if (failed) Icons.Filled.Refresh else if (video) Icons.Filled.Videocam else Icons.Filled.Download,
                        if (failed) tr("重试下载", "Retry download") else if (video) tr("下载 MP4 视频", "Download MP4 video") else tr("下载", "Download"),
                        tint = if (failed) MaterialTheme.colorScheme.error else Muted,
                    )
                }
            }
        }
    }
}

/** Small badge on a search result that is already saved on the phone. */
@Composable
internal fun DownloadedChip() {
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.primaryContainer).padding(horizontal = 6.dp, vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.DownloadDone, null, tint = Accent, modifier = Modifier.size(10.dp))
        Spacer(Modifier.width(3.dp))
        Text(tr("已保存", "Saved"), color = Accent, fontSize = 10.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

