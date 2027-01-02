package com.wshuai.liyue.ui

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.wshuai.liyue.*
import com.wshuai.liyue.DiscoveryLinks
import com.wshuai.liyue.DiscoveryMode
import com.wshuai.liyue.DiscoveryVM
import com.wshuai.liyue.DlState
import com.wshuai.liyue.DownloadQueue
import com.wshuai.liyue.I18n
import com.wshuai.liyue.Source
import com.wshuai.liyue.Track
import com.wshuai.liyue.label
import com.wshuai.liyue.player.libraryTerms
import com.wshuai.liyue.player.localSearchKey
import com.wshuai.liyue.titleMatches
import com.wshuai.liyue.tr
import kotlinx.coroutines.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun visit(ctx:android.content.Context,url:String){
    try {ctx.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url)))}
    catch(_:Exception){Toast.makeText(ctx,tr("未找到可打开该链接的应用", "No app can open this link"),Toast.LENGTH_SHORT).show()}
}

/** Shows the name of a site found by the search; names that are the same in both languages pass through. */
private fun sourceName(source:String)=when(source){
    "哔哩哔哩"->tr("哔哩哔哩", "Bilibili")
    "网易云音乐"->tr("网易云音乐", "NetEase Music")
    "QQ 音乐"->tr("QQ 音乐", "QQ Music")
    else->source
}

@Composable
fun KeyDialog(vm:DiscoveryVM,close:()->Unit){
    val ctx=LocalContext.current
    var key by remember { mutableStateOf("") }
    var deleting by remember { mutableStateOf(false) }
    val configured by vm.configured.collectAsStateWithLifecycle()
    val calls by vm.calls.collectAsStateWithLifecycle()
    val saving by vm.saving.collectAsStateWithLifecycle()
    val notice by vm.notice.collectAsStateWithLifecycle()
    AlertDialog(onDismissRequest=close,properties=DialogProperties(securePolicy=SecureFlagPolicy.SecureOn),
        title={Text(tr("Keenable 账号与用量", "Keenable account and usage"))},
        text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text((if(configured)tr("个人 Key 已保存", "Personal key saved") else tr("公开搜索 · 免 Key", "Public search · no key"))+tr("  ·  本机共尝试 $calls 次请求", "  ·  $calls request${if (calls == 1) "" else "s"} from this device"))
            Text(tr("搜索和「随便听听」会发送关键词；随便听听播放期间会自动再找歌，这部分不计入上面的次数。缓存命中不计次。个人 Key 费用以控制台为准。", "Search and Radio send your keywords. While Radio plays it keeps looking for more songs; those requests are not counted above, and neither are cached results. See the console for what your personal key costs."),color=Muted)
            TextButton(onClick={visit(ctx,"https://app.keenable.ai/console/api-keys")}){Text(tr("登录官网，创建专用 Key ↗", "Sign in and create a key ↗"))}
            InputField(value=key,onValueChange={key=it;deleting=false},singleLine=true,
                label={Text(if(configured)tr("粘贴新 Key", "Paste new key") else tr("粘贴 API Key", "Paste API key"))},
                visualTransformation=PasswordVisualTransformation(),
                keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password,autoCorrectEnabled=false))
            Text(tr("只在这台设备加密保存。请清除剪贴板中的 Key。", "Stored encrypted on this device only. Clear the key from your clipboard."),color=Muted,style=MaterialTheme.typography.bodySmall)
            if(configured) TextButton(enabled=!saving,onClick={
                if(deleting){vm.save("");key="";deleting=false}else deleting=true
            }){ Text(if(deleting)tr("确认删除并回到公开搜索", "Confirm: delete and use public search") else tr("删除本机 Key", "Delete key from this device"),color=Danger) }
            if(notice.isNotEmpty()) Text(notice)
        }},
        confirmButton={TextButton(enabled=key.isNotBlank() && !saving,onClick={vm.save(key);key=""}){Text(tr("保存", "Save"))}},
        dismissButton={TextButton(onClick=close){Text(tr("关闭", "Close"))}})
}

