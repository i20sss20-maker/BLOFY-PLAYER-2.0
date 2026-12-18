package com.ipvio.stream

import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.*
import java.io.File
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

internal object HomeProbe6101{
    var movies=emptyList<Int>()
    var series=emptyList<Int>()
    var banner=emptyList<Int>()
    fun observe(m:List<Item>,s:List<Item>,b:List<Item>){
        movies=m.map{it.tmdb}
        series=s.map{it.tmdb}
        banner=b.map{it.tmdb}
    }
}

/** CI debug only. No customer data, links, credentials or network fixtures. */
@Composable
internal fun V6101Screens(c: MainActivity){
    val out=remember{File(c.filesDir,"qa_screen")}
    val next=remember{File(c.filesDir,"qa_next")}
    var page by remember{mutableIntStateOf(0)}
    var library by remember{mutableStateOf<BrowseState?>(null)}
    remember {
        check(BuildConfig.DEBUG && c.packageName=="tv.blofy.player.v2.stream.test")
        General.setLang(c,"ar")
        AppSettings.init(c); WatchStore.init(c); History.init(c); Library.init(c)
        QualityStore.init(c); PrivateCats.init(c); PlaybackPrefs.init(c); PlayerSync.init(c)
        AudioLevel.init(c); DeadLinks.init(c); ChannelLists.init(c); Reminders.init(c)
        Look.motionChoice=2
        true
    }
    when(page){
        0 -> BrandMark()
        1 -> AddPlaylistScreen {}
        2 -> PlaylistLoadingOverlay()
        3 -> library?.let{ BrowseScreen(it,rememberLazyGridState(),2,{},{},{},all=it.req.items) }
        4 -> DownloadsTab(7,{},{})
        6 -> androidx.compose.foundation.layout.Column(
            androidx.compose.ui.Modifier.fillMaxSize().background(Bg).verticalScroll(rememberScrollState()).padding(22.dp),
            verticalArrangement=androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)){ HomeLayoutPage(c) }
        5 -> HomeScreen(0,{},remember{List(11){androidx.compose.foundation.lazy.LazyListState()}},{},{},{_,_->},{},{},{})
    }
    LaunchedEffect(Unit){
        var phase="entry"
        suspend fun ready(name:String){
            phase=name
            out.writeText(name)
            withTimeout(45_000L){while(!next.exists())delay(100)}
            next.delete()
        }
        try{
            withFrameNanos{}
            delay(if(DevicePerf.lightNavigation||DevicePerf.reduceVisuals)430 else 930)
            val root=c.window.decorView
            if(root.width>0&&root.height>0){
                val snapshot=android.graphics.Bitmap.createBitmap(root.width,root.height,android.graphics.Bitmap.Config.ARGB_8888)
                android.view.PixelCopy.request(c.window,snapshot,{status->
                    if(status==android.view.PixelCopy.SUCCESS)File(c.filesDir,"qa_intro.png").outputStream().use{
                        snapshot.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)
                    }
                    snapshot.recycle()
                },android.os.Handler(android.os.Looper.getMainLooper()))
            }
            withTimeout(15_000L){while(!BlofyLaunch.dismissed)delay(100)}
            phase="settings"
            val cached=BlofyCentralServices.PosterScores(7.0,8.0,trakt=8.4,rtCritics=0.0,rtAudience=94.0)
            val bucket="4".repeat(64)
            BlofyRatingRetention.putAll(bucket,cached,900000L)
            check(BlofyRatingRetention.getAll(bucket)==cached)
            BlofyRatingRetention.putAll(bucket,BlofyCentralServices.PosterScores(7.1,null),900000L)
            check(BlofyRatingRetention.getAll(bucket)==cached.copy(imdb=7.1))
            check(BlofyRatingRetention.getAll("5".repeat(64))==null)
            AppSettings.setBrowseSort(c,6)
            AppSettings.setCardW(c,190)
            General.setHomeMin(c,4)
            General.setHomeSource(c,2)
            General.setHeroSec(c,6)
            General.setHomeClassic(c,true)
            General.setTrailerHome(c,false)
            General.setTrailerPreview(c,false)
            BlofyUiAudio.setTrailerSound(c,false)
            BlofyUiAudio.setPreviewAudio(c,false)
            General.init(c)
            BlofyUiAudio.init(c)
            check(General.homeMin==4&&General.homeSource==2&&General.heroSec==6&&General.homeClassic)
            check(!General.trailerHome&&!General.trailerPreview&&!BlofyUiAudio.trailerSound)
            SettingsReset.page(c,SettingsResetLogic.VIEW)
            check(AppSettings.browseSort== -1&&AppSettings.cardW==150)
            check(General.homeMin==3&&General.homeSource==0&&General.heroSec==9&&!General.homeClassic)
            check(!General.trailerHome&&!General.trailerPreview&&!BlofyUiAudio.trailerSound)
            General.setHomeMin(c,5)
            SettingsReset.page(c.applicationContext,SettingsResetLogic.GENERAL)
            check(General.trailerHome&&General.trailerPreview&&BlofyUiAudio.trailerSound)
            check(General.homeMin==5&&!BlofyUiAudio.previewAudio)
            General.setHomeMin(c,3)
            page=1
            delay(1900)
            ready("entry")
            page=2
            delay(1400)
            ready("loading")
            phase="db"
            val rows=withContext(Dispatchers.IO){
                val key=610130
                val writer=checkNotNull(CatalogWriter.start(c,key,true))
                val playlist=buildString{
                    appendLine("#EXTM3U")
                    for(n in 1..120){
                        val genre=when(n%3){0->"أكشن";1->"Action";else->"Drama"}
                        appendLine("#EXTINF:-1 genre=\"$genre\" group-title=\"Films\",Sample $n (2026)")
                        appendLine("https://example.invalid/movie/test/test/$n.mp4")
                    }
                }
                val parsed=M3uParser.parseLines(playlist.lineSequence(),allLangs=true,sink=writer.sink)
                check(parsed.items.size==120)
                check(writer.finish(parsed,emptySet(),emptyList(),all=true))
                val db=checkNotNull(Catalog.get(c,key))
                check("Action" in db.genreHints(Kind.MOVIE,null))
                val cards=db.cardsByRow(LongArray(120){it.toLong()+1L},true)
                check(cards.size==120)
                check(cards.values.count{BlofyGenreAliases.matches("Action",it,null)}==80)
                parsed.items
            }
            phase="filter"
            DemoMode.enter()
            PlaylistStore.showDemo(rows)
            val view=BrowseState(BrowseReq("الأفلام",rows)).apply{genre="Action"}
            library=view
            page=3
            withTimeout(25_000L){while(view.lastList==null)delay(100)}
            check(view.lastList?.size==80)
            delay(1500)
            ready("action")
            view.genre=null
            withTimeout(25_000L){while(view.lastList?.size!=120)delay(100)}
            delay(900)
            ready("all")
            page=4
            delay(1500)
            ready("downloads")
            phase="ranks"
            val ranked=buildList<Item>{
                for(kind in listOf(Kind.MOVIE,Kind.SERIES))for(n in 0..12){
                    val number=n%12
                    val code=(if(kind==Kind.MOVIE)1000 else 2000)+number
                    val name=(if(kind==Kind.MOVIE)"فيلم تجريبي" else "مسلسل تجريبي")+" "+number+(if(n==12)" 4K" else "")
                    val row=Item("test-$kind-$n",kind,name,2026,"",null,"Group",tmdb=code)
                    val imdb=when(number%4){0->"8.1";1->"6.2";2->null;else->"9.2"}
                    MetaRepo.memPut(row.mk,Meta(code,kind==Kind.SERIES,null,null,"نموذج لاختبار ترتيب الأعمال وتبديل مصدر التقييم",if(number%4==2)7.5 else 8.5,"2026",imdbRating=imdb,checked=true,uiLang="ar"))
                    add(row)
                }
            }
            clearHomeCache()
            PlaylistStore.showDemo(ranked)
            HomeFlags.heroDone=true
            page=5
            suspend fun verify(name:String,classes:Set<Int>){
                phase=name
                val movies=(1000..1011).filter{it%4 in classes}
                val series=(2000..2011).filter{it%4 in classes}
                withTimeout(20_000L){
                    while(HomeProbe6101.movies.sorted()!=movies||HomeProbe6101.series.sorted()!=series)delay(100)
                }
                check(HomeProbe6101.banner.size==6&&HomeProbe6101.banner.distinct().size==6)
                check(HomeProbe6101.banner.all{it in movies||it in series})
                val grid=BrowseState(BrowseReq("test",ranked,2,homeRatingSource=General.homeSource,homeMinRating=General.homeMin))
                check(grid.minRi==General.homeMin&&grid.ratingSource==General.homeSource&&grid.sort==2)
            }
            verify("auto",setOf(0,2,3))
            delay(1450)
            ready("home")
            General.setHomeSource(c,1)
            verify("imdb",setOf(0,3))
            General.setHomeMin(c,5)
            verify("nine",setOf(3))
            General.setHomeSource(c,2)
            General.setHomeMin(c,4)
            verify("tmdb",setOf(0,1,3))
            SettingsReset.page(c,SettingsResetLogic.VIEW)
            verify("default",setOf(0,2,3))
            General.setHomeSource(c,3)
            verify("trakt",setOf(0,1,2,3))
            General.setHomeSource(c,4)
            verify("critics",setOf(0,1,2,3))
            General.setHomeSource(c,5)
            verify("audience",setOf(0,1,2,3))
            General.setHomeSource(c,0)
            verify("again",setOf(0,2,3))
            page=6
            delay(1200)
            ready("settings")
            out.writeText("DONE")
        }catch(e:Exception){
            out.writeText("FAILED_"+phase)
        }
    }
}
