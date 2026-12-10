"""Account-scoped transport only. Do not change native renderers, decoder selection,
buffering, playlist loader, or production signing. Code activation remains gated
until the paid catalogue, identity migration, and device playback are certified."""
from pathlib import Path
import shutil
import sys
root=Path(sys.argv[1])
src=root/"app/src/main/java/com/ipvio/stream"
def patch(p,old,new,count=1):
    text=p.read_text()
    assert text.count(old)==count,(p.name,old,text.count(old))
    p.write_text(text.replace(old,new))
shutil.copyfile(Path(__file__).parent/"overlay/BlofyScopedPlayback.kt",src/"BlofyScopedPlayback.kt")
patch(root/"app/build.gradle.kts",'    implementation("androidx.media3:media3-exoplayer:1.11.1")',
    '    implementation("androidx.media3:media3-exoplayer:1.11.1")\n    implementation("androidx.media3:media3-datasource-okhttp:1.11.1")')
patch(src/"PlayerScreen.kt",
    'TapAwareDataSource.Factory(DownloadStore.playbackFactory(ctx, HostFailover.DataSourceWrapper.Factory(DefaultDataSource.Factory(ctx, http))))',
    'TapAwareDataSource.Factory(BlofyScopedPlayback.guard(ctx,DownloadStore.playbackFactory(ctx,BlofyScopedPlayback.network(ctx,HostFailover.DataSourceWrapper.Factory(DefaultDataSource.Factory(ctx,http))))))')
patch(src/"DownloadStore.kt",
    'DownloadManager(app, db, cache, DefaultDataSource.Factory(app, http), Executors.newFixedThreadPool(2))',
    'DownloadManager(app, db, cache, BlofyScopedPlayback.network(app, DefaultDataSource.Factory(app, http)), Executors.newFixedThreadPool(2))')
for name in ["LivePreview.kt","DualView.kt","MediaProbe.kt"]:
    patch(src/name,'HostFailover.DataSourceWrapper.Factory(DefaultDataSource.Factory(ctx, http))',
        'BlofyScopedPlayback.network(ctx,HostFailover.DataSourceWrapper.Factory(DefaultDataSource.Factory(ctx,http)))')
patch(src/"DetailScreen.kt",'fun openExternal(ctx: Context, url: String, title: String) {\n',
    '''fun openExternal(ctx: Context, url: String, title: String) {
    if(BlofyScopedPlayback.reserved(url)){
        AppToast.show(ctx,if(Lang.code()=="ar")"هذا المحتوى يعمل داخل BLOFY فقط." else "This content plays inside BLOFY only.",true)
        return
    }
''')
print("BLOFY_SECURE_MEDIA=STAGED_PLAYER_DOWNLOAD_PREVIEW_PROBE")
