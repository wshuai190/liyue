package com.wshuai.liyue.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.wshuai.liyue.*
import com.wshuai.liyue.player.LocalTrack
import kotlinx.coroutines.*

@Composable
internal fun SongShelf(main:MainViewModel, library:List<LocalTrack>, close:()->Unit, search:(String)->Unit){
    val ctx=LocalContext.current
    val prefs=remember{ctx.getSharedPreferences("catalog_refs",0)}
    var songs by remember{mutableStateOf<List<SongRef>>(emptyList())}
    var loading by remember{mutableStateOf(true)}
    var note by remember{mutableStateOf("")}
    val scope=rememberCoroutineScope()
    LaunchedEffect(Unit){
        songs=withContext(Dispatchers.IO){readRefs(prefs.getString("songs","[]")?:"[]")}
        loading=false
    }
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        if(uri!=null) scope.launch{
            loading=true
            try{
                val old=songs
                val updated=withContext(Dispatchers.IO){
                    val raw=requireNotNull(ctx.contentResolver.openInputStream(uri)).use{stream->
                        val bytes=ByteArray(4*1024*1024+1)
                        var n=0
                        while(n<bytes.size){
                            val count=stream.read(bytes,n,bytes.size-n)
                            if(count<=0) break
                            n+=count
                        }
                        require(n<bytes.size)
                        String(bytes,0,n,Charsets.UTF_8)
                    }
                    val merged=(old+importSongs(raw)).distinctBy{it.key}
                    require(merged.size<=3000)
                    check(prefs.edit().putString("songs",saveRefs(merged)).commit())
                    merged
                }
                note="新增 ${updated.size-old.size} 首，重复曲目已跳过"
                songs=updated
            }catch(e:CancellationException){throw e}
            catch(_:Exception){note="未导入。请选择包含歌名和歌手的 JSON，限 4 MB、合计 3000 首。"}
            finally{loading=false}
        }
    }
    val index=remember(library){library.groupBy{recordingKey(it.title,it.artist)}}
    val matches=remember(index,songs){songs.associateWith{s->
        index[recordingKey(s.title,s.artist)]?.filter{s.matchesLocal(it.title,it.artist,it.durationMs)}
            ?.let{candidates->candidates.firstOrNull{it.title==s.title}?:candidates.singleOrNull()}
    }}
    val playable=remember(matches){matches.values.filterNotNull()}
    AlertDialog(onDismissRequest=close,shape=RoundedCornerShape(30.dp),title={Text("导入的歌 · ${songs.size}")},text={
        Column{
            Text("MusicFree v2 备份、Nuclear 歌单、musicdl SongInfo 或 MusicLake Music 的 JSON。读取曲名、歌手和可用时长。",style=MaterialTheme.typography.bodySmall)
            if(loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            if(note.isNotBlank()) Text(note,color=Accent)
            if(playable.isNotEmpty()) TextButton(onClick={main.play(playable); close()}){Text("播放已匹配的 ${playable.size} 首")}
            LazyColumn(Modifier.heightIn(max=350.dp)){
                items(songs){s->
                    val track=matches[s]
                    Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                        Column(Modifier.weight(1f)){
                            Text(s.title,maxLines=2)
                            Text(s.artist+" · "+s.origin,color=Muted,style=MaterialTheme.typography.bodySmall,maxLines=2)
                        }
                        TextButton(onClick={if(track==null) search(s.query) else {main.play(playable,playable.indexOf(track));close()}}){
                            Text(if(track==null)"搜索" else "播放")
                        }
                    }
                }
            }
        }
    },confirmButton={TextButton(enabled=!loading,onClick={picker.launch(arrayOf("application/json","text/plain","application/octet-stream"))}){Text("导入 JSON")}},
    dismissButton={TextButton(onClick=close){Text("完成")}})
}
