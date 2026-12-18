package com.ipvio.stream

import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.*
import java.io.File
import kotlinx.coroutines.*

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
            out.writeText("DONE")
        }catch(e:Exception){
            out.writeText("FAILED_"+phase)
        }
    }
}