/** What the radio is doing or playing, with its controls. [line] is its status, null while it simply plays. */
@Composable
private fun RadioCard(line:String?,active:Boolean,stop:()->Unit){
    val ctx=LocalContext.current
    val now by ListenRadio.now.collectAsStateWithLifecycle()
    val working by ListenRadio.working.collectAsStateWithLifecycle()
    var save by remember{mutableStateOf(ListenRadio.savesPicks(ctx))}
    Surface(color=MaterialTheme.colorScheme.secondaryContainer,shape=RoundedCornerShape(20.dp),modifier=Modifier.fillMaxWidth().padding(top=8.dp)){
        Column(Modifier.padding(horizontal=16.dp,vertical=8.dp)){
            Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                Column(Modifier.weight(1f)){
                    val song=now
                    Text(song?.title?:tr("随便听听", "Radio"),maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis,style=MaterialTheme.typography.titleMedium)
                    Text(line?:if(song==null)tr("随便听听", "Radio") else if(song.queued>0)tr("随便听听 · 后面还有 ${song.queued} 首", "Radio · ${song.queued} more queued") else tr("随便听听 · 正在准备后面的歌", "Radio · finding more songs"),
                        color=Muted,maxLines=1,style=MaterialTheme.typography.bodySmall)
                }
                if(now!=null) TextButton(enabled=!working,onClick={ListenRadio.next()}){Text(tr("下一首", "Next"))}
                TextButton(onClick=stop){Text(if(active)tr("停止", "Stop") else tr("知道了", "Got it"))}
            }
            if(working) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical=8.dp))
            now?.let{ song->
                Row(Modifier.horizontalScroll(rememberScrollState())){
                    TextButton(enabled=!working,onClick={ListenRadio.dislikeCurrent(DislikeScope.SONG)}){Text(tr("不喜欢这首", "Dislike song"))}
                    if(song.singer!=null) TextButton(enabled=!working,onClick={ListenRadio.dislikeCurrent(DislikeScope.SINGER)}){Text(tr("不喜欢这位歌手", "Dislike artist"))}
                }
            }
            if(active) Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                Text(tr("自动保存到手机", "Save songs to phone"),Modifier.weight(1f),style=MaterialTheme.typography.bodySmall)
                Switch(checked=save,onCheckedChange={save=it;ListenRadio.setSavesPicks(ctx,it)})
            }
        }
    }
}

