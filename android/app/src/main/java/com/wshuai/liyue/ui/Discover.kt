package com.wshuai.liyue.ui

import android.content.Intent
import androidx.compose.foundation.horizontalScroll
import com.wshuai.liyue.*
import kotlinx.coroutines.*
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.wshuai.liyue.DiscoveryVM
import com.wshuai.liyue.titleMatches
import com.wshuai.liyue.DiscoveryMode

private fun visit(ctx:android.content.Context,url:String){
    try {ctx.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url)))}
    catch(_:Exception){Toast.makeText(ctx,"未找到可打开该链接的应用",Toast.LENGTH_SHORT).show()}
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
        title={Text("Keenable 账号与用量")},
        text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text((if(configured)"个人 Key 已保存" else "公开搜索 · 免 Key")+"  ·  本机共尝试 $calls 次请求")
            Text("搜索和「随便听听」会发送关键词；随便听听播放期间会自动再找歌，这部分不计入上面的次数。缓存命中不计次。个人 Key 费用以控制台为准。",color=Muted)
            TextButton(onClick={visit(ctx,"https://app.keenable.ai/console/api-keys")}){Text("登录官网，创建专用 Key ↗")}
            OutlinedTextField(value=key,onValueChange={key=it;deleting=false},singleLine=true,
                label={Text(if(configured)"粘贴新 Key" else "粘贴 API Key")},
                visualTransformation=PasswordVisualTransformation(),
                keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password,autoCorrectEnabled=false))
            Text("只在这台设备加密保存。请清除剪贴板中的 Key。",color=Muted,style=MaterialTheme.typography.bodySmall)
            if(configured) TextButton(enabled=!saving,onClick={
                if(deleting){vm.save("");key="";deleting=false}else deleting=true
            }){ Text(if(deleting)"确认删除并回到公开搜索" else "删除本机 Key",color=Danger) }
            if(notice.isNotEmpty()) Text(notice)
        }},
        confirmButton={TextButton(enabled=key.isNotBlank() && !saving,onClick={vm.save(key);key=""}){Text("保存")}},
        dismissButton={TextButton(onClick=close){Text("关闭")}})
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
                    Text(song?.title?:"随便听听",maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis,style=MaterialTheme.typography.titleMedium)
                    Text(line?:if(song==null)"随便听听" else if(song.queued>0)"随便听听 · 后面还有 ${song.queued} 首" else "随便听听 · 正在准备后面的歌",
                        color=Muted,maxLines=1,style=MaterialTheme.typography.bodySmall)
                }
                if(now!=null) TextButton(enabled=!working,onClick={ListenRadio.next()}){Text("下一首")}
                TextButton(onClick=stop){Text(if(active)"停止" else "知道了")}
            }
            if(working) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical=8.dp))
            now?.let{ song->
                Row(Modifier.horizontalScroll(rememberScrollState())){
                    TextButton(enabled=!working,onClick={ListenRadio.dislikeCurrent(DislikeScope.SONG)}){Text("不喜欢这首")}
                    if(song.singer!=null) TextButton(enabled=!working,onClick={ListenRadio.dislikeCurrent(DislikeScope.SINGER)}){Text("不喜欢这位歌手")}
                }
            }
            if(active) Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                Text("自动保存到手机",Modifier.weight(1f),style=MaterialTheme.typography.bodySmall)
                Switch(checked=save,onCheckedChange={save=it;ListenRadio.setSavesPicks(ctx,it)})
            }
        }
    }
}

