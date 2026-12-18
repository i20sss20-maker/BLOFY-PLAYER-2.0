@file:OptIn(androidx.media3.common.util.UnstableApi::class)
package com.ipvio.stream

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.offline.DefaultDownloadIndex
import java.io.File
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun V61Download(activity: MainActivity) {
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            val log=File(activity.filesDir,"qa_download")
            var stage="setup"
            log.writeText("")
            try {
                val data=ByteArray(512*1024){ ((it*17) xor (it ushr 10)).toByte() }
                val cut=data.size/4
                val offsets=CopyOnWriteArrayList<Int>()
                val db=StandaloneDatabaseProvider(activity)
                val index=DefaultDownloadIndex(db)
                val dir=File(activity.cacheDir,"probe-"+System.nanoTime())
                ServerSocket(0,4,InetAddress.getByName("127.0.0.1")).use { server ->
                    val uri="http://127.0.0.1:"+server.localPort+"/fixture.mp4"
                    thread(isDaemon=true,name="local-range") {
                        while(!server.isClosed){
                            val socket=try{server.accept()}catch(_:java.io.IOException){break}
                            try {
                                socket.use {
                                    it.soTimeout=5000
                                    val reader=it.getInputStream().bufferedReader(Charsets.US_ASCII)
                                    val headers=generateSequence{reader.readLine()}.takeWhile{line->line.isNotEmpty()}.take(40).toList()
                                    val range=headers.firstOrNull{line->line.startsWith("Range:",true)}
                                    val bounds=range?.substringAfter("bytes=")?.split("-")
                                    val start=bounds?.first()?.toInt()?:0
                                    val end=bounds?.getOrNull(1)?.toIntOrNull()?.coerceAtMost(data.lastIndex)?:data.lastIndex
                                    offsets.add(start)
                                    val status=if(range==null)"200 OK" else "206 Partial Content"
                                    val cr=if(range==null)"" else "Content-Range: bytes $start-$end/${data.size}\r\n"
                                    val size=end-start+1
                                    val response="HTTP/1.1 $status\r\n${cr}Accept-Ranges: bytes\r\nContent-Length: $size\r\nConnection: close\r\n\r\n"
                                    val output=it.getOutputStream()
                                    output.write(response.toByteArray(Charsets.US_ASCII))
                                    output.write(data,start,size)
                                    output.flush()
                                }
                            } catch(_:java.io.IOException) { /* Reader deliberately disconnects after a prefix. */ }
                        }
                    }
                    val record=DoneListLogic.Item("fixture","fixture",uri,data.size.toLong())
                    val spec=DataSpec.Builder().setUri(uri).setLength(record.bytes).build()
                    fun source(cache:SimpleCache)=CacheDataSource.Factory().setCache(cache)
                        .setUpstreamDataSourceFactory(DefaultHttpDataSource.Factory().setConnectTimeoutMs(3000).setReadTimeoutMs(5000))
                        .createDataSourceForDownloading()
                    fun valid(cache:SimpleCache)=DownloadStore.localAvailable(cache,index,record)
                    fun exact(cache:SimpleCache):Boolean {
                        val bytes=java.io.ByteArrayOutputStream()
                        cache.getCachedSpans(uri).forEach{span->bytes.write(checkNotNull(span.file).readBytes())}
                        return bytes.toByteArray().contentEquals(data)
                    }
                    stage="partial"
                    val first=SimpleCache(dir,NoOpCacheEvictor(),db)
                    try {
                        val reader=source(first)
                        val prefix=ByteArray(cut)
                        var n=0
                        try{
                            reader.open(spec)
                            while(n<cut){
                                val read=reader.read(prefix,n,cut-n)
                                check(read>0)
                                n+=read
                            }
                        } finally { reader.close() }
                        check(prefix.contentEquals(data.copyOf(cut)))
                        check(first.getCachedLength(uri,0,record.bytes)==cut.toLong()&&!valid(first))
                        log.appendText("PARTIAL_REJECTED\n")
                    } finally { first.release() }
                    stage="resume"
                    val restored=SimpleCache(dir,NoOpCacheEvictor(),db)
                    try {
                        CacheWriter(source(restored),spec,null,null).cache()
                        check(offsets.toList()==listOf(0,cut))
                        check(valid(restored)&&exact(restored))
                        log.appendText("RANGE_RESUME_131072_EXACT_524288\n")
                        stage="hole"
                        restored.removeSpan(restored.getCachedSpans(uri).first())
                        check(!valid(restored))
                        CacheWriter(source(restored),spec,null,null).cache()
                        check(valid(restored)&&exact(restored))
                        log.appendText("HOLE_REPAIRED\n")
                        stage="truncate"
                        val tail=restored.getCachedSpans(uri).last()
                        RandomAccessFile(checkNotNull(tail.file),"rw").use{it.setLength(tail.length-1)}
                        check(!valid(restored))
                        log.appendText("TRUNCATION_REJECTED\n")
                        stage="space"
                        val available=DownloadLogic.MIN_FREE_BYTES+record.bytes-cut
                        check(DownloadReliability.hasRoom(available,record.bytes,cut.toLong()))
                        check(!DownloadReliability.hasRoom(available-1,record.bytes,cut.toLong()))
                        log.appendText("SPACE_BOUNDARY\n")
                    } finally { restored.release() }
                }
                db.close()
                log.appendText("DONE\n")
            } catch(t:Throwable) {
                log.appendText("FAILED "+stage+" "+t.javaClass.simpleName+"\n")
            }
        }
    }
}