@Composable
internal fun Discover(vm:DiscoveryVM,main:com.wshuai.liyue.MainViewModel,openAccount:()->Unit,openSettings:()->Unit){
    val ctx=LocalContext.current
    val focus=LocalFocusManager.current
    val configured by vm.configured.collectAsStateWithLifecycle()
    val jobs by DownloadQueue.items.collectAsStateWithLifecycle()
    val files by vm.files.collectAsStateWithLifecycle()
    val fileInfo by vm.fileInfo.collectAsStateWithLifecycle()
    val result by vm.result.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    var input by rememberSaveable { mutableStateOf("") }
    var mode by rememberSaveable { mutableStateOf(DiscoveryMode.PRO) }
    var date by rememberSaveable { mutableStateOf("") }
    val library by main.library.collectAsStateWithLifecycle()
    val suggestions=remember(library){
        val stars=ctx.getSharedPreferences("local_music",0).getStringSet("stars",null).orEmpty()
        val artists=library.orEmpty().filter{it.uri.toString() in stars}.map{it.artist}.filter{it.isNotBlank()}.distinct()
        (artists.shuffled(kotlin.random.Random(java.time.LocalDate.now().toEpochDay())).take(2).map{"$it 新歌"}+
            listOf(tr("钢琴 纯音乐","Piano instrumentals"),tr("电影 原声带","Film soundtracks"),tr("华语 经典老歌","Classic ballads"),tr("民谣 吉他","Acoustic folk"),tr("适合专注的音乐","Music for focus"))).distinct()
    }
    var pendingPlay by remember { mutableStateOf<Long?>(null) }
    val pending=jobs.firstOrNull{it.jobId==pendingPlay}
    androidx.lifecycle.compose.LifecycleStartEffect(Unit){
        onStopOrDispose{pendingPlay=null}
    }
    LaunchedEffect(pending?.jobId,pending?.finished){
        if(pending!=null && pending.finished && pendingPlay==pending.jobId){
            pendingPlay=null
            if(pending.succeeded && pending.uri!=null){
                main.playDownloaded(Uri.parse(pending.uri)){Toast.makeText(ctx,tr("请在曲库刷新", "Please refresh the library"),Toast.LENGTH_SHORT).show()}
            }else Toast.makeText(ctx,pending.status,Toast.LENGTH_LONG).show()
        }
    }
    val filters=remember{ctx.getSharedPreferences("discovery_filters",0)}
    var openOnly by rememberSaveable{mutableStateOf(filters.getBoolean("open_only",false))}
    fun submit(){pendingPlay=null;focus.clearFocus();vm.search(input,mode,date,openOnly)}
    var expanded by remember(result,input) { mutableStateOf(false) }
    val catalog by vm.catalog.collectAsStateWithLifecycle()
    val catalogNote by vm.catalogNote.collectAsStateWithLifecycle()
    val groups=remember(catalog,result){aggregate(catalog,result?.rows.orEmpty())}
    val matched=remember(groups,input){titleMatches(input,groups.map{it.first()}).toSet()}
    var shelf by rememberSaveable{mutableStateOf(false)}
    val lucky by vm.radioSearching.collectAsStateWithLifecycle()
    val onPhone by main.downloaded.collectAsStateWithLifecycle()
    val radio by ListenRadio.status.collectAsStateWithLifecycle()
    val radioOn by ListenRadio.active.collectAsStateWithLifecycle()
    val bulkStatus by BulkDownload.status.collectAsStateWithLifecycle()
    var bulk by remember{mutableStateOf(false)}
    if(bulk){
        val saved=remember{ctx.getSharedPreferences("discovery_filters",0)}
        var words by remember{mutableStateOf(saved.getString("bulk_words",null).orEmpty())}
        var each by remember{mutableStateOf(saved.getInt("bulk_each2",3))}
        val list=bulkKeywords(words)
        AlertDialog(onDismissRequest={bulk=false},shape=RoundedCornerShape(30.dp),
            title={Text(tr("批量下载", "Bulk download"))},
            text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)){
                Text(tr("每行一个关键词：歌手、作品名或歌名。每个词自动挑最匹配的几首单曲，跳过整集、合集、翻唱和手机上已有的歌。", "One keyword per line: an artist, a show or a song. The best matching single tracks are picked for each, skipping full episodes, compilations, covers and songs already on your phone."),color=Muted,style=MaterialTheme.typography.bodySmall)
                OutlinedTextField(words,{words=it.take(2000)},modifier=Modifier.fillMaxWidth().heightIn(min=160.dp),shape=RoundedCornerShape(18.dp), colors = fieldColors())
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                    Text(tr("每个词", "Songs each"))
                    for(n in listOf(3,5,8,12)) FilterChip(selected=each==n,onClick={each=n},label={Text(tr("$n 首", "$n"))})
                }
                val kbps by main.quality.collectAsStateWithLifecycle()
                Text(tr("共 ${list.size} 个关键词，最多 ${list.size*each} 首。保存为${qualityName(kbps)}，约占 ${estimateMb(list.size*each,kbps)} MB。", "${list.size} keyword${if(list.size==1)"" else "s"}, up to ${list.size*each} songs. Saved as ${qualityName(kbps)}, about ${estimateMb(list.size*each,kbps)} MB."),color=Muted,style=MaterialTheme.typography.bodySmall)
            }},
            confirmButton={TextButton(enabled=list.isNotEmpty() && !BulkDownload.running,onClick={
                saved.edit().putString("bulk_words",words).putInt("bulk_each2",each).apply()
                BulkDownload.start(ctx,list,each,main.quality.value,onPhone,library.orEmpty())
                bulk=false
            }){Text(tr("开始下载", "Download"))}},
            dismissButton={TextButton(onClick={bulk=false}){Text(tr("取消", "Cancel"))}})
    }
    LaunchedEffect(Unit){main.refreshLibrary()}
    if(shelf) SongShelf(main,library.orEmpty(),{shelf=false}){q->
        shelf=false
        input=q
        vm.clear()
        vm.search(q,mode,date,openOnly)
    }
    val local=remember(library,input){
        val terms=com.wshuai.liyue.player.libraryTerms(input)
        if(terms.isEmpty()) emptyList() else library.orEmpty().filter{t->
            val text=com.wshuai.liyue.player.localSearchKey(t.title+" "+t.artist+" "+t.album.orEmpty())
            terms.all{it in text}
        }
    }
    val desk=LocalSongDesk.current
    val hour=java.time.LocalTime.now().hour
    val greeting=when(hour){in 5..11->tr("早上好", "Good morning");in 12..17->tr("下午好", "Good afternoon");else->tr("晚上好", "Good evening")}
    Column(Modifier.fillMaxSize()){
        PageHeader(tr("发现", "Discover"),greeting+" · "+todayText(),openSettings){
            Box{
                var more by remember{mutableStateOf(false)}
                IconButton(onClick={more=true}){Icon(Icons.Filled.MoreVert,tr("更多", "More"))}
                DropdownMenu(expanded=more,onDismissRequest={more=false}){
                    DropdownMenuItem(text={Text(tr("导入歌单", "Import playlist"))},onClick={more=false;shelf=true})
                    DropdownMenuItem(text={Text(if(configured)tr("Keenable 账号 · 个人 Key", "Keenable account · personal key") else tr("Keenable 账号 · 公开搜索", "Keenable account · public search"))},onClick={more=false;openAccount()})
                }
            }
        }
        Column(Modifier.weight(1f).padding(horizontal=16.dp)){
        SearchField(input,{input=it.take(200);vm.clear()},tr("歌手、动画名，或描述一个场景", "Artist, show, or describe a mood"),ready=!busy,onSearch={submit()})
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top=4.dp),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
            // The page's main action: a solid accent button that is easy to read on the dark background.
            Button(enabled=!busy,contentPadding=ButtonDefaults.ButtonWithIconContentPadding,onClick={
                // Something new in the spirit of the library: search, then play and keep going.
                input=""
                pendingPlay=null
                focus.clearFocus()
                val app=ctx.applicationContext
                val quality=main.quality.value
                val have=onPhone
                val known=library.orEmpty()
                ListenRadio.open(app,library.orEmpty()){ seed,ticket->
                    // The view model owns this search, so leaving the page does not strand it.
                    vm.searchRadio(seed,mode,LISTEN_OBJECTIVE){ res->
                        ListenRadio.offer(ticket,app,res.rows,have,known,quality){
                            Toast.makeText(app,res.info.takeIf{res.rows.isEmpty()&&it.isNotBlank()}?:tr("这次没找到新歌，再点一次换个方向", "No new songs this time. Tap again to try something else"),Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }){
                Icon(Icons.Filled.PlayArrow,null,modifier=Modifier.size(20.dp))
                Spacer(Modifier.width(4.dp))
                Text(tr("随便听听", "Radio"),maxLines=1)
            }
            AssistChip(onClick={bulk=true},label={Text(tr("批量下载", "Bulk download"))},leadingIcon={Icon(Icons.Filled.Download,null,Modifier.size(18.dp))})
            FilterChip(selected=openOnly,onClick={
                openOnly=!openOnly
                filters.edit().putBoolean("open_only",openOnly).apply()
                pendingPlay=null
                vm.clear()
            },label={Text(tr("只搜可下载", "Downloadable only"))},leadingIcon=if(openOnly)({Icon(Icons.Filled.Check,null,Modifier.size(18.dp))}) else null)
        }
        if(configured && !openOnly){
            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                DiscoveryMode.entries.forEach{m->FilterChip(selected=mode==m,onClick={mode=m;vm.clear()},label={Text(m.label)})}
            }
            if(mode==DiscoveryMode.PAST) InputField(date,{date=it.take(10);vm.clear()},singleLine=true,
                label={Text(tr("查看截至该日的网页 · YYYY-MM-DD (UTC)", "Web as of this date · YYYY-MM-DD (UTC)"))},modifier=Modifier.fillMaxWidth())
        }
        if(busy && !lucky) LinearProgressIndicator(Modifier.fillMaxWidth())
        bulkStatus?.let{ line->
            Surface(color=Surface1,shape=RoundedCornerShape(20.dp),modifier=Modifier.fillMaxWidth().padding(top=8.dp)){
                Row(Modifier.padding(horizontal=16.dp,vertical=10.dp),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                    Column(Modifier.weight(1f)){
                        Text(tr("批量下载", "Bulk download"),style=MaterialTheme.typography.titleMedium)
                        Text(line,color=Muted,maxLines=2,style=MaterialTheme.typography.bodySmall)
                    }
                    TextButton(onClick={BulkDownload.stop()}){Text(if(BulkDownload.running)tr("停止", "Stop") else tr("知道了", "Got it"))}
                }
            }
        }
        if(radioOn || radio!=null) RadioCard(radio,radioOn){if(lucky) vm.clear();ListenRadio.stop()}
        LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(8.dp),contentPadding=PaddingValues(top=12.dp,bottom=LocalDockSpace.current+12.dp)){
            val res=result
            items(local.take(3),key={"here:${it.id}"}){t->
                LocalSongLine(t,onLong={desk.open(t)},trailing={DownloadedChip()}){main.play(local,local.indexOf(t))}
            }
            if(res==null && !busy && catalog.isEmpty() && radio==null){
                item(key="home-page"){
                    DiscoverHome(library.orEmpty(),
                        suggestions=if(openOnly) (suggestions+listOf("古琴","京剧")).distinct() else suggestions,
                        note=if(openOnly)tr("用 Keenable 查找哔哩哔哩和 YouTube 上能直接下载的音源，另查 Internet Archive 的开放许可 MP3。下载完自动播放，离开此页仅保存。", "Uses Keenable to find audio on Bilibili and YouTube that can be downloaded, plus openly licensed MP3s on the Internet Archive. Downloads play when finished; if you leave this page they are only saved.") else tr("搜索会查询 Keenable、Apple Music 和 Internet Archive。标有「下载并播放」的结果可直接保存，离开此页仅保存。", "Searches Keenable, Apple Music and the Internet Archive. Results marked Download & play can be saved directly; if you leave this page they are only saved."),
                        onPlay={main.play(it)},onFill={input=it},onSearch={input=it;submit()})
                }
            }
            if(fileInfo.isNotBlank() && radio==null) item{Text(fileInfo,color=Muted,style=MaterialTheme.typography.bodySmall)}
            items(files,key={requireNotNull(it.url)}){track->
                val existing=jobs.firstOrNull{it.track.source==Source.ARCHIVE && it.track.url==track.url}
                fun get(){
                    if(existing?.uri!=null) main.playDownloaded(android.net.Uri.parse(existing.uri)){Toast.makeText(ctx,tr("请在曲库刷新", "Please refresh the library"),Toast.LENGTH_SHORT).show()}
                    else if(existing?.finished!=false) pendingPlay=DownloadQueue.enqueue(ctx,listOf(track),"","Open")
                }
                Surface(color=Surface1,shape=RoundedCornerShape(16.dp),modifier=Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).songTap(onLong={desk.open(MenuSong(track.title,track.artist,online=track,onPlay=::get))}){get()}){
                    Row(Modifier.fillMaxWidth().padding(12.dp),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                        Column(Modifier.weight(1f)){
                            Text(track.title,maxLines=2)
                            if(track.artist.isNotBlank()||track.album!=null) Text(listOfNotNull(track.artist.ifBlank{null},track.album).joinToString(" · "),color=Muted,maxLines=1,style=MaterialTheme.typography.bodySmall)
                            Text("Internet Archive · "+(track.license?.let{label(it)}?:tr("开放许可", "Open licence"))+" · MP3",color=Accent,style=MaterialTheme.typography.bodySmall)
                        }
                        TextButton(enabled=existing?.finished!=false,onClick=::get){Text(when{existing?.uri!=null->tr("播放", "Play");existing?.finished==false->if(existing.progress>=0)"${existing.progress.toInt()}%" else tr("下载中", "Downloading");else->tr("下载并播放", "Download & play")})}
                    }
                }
            }
            if(catalogNote.isNotBlank()) item{Text(catalogNote,color=Muted)}
            if(res!=null) item{Text(res.info,color=Muted,style=MaterialTheme.typography.bodySmall)}
            val ordered=groups.sortedByDescending{it.first() in matched}
            val fold=matched.isNotEmpty() && groups.size>matched.size
            if(fold) item{
                TextButton(onClick={expanded=!expanded}){Text(if(expanded)tr("收起相关", "Hide related") else tr("标题匹配 ${matched.size} · 展开其余 ${groups.size-matched.size} 条", "${matched.size} title match${if(matched.size==1)"" else "es"} · show ${groups.size-matched.size} more"))}
            }
            items(if(fold && !expanded) ordered.take(matched.size) else ordered,key={it.first().identity}){group->
                val row=group.first()
                var show by remember{mutableStateOf(false)}
                // The first address that can be played stands for the song.
                val playable=group.firstOrNull{it.media}
                Surface(color=Surface1,shape=RoundedCornerShape(16.dp),modifier=Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).songTap(onLong={
                    val name=row.song?.title?:row.title.take(120)
                    val by=row.song?.artist.orEmpty()
                    desk.open(MenuSong(name,by,online=if(playable!=null)Track(name,by,url=playable.link) else Track(name,by,source=Source.SPOTIFY)))
                }){visit(ctx,row.link)}){
                    Column(Modifier.padding(horizontal=16.dp,vertical=10.dp)){
                        Text(row.song?.title?:row.title,maxLines=3,style=MaterialTheme.typography.titleMedium)
                        row.song?.let{Text(it.artist+" · "+row.album,color=Muted,maxLines=2,style=MaterialTheme.typography.bodySmall)}
                        if(group.size>1) TextButton(onClick={show=!show}){
                            Text(if(show)tr("收起来源", "Hide sources") else tr("同名相关 · ${group.size} 个入口", "Same title · ${group.size} links"))
                        }
                        for(page in if(show)group else group.take(1)) key(page.link){
                            val scope=rememberCoroutineScope()
                            var checking by remember{mutableStateOf(false)}
                            var status by remember{mutableStateOf<String?>(null)}
                            Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                                Text(sourceName(page.source)+(if(page.song==null && group.size>1)" · "+page.title else "")+" ↗",color=Accent,modifier=Modifier.weight(1f).clickable{visit(ctx,page.link)})
                                val job=if(page.media) jobs.firstOrNull{it.track.url==page.link} else null
                                // Listen straight from the page; the button after it keeps a copy.
                                if(page.media && job?.uri==null) TextButton(onClick={
                                    com.wshuai.liyue.player.PlayerConnection.playStreams(ctx.applicationContext,
                                        listOf(com.wshuai.liyue.player.StreamItem(page.title.take(120),"",page.link)))
                                }){Text(tr("直接播放", "Stream"))}
                                if(page.media) TextButton(enabled=job?.finished!=false,onClick={
                                    if(job?.uri!=null) main.playDownloaded(Uri.parse(job.uri)){Toast.makeText(ctx,tr("请在曲库刷新", "Please refresh the library"),Toast.LENGTH_SHORT).show()}
                                    else pendingPlay=DownloadQueue.enqueue(ctx,listOf(Track(page.title.take(120),url=page.link)),main.quality.value,null)
                                }){Text(when{job?.uri!=null->tr("播放", "Play");job?.finished==false->if(job.progress>=0)"${job.progress.toInt()}%" else tr("下载中", "Downloading");job?.state==DlState.FAILED->tr("重试", "Retry");else->tr("下载", "Download")})}
                                else TextButton(enabled=!checking,onClick={
                                    checking=true
                                    scope.launch{status=withContext(Dispatchers.IO){
                                        runCatching{DiscoveryLinks.checkPage(page.link)}.getOrDefault(tr("暂无法核验", "Can't check now"))
                                    };checking=false}
                                }){Text(if(checking)tr("核验中", "Checking") else status?:tr("核验页面", "Check page"))}
                            }
                        }
                    }
                }
            }
        }
    }
    }
}

/** "1月2日 星期六" or "Saturday, January 2". */
private fun todayText(): String =
    (if (I18n.english) java.time.format.DateTimeFormatter.ofPattern("EEEE, MMMM d", java.util.Locale.ENGLISH)
    else java.time.format.DateTimeFormatter.ofPattern("M月d日 EEEE", java.util.Locale.CHINA)).format(java.time.LocalDate.now())
