package com.wshuai.liyue.player
import org.junit.Assert.*
import org.junit.Test

class LyricsTest {
    @Test fun parse(){
        val l=parseLrc("[ti:晴天]\n[00:01.50]故事的小黄花\n[00:05.123][01:10.00]从出生那年就飘着\n[00:09]\n\n[02:03:45]童年的荡秋千")
        assertEquals(listOf(1500L,5123L,70000L,123450L),l.map{it.timeMs})
        assertEquals("故事的小黄花",l.first().text)
        assertEquals(listOf(LyricLine(-1,"第一行"),LyricLine(-1,"第二行")),parseLrc("第一行\n\n第二行"))
        assertTrue(parseLrc("").isEmpty())
    }
    @Test fun active(){
        val l=parseLrc("[00:01.00]a\n[00:05.00]b\n[00:09.00]c")
        assertEquals(-1,activeLine(l,0))
        assertEquals(0,activeLine(l,1000))
        assertEquals(1,activeLine(l,8999))
        assertEquals(2,activeLine(l,999999))
        assertEquals(-1,activeLine(parseLrc("plain"),5000))
        assertEquals(-1,activeLine(emptyList(),5000))
    }
    @Test fun query(){
        fun q(t:String,a:String="")=lyricQuery(t,a)
        assertEquals("不凡" to "王铮亮",q("《凡人修仙传》主题曲《不凡》王铮亮｜百万级录音棚试听","JLRS-jayfm"))
        assertEquals("不凡" to "王铮亮",q("王铮亮《不凡（动画《凡人修仙传》主题曲）》百万豪装录音棚大声听"))
        assertEquals("不凡" to "王铮亮",q("国漫《凡人修仙传》片头曲——王铮亮-《不凡》，你我皆凡人，你我皆不凡！"))
        assertEquals("不凡" to "王铮亮",q("不凡 (凡人修仙传 结婴曲 高清音源 回顾版MV) / 王铮亮 唱"))
        assertEquals("不凡" to "王铮亮",q("王錚亮 - 不凡"))
        assertEquals("不凡" to "",q("【凡人修仙传】主题曲 不凡 完整版"))
        assertEquals("凡人" to "段奥娟",q("【Hi-Res无损MV|4K】段奥娟《凡人》《凡人修仙传》片尾曲 (韩立✖南宫婉✖元瑶)"))
        assertEquals("晴天" to "周杰伦",q("周杰倫 Jay Chou【晴天 Sunny Day】-Official Music Video","周杰倫 Jay Chou"))
        assertEquals("晴天" to "周杰伦",q("Qing Tian (晴天) - 周杰倫 Jay Chou Carnival World Tour Singapore 2024"))
        assertEquals("晴天" to "周杰伦",q("周杰倫  -  晴天【歌詞】","Yuna Jiang"))
        assertEquals("让酒" to "刘宇宁",q("摩登兄弟劉宇寧《讓酒》Official HD MV"))
        assertEquals("让酒" to "",q("讓酒 (電視劇《沙海》插曲)"))
        assertEquals("江南" to "林俊杰",q("江南 - 林俊杰","林俊杰"))
        assertEquals("争锋" to "",q("【凡人修仙传】韩立vs.乐上师 印象曲《争锋》| Han Li vs. Yue Shangshi Theme | 原创仙侠OST"))
        assertEquals("some song" to "",q("Some Song (Official Video)","Band"))
    }
    @Test fun realWorldTitles(){
        fun q(t:String)=lyricQuery(t,"")
        assertEquals("不凡" to "王铮亮",q("不凡 - 王铮亮 #凡人修仙传 主题曲 动态歌词 Lyrics #古风歌曲 #中国风 #抖音歌曲"))
        assertEquals("天外的天",q("Tales of Herding Gods 牧神记 Opening Theme Full Song 天外的天 The Sky Beyond The Sky").first)
        assertEquals("",q("Tales of Herding Gods 牧神记 Opening Theme Full Song 天外的天 The Sky Beyond The Sky").second)
        assertEquals("式微" to "黄霄云",q("【黄霄雲】新OST《式微》动画《牧神记》片尾曲"))
        assertEquals("天外的天" to "陈楚生",q("陈楚生《天外的天》歌词版 2024-10-22发行【牧神记】动画主题曲"))
        assertEquals("万里游" to "毛不易",q("【OST】《万里游》• 毛不易 以声为引，入此山河，此心无畏，浊酒问道。12月25日等你来赴这场约！ 《剑来 第二季》主题曲 腾讯视频 - 动漫"))
        assertEquals("纵马踏歌行" to "",q("《剑来 第二季》插曲《纵马踏歌行》 锈剑映风雪，长歌贯星河。纵马踏山海，明月照锋瘦！ The Swords S2 腾讯视频 - 动漫"))
        assertEquals("知我" to "",q("世间有我陈平安，尔等休想跨过半步。 剑来片尾曲《知我》 #剑来 #知我 #国漫"))
        assertEquals("追" to "",q("追 (《仙逆剧场版 神临之战》主题曲)"))
        assertEquals("何惜一战" to "张申骋",q("張申騁 《何惜一戰》 仙逆Renegade Immortal EP121初入問鼎 ED #renegadeimmortal #王林"))
        assertEquals("追" to "",q("仙逆丨新年番片头曲《追》正式上线！【仙逆】Renegade Immortal"))
        assertEquals("烽月" to "刘宇宁",q("《烽月》劉宇寧（電視劇《折腰》情感主題曲片尾曲） 官方MV [4K 60HZ超高清畫質]｜騰訊音樂發行頻道"))
        assertEquals("一诺" to "刘宇宁",q("刘宇宁《一诺》（《花开锦绣》电视剧主题曲片尾曲）官方MV"))
        assertEquals("追风" to "刘宇宁",q("劉宇寧《追風》 (《冰湖重生》影視劇主題曲) 官方MV｜騰訊音樂發行頻道"))
        assertEquals("不该" to "周杰伦",q("周杰倫Jay Chou X aMEI【不該 Shouldn't Be】Official MV"))
        assertEquals("大笨钟" to "周杰伦",q("周杰倫 Jay Chou【大笨鐘 Big Ben】Official MV"))
        assertEquals("退后" to "周杰伦",q("周杰倫 Jay Chou【退後 A Step Back】-Official Music Video"))
        assertEquals("江南" to "林俊杰",q("林俊傑 JJ Lin《江南 River South》（王者榮耀特別版｜Honor of Kings Special Version）Official MV"))
        assertEquals("rise without a sound" to "林俊杰",q("林俊傑 JJ Lin “Rise Without A Sound” Official Music Video"))
        assertEquals("愿与愁" to "林俊杰",q("林俊傑 JJ Lin《願與愁 Dust and Ashes》Official Music Video"))
        assertEquals("体面" to "于文文",q("于文文Kelly Yu《体面 Decency》Official Music Video"))
        assertEquals("修炼爱情" to "林俊杰",q("林俊傑 JJ Lin - 修煉愛情 Practice Love (華納official 高畫質HD官方完整版MV)"))
        assertEquals("可惜没如果" to "林俊杰",q("林俊傑 JJ Lin - 可惜沒如果 If Only (華納 Official 高畫質 HD 官方完整版 MV)"))
        assertEquals("abc song" to "",q("ABC Song (華納official 高畫質HD官方完整版MV)"))
    }
    @Test fun neteasePick(){
        val rows=listOf(NeteaseHit(1,"不凡 (伴奏)","王铮亮",211802),NeteaseHit(2,"不凡","王铮亮",211802),
            NeteaseHit(3,"生而不凡","王铮亮",259734),NeteaseHit(4,"不凡","别人",212000))
        assertEquals(2L,pickNetease(rows,"不凡","王铮亮",212_000))
        assertEquals(2L,pickNetease(rows,"不凡","王铮亮",290_000))   // video intro: same singer still accepted
        assertEquals(2L,pickNetease(rows,"不凡","王铮亮",600_000))   // length ranks, it does not reject
        assertEquals(4L,pickNetease(rows,"不凡","别人",0))
        assertEquals(7L,pickNetease(listOf(NeteaseHit(6,"追梦","x",1),NeteaseHit(7,"追","张杰",2),NeteaseHit(8,"追","y",3)),"追","",0))
        assertEquals(2L,pickNetease(rows,"不凡","",211_900))
        assertNull(pickNetease(rows,"晴天","",0))
        assertEquals(5L,pickNetease(listOf(NeteaseHit(5,"讓酒 (電視劇《沙海》插曲)","劉宇寧",266743)),"让酒","刘宇宁",266_000))
    }
    @Test fun pick(){
        val rows=listOf(Triple("别人",200.0,"[00:01.00]x"),Triple("周杰伦",270.0,"plain only"),Triple("周杰伦",271.0,"[00:01.00]晴天"),Triple("周杰伦",316.0,"[00:01.00]live"))
        assertEquals("[00:01.00]晴天",pickLyrics(rows,"周杰伦",270_000))
        assertEquals("[00:01.00]live",pickLyrics(rows,"周杰伦",316_000))
        assertNull(pickLyrics(rows,"周杰伦",600_000))
        assertEquals("[00:01.00]x",pickLyrics(rows,"",201_000))
        assertNull(pickLyrics(emptyList(),"",0))
    }
    @Test fun offsetTagShiftsLines(){
        assertEquals(listOf(500L,4500L),parseLrc("[offset:+500]\n[00:01.00]a\n[00:05.00]b").map{it.timeMs})
        assertEquals(listOf(1250L),parseLrc("[ti:x]\n[offset: -250]\n[00:01.00]a").map{it.timeMs})
        assertEquals(0L,parseLrc("[offset:3000]\n[00:01.00]a").single().timeMs)
        assertEquals(1000L,parseLrc("[offset:]\n[00:01.00]a").single().timeMs)
    }
    @Test fun wordTagsAreRemoved(){
        assertEquals(listOf(LyricLine(12000,"When the night")),parseLrc("[00:12.00]<00:12.00> When <00:12.50> the <00:13:10>night"))
    }
    @Test fun leadingCreditsAreDropped(){
        val l=parseLrc("[00:00.000] 编曲 : 张宝宇\n[00:01.000] 作词 : 薛之谦\n[00:02.000] 混音工程师：某人\n[00:24.150]你停在了这条我们熟悉的街\n[00:30.00]作曲 : 后面的不动")
        assertEquals(listOf("你停在了这条我们熟悉的街","作曲 : 后面的不动"),l.map{it.text})
        assertEquals(listOf("故事的小黄花"),parseLrc("晴天 - 周杰伦\n词：周杰伦\n曲：周杰伦\nProduced by: Jay\n故事的小黄花").map{it.text})
        assertTrue(parseLrc("[00:00.00]作詞：某人\n[00:01.00]作曲：某人").isEmpty())
    }
    @Test fun creditLines(){
        listOf("作词/作曲：林俊杰","制作人 Producer : X","编曲Arranger：X","Lyrics by: X","录音室：X","OP: X").forEach{assertTrue(it,isCreditLine(it))}
        listOf("我说：你好","他写的曲子说：再见","作曲","男：故事的小黄花","Baby: hello",": x","").forEach{assertFalse(it,isCreditLine(it))}
    }
    @Test fun translationIsMergedByTime(){
        val l=mergeTranslation(parseLrc("[00:12.737]I heard\n[00:16.478]That you\n[00:21.00]la la\n[00:30.00]end"),
            parseLrc("[by:x]\n[00:12.737]听说\n[00:16.600]你\n[00:21.00]//\n[00:31.00]太远"))
        assertEquals(listOf("听说","你",null,null),l.map{it.translation})
        assertEquals(listOf(LyricLine(-1,"a")),mergeTranslation(parseLrc("a"),parseLrc("[00:01.00]b")))
    }
    @Test fun storedEntry(){
        val e=LyricEntry("网易云","[00:01.00]hello\n[00:02.00]world",null,listOf("你好","世界"),manual=true)
        assertEquals(e,decodeEntry(encodeEntry(e)))
        assertEquals(e.copy(translated="[00:01.00]嗨",hidden=true),decodeEntry(encodeEntry(e.copy(translated="[00:01.00]嗨",hidden=true))))
        assertNull(decodeEntry("{broken"))
        assertNull(decodeEntry("{}"))
        assertEquals(listOf("你好","世界"),entryLines(e).map{it.translation})
        assertEquals(listOf("嗨",null),entryLines(e.copy(translated="[00:01.00]嗨")).map{it.translation})   // the source's own wins
        assertEquals(listOf(null,null),entryLines(e.copy(ai=listOf("少一行"))).map{it.translation})
    }
    @Test fun whenToOfferTranslation(){
        assertTrue(needsTranslation(parseLrc("[00:01.00]hello")))
        assertFalse(needsTranslation(parseLrc("[00:01.00]故事的小黄花")))
        assertFalse(needsTranslation(listOf(LyricLine(1,"hello","你好"))))
        assertFalse(needsTranslation(emptyList()))
    }
    @Test fun keySeparatesCuts(){
        assertEquals(lyricKey("晴天","周杰伦",270_000),lyricKey("晴天","周杰伦",279_999))
        assertEquals(4,setOf(lyricKey("晴天","周杰伦",270_000),lyricKey("晴天","周杰伦",316_000),lyricKey("晴天","",270_000),lyricKey("江南","周杰伦",270_000)).size)
        assertTrue(lyricKey("a","b",0).matches(Regex("[0-9a-f]{20}")))
    }
    @Test fun missIsRememberedForAWeek(){
        val day=24*60*60*1000L
        assertFalse(missStillCounts(null,day))
        assertTrue(missStillCounts(day,day))
        assertTrue(missStillCounts(day,day*7))
        assertFalse(missStillCounts(day,day*8))
        assertFalse(missStillCounts(day*2,day))
    }
    @Test fun onlyACompleteSearchIsAMiss(){
        val none:()->String?={null}
        val broken:()->String?={throw java.io.IOException("offline")}
        val hit:()->String?={"x"}
        assertTrue(firstFound(listOf(none,none)).isMiss)
        assertTrue(firstFound(listOf(none,broken)).let{!it.isMiss&&it.failed})
        assertTrue(firstFound(listOf(broken,none)).failed)
        assertEquals("x",firstFound(listOf(broken,hit)).value)
        assertFalse(firstFound(listOf(hit,broken)).failed)
    }
    @Test fun positionBetweenReports(){
        assertEquals(1300L,estimatePosition(1000,300,true,60_000))
        assertEquals(1000L,estimatePosition(1000,300,false,60_000))
        assertEquals(1000L+MAX_GUESS_MS,estimatePosition(1000,99_000,true,60_000))
        assertEquals(1200L,estimatePosition(1000,300,true,1200))
        assertEquals(1300L,estimatePosition(1000,300,true,0))
    }
    @Test fun highlightDoesNotFlicker(){
        val l=parseLrc("[00:01.00]a\n[00:05.00]b\n[00:09.00]c")
        assertEquals(1,steadyLine(l,4950,1))   // the report is a little behind the estimate
        assertEquals(0,steadyLine(l,4000,1))   // a real seek back
        assertEquals(0,steadyLine(l,4950,0))
        assertEquals(2,steadyLine(l,9000,1))
        assertEquals(0,steadyLine(l,4950,9))
        assertEquals(1000L,untilNextLine(l,0))
        assertEquals(50L,untilNextLine(l,4950))
        assertNull(untilNextLine(l,9000))
        assertNull(untilNextLine(parseLrc("plain"),0))
    }
    @Test fun manualOffset(){
        assertEquals(4500L,seekTarget(5000,500))
        assertEquals(0L,seekTarget(200,500))
        assertEquals(5500L,seekTarget(5000,-500))
        assertEquals(500L,stepOffset(0,OFFSET_STEP_MS))
        assertEquals(60_000L,stepOffset(60_000,OFFSET_STEP_MS))
        assertEquals("",offsetLabel(0))
        assertEquals("提前 0.5 秒",offsetLabel(500))
        assertEquals("延后 2 秒",offsetLabel(-2000))
        // Seeking to a tapped line makes exactly that line current.
        val l=parseLrc("[00:01.00]a\n[00:05.00]b")
        assertEquals(1,activeLine(l,seekTarget(5000,1500)+1500))
    }
    @Test fun candidateOrder(){
        fun c(name:String,ms:Long,text:String)=LyricCandidate(name,"x",ms,"s",text)
        val rows=listOf(c("别的歌",270_000,"[00:01.00]1"),c("晴天",270_000,"plain"),c("晴天",316_000,"[00:01.00]2"),c("晴天 (Live)",271_000,"[00:01.00]3"),c("晴天",1,"plain"))
        assertEquals(listOf("[00:01.00]3","[00:01.00]2","plain","[00:01.00]1"),rankCandidates(rows,"晴天",270_000).map{it.text})
    }
    @Test fun translatedVersionMustBeTheSameRecording(){
        val c=LyricCandidate("Someone Like You","Adele",285_240,"网易云","x")
        assertTrue(sameRecording(c,"adele",284_000))
        assertFalse(sameRecording(c,"adele",300_000))
        assertFalse(sameRecording(c,"",285_000))
        assertFalse(sameRecording(c,"someone",285_000))
    }
    @Test fun creditsBelowCreditsAreDropped(){
        val l=listOf("作词 : 林夕","音乐总监 : 某某","OP : JFJ","录音室 : Hideout Studio(LV)/Bloom Studio","混音师 : 许环良","假如把犯得起的错","他说：别走").map{LyricLine(0,it)}
        assertEquals(listOf("假如把犯得起的错","他说：别走"),dropCredits(l).map{it.text})
        // Without credits at the top nothing is taken for one.
        val plain=listOf("他说：别走","作词 : 林夕").map{LyricLine(0,it)}
        assertEquals(2,dropCredits(plain).size)
        val duet=listOf("作词 : 林夕","男：故事的小黄花","女：从出生那年就飘着").map{LyricLine(0,it)}
        assertEquals(2,dropCredits(duet).size)
    }
}