@Composable
fun Discover(vm:DiscoveryVM,main:com.wshuai.liyue.MainViewModel,openSettings:()->Unit){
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
            listOf("古琴","凡人修仙传 动画 原声带","刘宇宁 让酒","周杰伦 晴天","古风 江湖 影视原声")).distinct()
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
                main.playDownloaded(Uri.parse(pending.uri)){Toast.makeText(ctx,"请在曲库刷新",Toast.LENGTH_SHORT).show()}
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
    val songs=remember(library){library.orEmpty().map{com.wshuai.liyue.player.songIdOf(it.title,it.artist)}}
    val radio by ListenRadio.status.collectAsStateWithLifecycle()
    val radioOn by ListenRadio.active.collectAsStateWithLifecycle()
    val bulkStatus by BulkDownload.status.collectAsStateWithLifecycle()
    var bulk by remember{mutableStateOf(false)}
    if(bulk){
        val saved=remember{ctx.getSharedPreferences("discovery_filters",0)}
        var words by remember{mutableStateOf(saved.getString("bulk_words",null)?:BULK_DEFAULT)}
        var each by remember{mutableStateOf(saved.getInt("bulk_each2",3))}
        val list=bulkKeywords(words)
        AlertDialog(onDismissRequest={bulk=false},shape=RoundedCornerShape(30.dp),
            title={Text("批量下载")},
            text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)){
                Text("每行一个关键词：歌手、作品名或歌名。每个词自动挑最匹配的几首单曲，跳过整集、合集、翻唱和手机上已有的歌。",color=Muted,style=MaterialTheme.typography.bodySmall)
                OutlinedTextField(words,{words=it.take(2000)},modifier=Modifier.fillMaxWidth().heightIn(min=160.dp),shape=RoundedCornerShape(18.dp))
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                    Text("每个词")
                    for(n in listOf(3,5,8,12)) FilterChip(selected=each==n,onClick={each=n},label={Text("$n 首")})
                }
                val kbps by main.quality.collectAsStateWithLifecycle()
                Text("共 ${list.size} 个关键词，最多 ${list.size*each} 首。按设置里的音质 $kbps kbps 保存，约占 ${estimateMb(list.size*each,kbps)} MB。",color=Muted,style=MaterialTheme.typography.bodySmall)
            }},
            confirmButton={TextButton(enabled=list.isNotEmpty() && !BulkDownload.running,onClick={
                saved.edit().putString("bulk_words",words).putInt("bulk_each2",each).apply()
                BulkDownload.start(ctx,list,each,main.quality.value,onPhone,songs)
                bulk=false
            }){Text("开始下载")}},
            dismissButton={TextButton(onClick={bulk=false}){Text("取消")}})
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
    Column(Modifier.fillMaxSize().padding(horizontal=16.dp)){
        Row(Modifier.fillMaxWidth(),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
            // The page's main action: a solid accent button that is easy to read on the dark background.
            Button(enabled=!busy,colors=ButtonDefaults.buttonColors(containerColor=Accent,contentColor=MaterialTheme.colorScheme.onPrimary),onClick={
                // Something new in the spirit of the library: search, then play and keep going.
                input=""
                pendingPlay=null
                focus.clearFocus()
                val app=ctx.applicationContext
                val quality=main.quality.value
                val have=onPhone
                val known=songs
                ListenRadio.open(app,library.orEmpty()){ seed,ticket->
                    // The view model owns this search, so leaving the page does not strand it.
                    vm.searchRadio(seed,mode,LISTEN_OBJECTIVE){ res->
                        ListenRadio.offer(ticket,app,res.rows,have,known,quality){
                            Toast.makeText(app,res.info.takeIf{res.rows.isEmpty()&&it.isNotBlank()}?:"这次没找到新歌，再点一次换个方向",Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }){
                Icon(Icons.Filled.PlayArrow,null,modifier=Modifier.size(20.dp))
                Spacer(Modifier.width(4.dp))
                Text("随便听听",style=MaterialTheme.typography.labelLarge)
            }
            Spacer(Modifier.width(8.dp))
            OutlinedButton(onClick={bulk=true}){Text("批量下载")}
            Spacer(Modifier.weight(1f))
            Box{
                var more by remember{mutableStateOf(false)}
                IconButton(onClick={more=true}){Icon(Icons.Filled.MoreVert,"更多")}
                DropdownMenu(expanded=more,onDismissRequest={more=false}){
                    DropdownMenuItem(text={Text("导入歌单")},onClick={more=false;shelf=true})
                    DropdownMenuItem(text={Text(if(configured)"Keenable 账号 · 个人 Key" else "Keenable 账号 · 公开搜索")},onClick={more=false;openSettings()})
                }
            }
        }
        OutlinedTextField(input,{input=it.take(200);vm.clear()},singleLine=true,modifier=Modifier.fillMaxWidth(),
            placeholder={Text("歌手、动画名，或描述一个场景",maxLines=1)},
            shape=RoundedCornerShape(24.dp),
            keyboardOptions=KeyboardOptions(imeAction=ImeAction.Search),
            keyboardActions=KeyboardActions(onSearch={submit()}),
            trailingIcon={IconButton(enabled=input.isNotBlank() && !busy,onClick={submit()}){
                Icon(Icons.Filled.Search,"搜索发行平台")
            }})
        Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
            FilterChip(selected=openOnly,onClick={
                openOnly=!openOnly
                filters.edit().putBoolean("open_only",openOnly).apply()
                pendingPlay=null
                vm.clear()
            },label={Text(if(openOnly)"✓ 只搜可下载" else "只搜可下载")})
            if(openOnly) Text("  只列出能直接下载的结果",color=Muted,style=MaterialTheme.typography.bodySmall)
        }
        if(configured && !openOnly){
            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                DiscoveryMode.entries.forEach{m->FilterChip(selected=mode==m,onClick={mode=m;vm.clear()},label={Text(m.label)})}
            }
            if(mode==DiscoveryMode.PAST) OutlinedTextField(date,{date=it.take(10);vm.clear()},singleLine=true,
                label={Text("查看截至该日的网页 · YYYY-MM-DD (UTC)")},modifier=Modifier.fillMaxWidth())
        }
        if(busy && !lucky) LinearProgressIndicator(Modifier.fillMaxWidth())
        bulkStatus?.let{ line->
            Surface(color=Surface1,shape=RoundedCornerShape(20.dp),modifier=Modifier.fillMaxWidth().padding(top=8.dp)){
                Row(Modifier.padding(horizontal=16.dp,vertical=10.dp),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                    Column(Modifier.weight(1f)){
                        Text("批量下载",style=MaterialTheme.typography.titleMedium)
                        Text(line,color=Muted,maxLines=2,style=MaterialTheme.typography.bodySmall)
                    }
                    TextButton(onClick={BulkDownload.stop()}){Text(if(BulkDownload.running)"停止" else "知道了")}
                }
            }
        }
        if(radioOn || radio!=null) RadioCard(radio,radioOn){if(lucky) vm.clear();ListenRadio.stop()}
        LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(8.dp),contentPadding=PaddingValues(vertical=12.dp)){
            val res=result
            if(local.isNotEmpty()) item{
                TextButton(onClick={main.play(local)}){Text("▶  本地播放 · "+local.first().title+if(local.size>1)" 等 ${local.size} 首" else "")}
            }
            if(res==null && !busy && catalog.isEmpty() && radio==null){
                item(key="home-page"){
                    DiscoverHome(library.orEmpty(),
                        suggestions=if(openOnly) (suggestions+listOf("古琴","京剧")).distinct() else suggestions,
                        note=if(openOnly)"用 Keenable 查找哔哩哔哩和 YouTube 上能直接下载的音源，另查 Internet Archive 的开放许可 MP3。下载完自动播放，离开此页仅保存。" else "搜索会查询 Keenable、Apple Music 和 Internet Archive。标有「下载并播放」的结果可直接保存，离开此页仅保存。",
                        onPlay={main.play(it)},onFill={input=it},onSearch={input=it;submit()})
                }
            }
            if(fileInfo.isNotBlank() && radio==null) item{Text(fileInfo,color=Muted,style=MaterialTheme.typography.bodySmall)}
            items(files,key={requireNotNull(it.url)}){track->
                val existing=jobs.firstOrNull{it.track.source==Source.ARCHIVE && it.track.url==track.url}
                Surface(color=Surface2,shape=RoundedCornerShape(14.dp)){
                    Row(Modifier.fillMaxWidth().padding(12.dp),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                        Column(Modifier.weight(1f)){
                            Text(track.title,maxLines=2)
                            if(track.artist.isNotBlank()||track.album!=null) Text(listOfNotNull(track.artist.ifBlank{null},track.album).joinToString(" · "),color=Muted,maxLines=1,style=MaterialTheme.typography.bodySmall)
                            Text("Internet Archive · "+(track.license?:"开放许可")+" · MP3",color=Accent,style=MaterialTheme.typography.bodySmall)
                        }
                        TextButton(enabled=existing?.finished!=false,onClick={
                            if(existing?.uri!=null) main.playDownloaded(android.net.Uri.parse(existing.uri)){Toast.makeText(ctx,"请在曲库刷新",Toast.LENGTH_SHORT).show()}
                            else pendingPlay=DownloadQueue.enqueue(ctx,listOf(track),"","Open")
                        }){Text(when{existing?.uri!=null->"播放";existing?.finished==false->if(existing.progress>=0)"${existing.progress.toInt()}%" else "下载中";else->"下载并播放"})}
                    }
                }
            }
            if(catalogNote.isNotBlank()) item{Text(catalogNote,color=Muted)}
            if(res!=null) item{Text(res.info,color=Muted,style=MaterialTheme.typography.bodySmall)}
            val ordered=groups.sortedByDescending{it.first() in matched}
            val fold=matched.isNotEmpty() && groups.size>matched.size
            if(fold) item{
                TextButton(onClick={expanded=!expanded}){Text(if(expanded)"收起相关" else "标题匹配 ${matched.size} · 展开其余 ${groups.size-matched.size} 条")}
            }
            items(if(fold && !expanded) ordered.take(matched.size) else ordered,key={it.first().identity}){group->
                val row=group.first()
                var show by remember{mutableStateOf(false)}
                Surface(color=Surface1,shape=RoundedCornerShape(16.dp),modifier=Modifier.fillMaxWidth().clickable{visit(ctx,row.link)}){
                    Column(Modifier.padding(horizontal=16.dp,vertical=10.dp)){
                        Text(row.song?.title?:row.title,maxLines=3,style=MaterialTheme.typography.titleMedium)
                        row.song?.let{Text(it.artist+" · "+row.album,color=Muted,maxLines=2,style=MaterialTheme.typography.bodySmall)}
                        if(group.size>1) TextButton(onClick={show=!show}){
                            Text(if(show)"收起来源" else "同名相关 · ${group.size} 个入口")
                        }
                        for(page in if(show)group else group.take(1)) key(page.link){
                            val scope=rememberCoroutineScope()
                            var status by remember{mutableStateOf("核验页面")}
                            Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                                Text(page.source+(if(page.song==null && group.size>1)" · "+page.title else "")+" ↗",color=Accent,modifier=Modifier.weight(1f).clickable{visit(ctx,page.link)})
                                val job=if(page.media) jobs.firstOrNull{it.track.url==page.link} else null
                                // Listen straight from the page; the button after it keeps a copy.
                                if(page.media && job?.uri==null) TextButton(onClick={
                                    com.wshuai.liyue.player.PlayerConnection.playStreams(ctx.applicationContext,
                                        listOf(com.wshuai.liyue.player.StreamItem(page.title.take(120),"",page.link)))
                                }){Text("直接播放")}
                                if(page.media) TextButton(enabled=job?.finished!=false,onClick={
                                    if(job?.uri!=null) main.playDownloaded(Uri.parse(job.uri)){Toast.makeText(ctx,"请在曲库刷新",Toast.LENGTH_SHORT).show()}
                                    else pendingPlay=DownloadQueue.enqueue(ctx,listOf(Track(page.title.take(120),url=page.link)),main.quality.value,null)
                                }){Text(when{job?.uri!=null->"播放";job?.finished==false->if(job.progress>=0)"${job.progress.toInt()}%" else "下载中";job?.state==DlState.FAILED->"重试";else->"下载"})}
                                else TextButton(enabled=status!="核验中",onClick={
                                    status="核验中"
                                    scope.launch{status=withContext(Dispatchers.IO){
                                        runCatching{DiscoveryLinks.checkPage(page.link)}.getOrDefault("暂无法核验")
                                    }}
                                }){Text(status)}
                            }
                        }
                    }
                }
            }
        }
    }
}
