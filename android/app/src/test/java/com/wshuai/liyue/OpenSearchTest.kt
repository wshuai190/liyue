package com.wshuai.liyue
import com.wshuai.liyue.player.*
import org.junit.Assert.*
import org.junit.Test

class OpenSearchTest {
    @Test fun hanzi(){
        assertEquals("让酒 刘宇宁 电视剧 归期",toSimplified("讓酒 劉宇寧 電視劇 歸期"))
        assertEquals("古風 鋼琴 京劇",toTraditional("古风 钢琴 京剧"))
        assertEquals("abc 123",toSimplified("abc 123"))
        assertEquals(localSearchKey("陳奕迅 愛情轉移"),localSearchKey("陈奕迅 爱情转移"))
        assertTrue(libraryTerms("笑傲江湖 许冠杰").all{it in localSearchKey("許冠傑 - 笑傲江湖 (電影主題曲)")})
    }
    @Test fun licences(){
        assertEquals("CC0",openLicense("http://creativecommons.org/publicdomain/zero/1.0/"))
        assertEquals("CC0",openLicense("https://creativecommons.org/publicdomain/zero/1.0"))
        assertEquals("公有领域",openLicense("https://creativecommons.org/publicdomain/mark/1.0/"))
        assertEquals("公有领域",openLicense("http://creativecommons.org/licenses/publicdomain/"))
        assertEquals("CC BY-NC-ND 3.0",openLicense("http://creativecommons.org/licenses/by-nc-nd/3.0/"))
        assertEquals("CC BY-NC-SA 3.0",openLicense("http://creativecommons.org/licenses/by-nc-sa/3.0/us/"))
        assertEquals("CC BY 4.0",openLicense("https://www.creativecommons.org/licenses/by/4.0/deed.en"))
        for(bad in listOf("","https://example.org/licenses/by/4.0/","https://creativecommons.org.invalid/licenses/by/4.0/",
            "https://creativecommons.org/licenses/sampling/1.0/","https://creativecommons.org/licenses/by/9.9/",
            "https://creativecommons.org/","all rights reserved","https://creativecommons.org/licenses/by/4.0/../../x"))
            assertNull(bad,openLicense(bad))
    }
    @Test fun terms(){
        val t=openTerms("古風 音乐")
        assertEquals(listOf("古风"),t.map{it.word})
        assertEquals(listOf("古风","古風","chinese traditional","chinese folk"),t.single().forms)
        assertEquals(listOf("guqin","古琴"),openTerms("Guqin").single().forms)
        assertEquals(listOf("音乐"),openTerms("音乐").map{it.word})
        assertEquals(listOf("周杰伦","晴天"),openTerms("周杰倫  晴天!").map{it.word})
        assertTrue(openTerms(" ！ ").isEmpty())
        assertEquals(5,openTerms("a1 b2 c3 d4 e5 f6 g7").size)
    }
    @Test fun queries(){
        val t=openTerms("钢琴 雨声")
        val strict=openQuery(t,OpenTier.STRICT)
        assertTrue(strict.startsWith("mediatype:audio AND licenseurl:*creativecommons.org* AND format:MP3 AND NOT collection:(stream_only"))
        assertTrue(strict.endsWith("(title:(\"钢琴\" OR \"鋼琴\" OR \"piano\") OR creator:(\"钢琴\" OR \"鋼琴\" OR \"piano\") OR subject:(\"钢琴\" OR \"鋼琴\" OR \"piano\")) AND " +
            "(title:(\"雨声\" OR \"雨聲\" OR \"rain\") OR creator:(\"雨声\" OR \"雨聲\" OR \"rain\") OR subject:(\"雨声\" OR \"雨聲\" OR \"rain\"))"))
        assertTrue(openQuery(t,OpenTier.WIDE).endsWith("AND (\"钢琴\" OR \"鋼琴\" OR \"piano\") AND (\"雨声\" OR \"雨聲\" OR \"rain\")"))
        assertTrue(openQuery(t,OpenTier.ANY).contains(") OR (title:"))
        assertEquals(3,openTiers(t).size)
        // Words such as OST never widen a search on their own.
        val ost=openTerms("凡人修仙傳 動畫 原聲帶")
        assertEquals(listOf("凡人修仙传","动画","ost"),ost.map{it.word})
        assertFalse(openQuery(ost,OpenTier.ANY).contains("soundtrack"))
        assertTrue(openQuery(ost,OpenTier.ANY).endsWith("AND ((title:(\"凡人修仙传\" OR \"凡人修仙傳\") OR creator:(\"凡人修仙传\" OR \"凡人修仙傳\") OR subject:(\"凡人修仙传\" OR \"凡人修仙傳\")))"))
        assertEquals(2,openTiers(openTerms("动画 原声带")).size)
        assertFalse(keepLoose(OpenDoc("a","Gearveil Chronicles OST",subject="动画"),ost))
        assertTrue(keepLoose(OpenDoc("a","凡人修仙傳 原聲帶"),ost))
        assertFalse(keepLoose(OpenDoc("a","凡人修仙傳"),ost))
        assertTrue(keepLoose(OpenDoc("a","周杰倫 訪談"),openTerms("周杰伦 晴天")))
        assertEquals(listOf(OpenTier.STRICT,OpenTier.WIDE),openTiers(openTerms("古琴")))
        // Query text cannot break out of its quotes.
        assertFalse(openQuery(openTerms("a\" OR licenseurl:* \"b"),OpenTier.WIDE).contains("licenseurl:* "))
    }
    @Test fun ranking(){
        val t=openTerms("古琴")
        val sermon=OpenDoc("sermon","主日講道",downloads=90000)
        val subject=OpenDoc("subject","Qiu feng ci",subject="Guqin Chinese music",downloads=1990)
        val title=OpenDoc("title","七线古琴独奏：醉渔唱晚","卫仲乐",downloads=10)
        val label=OpenDoc("label","MASERPAN - Guqin","MASERPAN",collections=listOf("jamendo-albums"),downloads=5)
        assertEquals(listOf("title","label","subject","sermon"),rankOpen(listOf(sermon,subject,title,label,title),t).map{it.id})
        // The word itself outranks its alias.
        val pipa=openTerms("琵琶")
        assertEquals(listOf("zh","en"),rankOpen(listOf(OpenDoc("en","Praia da Pipa",collections=listOf("jamendo-albums"),downloads=999),
            OpenDoc("zh","弹起我心爱的土琵琶")),pipa).map{it.id})
        val both=openTerms("piano rain")
        assertTrue(openScore(OpenDoc("a","Piano in the Rain"),both)>openScore(OpenDoc("b","Piano"),both))
    }
    @Test fun files(){
        val t=openTerms("guqin")
        val list=listOf(
            OpenFile("cover.jpg",size=10),
            OpenFile("01 - Intro.mp3","Intro",size=100),
            OpenFile("02 - Guqin.mp3","古琴曲",size=100),
            OpenFile("02 - Guqin_64kb.mp3","古琴曲",size=50,original=false),
            OpenFile("03.mp3",size=100),
            OpenFile("04.mp3","Four",size=MAX_OPEN_BYTES+1),
            OpenFile("sub/05.mp3","Five",size=100),
            OpenFile("06.mp3","Six",size=100,restricted=true),
            OpenFile("07.mp3","Seven",size=100),
        )
        assertEquals(listOf("02 - Guqin.mp3","01 - Intro.mp3","03.mp3"),pickFiles(list,t).map{it.name})
        // Without a file-level match an item contributes fewer files.
        assertEquals(listOf("01 - Intro.mp3","02 - Guqin.mp3"),pickFiles(list,openTerms("erhu")).map{it.name})
        assertEquals("孟小冬 奇冤报",OpenFile("孟小冬 奇冤报.mp3","ÃÏÐ¡¶¬¡¶ÆæÔ©±¨¡·1920").display)
        assertEquals("Música de cámara",OpenFile("a.mp3","Música de cámara").display)
        assertEquals("°h«á",OpenFile("x.mp3","°h«á").title)
        assertEquals("x",OpenFile("x.mp3","°h«á").display)
        assertEquals("03",list[4].display)
        // Derivatives are used when the item has no original MP3.
        assertEquals(listOf("a.mp3"),pickFiles(listOf(OpenFile("a.flac",size=9),OpenFile("a.mp3",size=9,original=false)),t).map{it.name})
        assertTrue(pickFiles(listOf(OpenFile("a.ogg",size=9)),t).isEmpty())
    }
    @Test fun commercial(){
        val jay=listOf(CatalogSong("周杰倫","退後","依然范特西"),CatalogSong("周杰倫","晴天","葉惠美"))
        assertEquals("周杰倫 退後",catalogTerm("周杰倫","周杰倫 退後 [192kHz]"))
        assertEquals("上海合唱团 弹起我心爱的土琵琶",catalogTerm("上海合唱团","580847 上海合唱团 弹起我心爱的土琵琶"))
        assertEquals("《讓酒》 刘宇宁",catalogTerm("","《讓酒》 - 刘宇宁 (Live)"))
        assertTrue(looksCommercial("周杰伦 Jay Chou",listOf("周杰倫 退後 [192kHz]"),jay))
        assertTrue(looksCommercial("",listOf("合集","周杰倫 - 晴天"),jay))
        assertTrue(looksCommercial("周杰倫",listOf("葉惠美 專輯","01"),jay))
        assertFalse(looksCommercial("卫仲乐",listOf("七线古琴独奏：醉渔唱晚"),listOf(CatalogSong("華夏民族樂團","醉漁唱晚 (古琴獨奏)"))))
        // A catalogue artist called "Rain" does not make a rain recording commercial.
        val rain=listOf(CatalogSong("Rain","Thunderstorm"))
        assertFalse(looksCommercial("soundica",listOf("Thunderstorm with Soft Rain"),rain))
        assertFalse(looksCommercial("",listOf("Thunderstorm with Soft Rain"),listOf(CatalogSong("Ra","Thunderstorm"))))
        assertFalse(looksCommercial("周杰倫",listOf("訪談錄音"),jay))
        assertFalse(looksCommercial("anyone",listOf("anything"),emptyList()))
        assertTrue(looksRipped("[CDRIP] Chinese Music CD: 周杰伦","Polydor, PolyGram Records Ltd., Hong Kong"))
        assertTrue(looksRipped("Album 2004 FLAC"))
        assertFalse(looksRipped("七线古琴独奏：醉渔唱晚","卫仲乐","古琴 78rpm"))
        assertFalse(looksRipped("Thunderstorm with Soft Rain","soundica"))
    }
    @Test fun summary(){
        assertEquals("可保存 · 1",OpenFound(listOf(Track("a")),OpenTier.STRICT).info)
        assertEquals("可保存 · 2 · 含简介匹配 · 1 条许可存疑",OpenFound(listOf(Track("a"),Track("b",license=DOUBTFUL_LICENSE)),OpenTier.WIDE).info)
        assertEquals("Internet Archive 暂无匹配的开放音频",OpenFound(emptyList()).info)
    }

}
