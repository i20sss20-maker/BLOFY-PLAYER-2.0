import 'dart:async';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'library_tiles.dart';
import '../catalog/catalog_item.dart';
import '../catalog/catalog_store.dart';
import '../catalog/catalog_sync.dart';
import '../identity/stream_identity.dart';
import '../identity/legacy_migration.dart';
import '../catalog/episode.dart';
import '../player/secure_media3.dart';
import '../player/mpv_vod_page.dart';
import '../player/secure_vlc.dart';
import '../player/engine_contract.dart';
import '../player/engine_policy.dart';
import '../player/playback_outcome.dart';
import '../ai/stream_ai.dart';
import 'ai_search_page.dart';
import 'movie_details.dart';
import 'episode_picker.dart';
import '../offline/offline_store.dart';
import '../offline/downloads_page.dart';
import '../identity/external_profile.dart';
import '../external/external_sources_page.dart';

class LibraryPage extends StatefulWidget {
  final StreamIdentity identity;
  final CatalogStore store;
  final CatalogSync sync;
  const LibraryPage({super.key, required this.identity, required this.store, required this.sync});
  @override
  State<LibraryPage> createState() => _LibraryPageState();
}
class _LibraryPageState extends State<LibraryPage> with WidgetsBindingObserver {
  final code = TextEditingController();
  final search = TextEditingController();
  String? account;
  String status = '';
  bool busy = false, loading = true, migrationBlocked=false;
  bool cameraAvailable=false;
  bool previewEnabled=false,previewAudible=true,previewReady=false;
  String? previewTitle;
  Timer? previewDelay;
  int previewEpoch=0;
  static const previewChannel=MethodChannel('blofy/stream57/preview');

  Future<void> stopPreview()async{
    previewDelay?.cancel();++previewEpoch;
    if(mounted)setState(()=>previewTitle=null);
    try{await previewChannel.invokeMethod<void>('stop');}catch(_){}
  }
  void focusPreview(Map<String,Object?> row){
    if(!previewEnabled || !previewReady || busy || opening || kind!=CatalogKind.live ||
        WidgetsBinding.instance.lifecycleState!=AppLifecycleState.resumed)return;
    previewDelay?.cancel();
    final epoch=++previewEpoch;
    previewDelay=Timer(const Duration(milliseconds:900),()async{
      final owner=account;
      final token=await widget.identity.token();
      if(!mounted || epoch!=previewEpoch || owner==null || token==null ||
          await widget.identity.account()!=owner || !mounted || epoch!=previewEpoch ||
          busy || opening || !previewEnabled || !previewReady || kind!=CatalogKind.live)return;
      try{
        final ok=await previewChannel.invokeMethod<bool>('start',{
          'id':row['id'] as String,'token':token,'audible':previewAudible});
        if(mounted && epoch==previewEpoch)setState(()=>previewTitle=ok==true?row['name'] as String:null);
      }catch(_){}
    });
  }
  CatalogKind kind = CatalogKind.live;
  List<Map<String,Object?>> rows = [];
  int request = 0;
  Timer? debounce, automatic;
  DateTime? lastCheck;
  bool opening = false;
  String vodChoice = 'auto';
  String? categoryId;
  bool favoritesOnly = false;
  bool historyOnly = false;
  int offset = 0;
  List<Map<String,Object?>> categories = [];
  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    automatic = Timer.periodic(const Duration(minutes:15), (_) => autoRefresh());
    initialize();
  }
  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed) autoRefresh();
    else {unawaited(stopPreview());}
  }
  Future<void> autoRefresh() async {
    if (!mounted || opening || busy || account == null ||
        WidgetsBinding.instance.lifecycleState != AppLifecycleState.resumed) return;
    final now = DateTime.now();
    if (lastCheck != null && now.difference(lastCheck!) < const Duration(minutes:5)) return;
    lastCheck = now;
    await refresh(force:false);
  }
  Future<void> initialize() async {
    try {
      try {
        cameraAvailable=await const MethodChannel('blofy/stream57/scan')
          .invokeMethod<bool>('available') ?? false;
      }catch(_){}
      await LegacyMigration.run(widget.identity,widget.store);
      final saved = await widget.identity.account();
      if (!mounted) return;
      setState(() { account = saved; loading = false; });
      await load();
      await autoRefresh();
    } catch (_) {
      if (mounted) setState(() { loading=false; migrationBlocked=true; status='تعذر قراءة الاشتراك المحفوظ. لم تتغير بياناتك السابقة'; });
    }
  }
  Future<void> load({bool append = false}) async {
    final id = account;
    if (id == null) return;
    final sequence = ++request;
    final q = search.text.trim();
    try {
      final currentKind = kind;
      final groups = await widget.store.categories(id,currentKind);
      final currentCategory = groups.any((c)=>c['id']==categoryId)?categoryId:null;
      final nextOffset = append ? offset + 100 : 0;
      final result = historyOnly ? await widget.store.history(id,currentKind) : favoritesOnly ? await widget.store.favorites(id,currentKind) :
        q.isEmpty ? await widget.store.browse(id,currentKind,
        offset:nextOffset,categoryId:currentCategory) :
        await widget.store.search(id,q,kind:currentKind,categoryId:currentCategory);
      if (mounted && sequence == request && account == id) setState(() {
        categories = groups;
        categoryId = currentCategory;
        offset = nextOffset;
        rows = append ? [...rows,...result] : result;
      });
    } catch (_) {
      if (mounted && sequence == request) setState(() => status='تعذر قراءة المكتبة');
    }
  }
  Future<void> scanCode()async{
    if(busy || opening)return;
    opening=true;
    await stopPreview();
    if(!mounted){opening=false;return;}
    try{
      final raw=await const MethodChannel('blofy/stream57/scan').invokeMethod<String>('scan');
      if(raw==null || !mounted)return;
      // Accept a plain valid subscription code only; never open a scanned URL
      // or redeem automatically without the viewer's confirmation.
      final value=StreamIdentity.normalizeCode(raw);
      setState((){code.text=value;status='تم قراءة الكود، اضغط تفعيل للتأكيد';});
    }catch(_){if(mounted)setState(()=>status='الرمز غير صالح أو الكاميرا غير متاحة');}
    finally{opening=false;}
  }
  Future<void> redeemCode() async {
    if (busy || opening) return;
    setState(() { busy=true; status='جارٍ التفعيل'; });
    try {
      await widget.identity.redeem(code.text);
      code.clear();
      final id = await widget.identity.account();
      if (!mounted) return;
      setState(() { account=id; status='تم التفعيل'; });
    } catch (_) {
      if (mounted) setState(() => status='تعذر التفعيل. تحقق من الكود والاتصال.');
    } finally {
      if (mounted) setState(() => busy=false);
    }
    if (account != null && mounted) await refresh();
  }
  Future<void> refresh({bool force = true}) async {
    final id=account;
    if (id==null || busy || opening) return;
    await stopPreview();
    if(!mounted || busy || opening)return;
    setState(() { busy=true; status='جارٍ تحديث المحتوى'; });
    try {
      await widget.sync.refresh(id,force:force);
      if (mounted) setState(() => status=force?'تم تحديث المحتوى':'اكتمل فحص المحتوى');
      await load();
    } catch (_) {
      if (mounted) setState(() => status='تعذر التحديث، المكتبة السابقة محفوظة');
    } finally {
      if (mounted) setState(() => busy=false);
    }
  }
  Future<void> openMedia(String account,String id,String kind,String extension) async {
    final engine=chooseEngine(kind,extension,override:vodChoice=='auto'?null:
      PlaybackEngine.values.byName(vodChoice));
    final key=kind=='series'?'episode':kind;
    var resume=kind=='live'?0:await widget.store.progress(account,key,id);
    Future<void> record(PlaybackOutcome result) async {
      final position=result.savedPosition;
      if(kind!='live' && position!=null && await widget.identity.account()==account) {
        await widget.store.saveProgress(account,key,id,position);
        resume=position;
      }
    }
    if (engine==PlaybackEngine.mpv && kind!='live' && mounted) {
      final result=await Navigator.push<PlaybackOutcome>(context,MaterialPageRoute(
        builder:(_)=>MpvVodPage(identity:widget.identity,account:account,id:id,
          kind:kind,extension:extension,resumeMs:resume)));
      if(result==null) return;
      await record(result);
      if(!result.fallback || !mounted) { if(mounted)await load(); return; }
    }
    if (engine==PlaybackEngine.vlc && kind!='live') {
      try {
        final result=await SecureVlc(widget.identity).open(account,id,kind,extension,resumeMs:resume);
        await record(result);
        if(!result.fallback) { if(mounted)await load(); return; }
      } catch (_) {
        // Incompatible route or unavailable native engine: Media3 fallback.
      }
      if(!mounted) return;
    }
    final result=PlaybackOutcome.fromMap(await SecureMedia3(widget.identity).open(
      account:account,id:id,kind:kind,extension:extension,resumeMs:resume));
    await record(result);
    if(mounted)await load();
  }
  Future<void> externalSources()async{
    if(opening || busy)return;
    opening=true;
    await stopPreview();
    if(!mounted){opening=false;return;}
    try{
      await Navigator.push<void>(context,MaterialPageRoute(builder:(_)=>ExternalSourcesPage(
        profiles:ExternalProfiles(widget.identity.storage),store:widget.store)));
    }finally{opening=false;}
  }
  Future<void> downloads([OfflineItem? requested]) async {
    final owner=account;
    if(owner==null || opening || busy)return;
    opening=true;
    await stopPreview();
    if(!mounted){opening=false;return;}
    try{
      await Navigator.push<void>(context,MaterialPageRoute(builder:(_)=>DownloadsPage(
        store:OfflineStore(widget.identity),account:owner,requested:requested)));
    }finally{opening=false;}
  }
  Future<void> aiSearch() async {
    final owner=account;
    if(owner==null || opening || busy)return;
    opening=true;
    await stopPreview();
    if(!mounted){opening=false;return;}
    Map<String,Object?>? selected;
    try {
      selected=await Navigator.push<Map<String,Object?>>(context,MaterialPageRoute(
        builder:(_)=>AiSearchPage(ai:StreamAi(widget.identity,widget.store),account:owner)));
    }finally{opening=false;}
    if(mounted && account==owner && selected!=null)await openItem(selected);
  }
  Future<bool> movieDetails(String owner,Map<String,Object?> row) async {
    final token=await widget.identity.token();
    if(token==null)return false;
    Map<String,dynamic> info={};
    try{
      final result=await widget.sync.client.object(token,'get_vod_info',
        parameters:{'vod_id':row['id'] as String});
      if(result['info'] is Map<String,dynamic>)info=result['info'] as Map<String,dynamic>;
    }catch(_){}
    if(await widget.identity.account()!=owner || !mounted)return false;
    return await showDialog<bool>(context:context,builder:(_)=>MovieDetails(
      ai:StreamAi(widget.identity,widget.store),account:owner,title:row['name'] as String,
      overview:(info['plot']??info['description']??'').toString(),
      cast:(info['cast']??info['actors']??'').toString(),
      rating:(info['rating']??'').toString()))==true;
  }
  Future<void> openItem(Map<String,Object?> row) async {
    final id = account;
    if (id == null || opening || busy) return;
    opening = true;
    await stopPreview();
    if(!mounted){opening=false;return;}
    try {
      final mediaId = row['id'] as String;
      final type = row['kind'] as String;
      if (type == 'series') {
        final token = await widget.identity.token();
        if (token == null) throw StateError('No subscription');
        final details = await widget.sync.client.object(token, 'get_series_info',
            parameters:{'series_id':mediaId});
        final episodes = Episode.parse(details);
        if (!mounted) return;
        final selected=await showDialog<EpisodeChoice>(context:context,
          builder:(_)=>EpisodePicker(title:row['name'] as String,episodes:episodes));
        if(selected!=null && mounted && account==id){
          final e=selected.episode;
          if(selected.download){
            await Navigator.push<void>(context,MaterialPageRoute(builder:(_)=>DownloadsPage(
              store:OfflineStore(widget.identity),account:id,requested:OfflineItem(
                'series',e.id,e.extension.toLowerCase(),e.name))));
          }else{
            await openMedia(id,e.id,'series',e.extension);
          }
        }
      } else {
        if(type=='movie' && !await movieDetails(id,row))return;
        await openMedia(id,mediaId,type,
          type=='live'?'ts':(row['extension'] as String? ?? 'mp4'));
      }
    } catch (_) {
      if (mounted) setState(()=>status='تعذر فتح المحتوى');
    } finally { opening=false; }
  }
  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    previewDelay?.cancel();++previewEpoch;
    unawaited(previewChannel.invokeMethod<void>('stop').catchError((Object _){}));
    automatic?.cancel(); debounce?.cancel(); code.dispose(); search.dispose(); super.dispose();
  }
  @override
  Widget build(BuildContext context) {
    if (loading) return const Scaffold(body:Center(child:CircularProgressIndicator()));
    if (migrationBlocked) return Scaffold(body:Center(child:Column(mainAxisSize:MainAxisSize.min,children:[
      Text(status),FilledButton(onPressed:(){setState((){migrationBlocked=false;loading=true;});initialize();},
        child:const Text('إعادة المحاولة')),
    ])));
    return Scaffold(
      appBar:AppBar(title:const Text('BLOFY STREAM 57 • QA'),
        actions:[IconButton(tooltip:'الحسابات الخارجية',onPressed:busy?null:externalSources,icon:const Icon(Icons.manage_accounts)),
          if(account!=null)IconButton(tooltip:'التنزيلات',onPressed:busy?null:()=>downloads(),icon:const Icon(Icons.download)),
          if(account!=null)IconButton(tooltip:'مساعد بلوفي',onPressed:busy?null:aiSearch,
          icon:const Icon(Icons.auto_awesome))]),
      body:SafeArea(child:Padding(padding:const EdgeInsets.all(16),
        child:account==null ? Center(child:ConstrainedBox(
          constraints:const BoxConstraints(maxWidth:440),
          child:SingleChildScrollView(child:Column(mainAxisSize:MainAxisSize.min,children:[
            const Icon(Icons.live_tv_rounded,size:64,color:Color(0xff38c9b4)),
            const SizedBox(height:12),
            const Text('BLOFY STREAM',style:TextStyle(fontSize:28,fontWeight:FontWeight.bold)),
            const SizedBox(height:16),
            const Text('نسخة اختبار مستقلة — لا تستخدم كود جهازك الحالي'),
            TextField(controller:code,obscureText:true,decoration:const InputDecoration(labelText:'كود اختبار')),
            const SizedBox(height:12),
            FilledButton(onPressed:busy?null:redeemCode,child:const Text('تفعيل')),
            if(cameraAvailable) OutlinedButton.icon(onPressed:busy?null:scanCode,
              icon:const Icon(Icons.qr_code_scanner),label:const Text('مسح رمز الاشتراك')),
            OutlinedButton(onPressed:busy?null:externalSources,child:const Text('Xtream / M3U')),
            Text(status),
          ])))) : Column(children:[
            Wrap(spacing:8,children:[
              for(final k in CatalogKind.values)
                ChoiceChip(label:Text(switch(k){CatalogKind.live=>'القنوات',CatalogKind.movie=>'الأفلام',CatalogKind.series=>'المسلسلات'}),
                  selected:kind==k,onSelected:(_) {if(kind==k)return;unawaited(stopPreview());previewReady=false;debounce?.cancel(); setState((){kind=k;categoryId=null;historyOnly=false;rows=[];offset=0;}); load();}),
              FilterChip(label:const Text('المفضلة'),selected:favoritesOnly,
                onSelected:(v){setState((){favoritesOnly=v;historyOnly=false;});load();}),
              if(kind==CatalogKind.movie) FilterChip(label:const Text('المشاهدة السابقة'),
                selected:historyOnly,onSelected:(v){setState((){historyOnly=v;favoritesOnly=false;});load();}),
              if(kind==CatalogKind.live) FilterChip(label:const Text('المعاينة'),selected:previewEnabled,
                onSelected:(value){
                  if(!value){unawaited(stopPreview());previewReady=false;}
                  setState(()=>previewEnabled=value);
                }),
              FilledButton(onPressed:busy?null:refresh,child:const Text('تحديث المحتوى')),
            ]),
            DropdownButton<String>(value:categories.any((c)=>c['id']==categoryId)?categoryId:null,
              hint:const Text('كل التصنيفات'),isExpanded:true,
              items:[const DropdownMenuItem<String>(value:'',child:Text('كل التصنيفات')),
                for(final c in categories) DropdownMenuItem<String>(
                  value:c['id'] as String,child:Text(c['name'] as String,overflow:TextOverflow.ellipsis))],
              onChanged:(value){unawaited(stopPreview());debounce?.cancel();setState((){categoryId=value==''?null:value;rows=[];offset=0;});load();}),
            if(kind!=CatalogKind.live) DropdownButton<String>(
              value:vodChoice,isExpanded:true,
              items:[const DropdownMenuItem(value:'auto',child:Text('المحرك: تلقائي')),
                ...PlaybackEngine.values.map((e)=>DropdownMenuItem(
                value:e.name,child:Text('محرك الأفلام: '+e.name.toUpperCase())))],
              onChanged:(value){if(value!=null)setState(()=>vodChoice=value);}),
            Text(status),
            if(busy) const LinearProgressIndicator(),
            TextField(controller:search,decoration:const InputDecoration(labelText:'البحث'),
              onChanged:(_) {unawaited(stopPreview());debounce?.cancel();++request;setState((){rows=[];offset=0;favoritesOnly=false;historyOnly=false;});debounce=Timer(const Duration(milliseconds:250),load);}),
            if(kind==CatalogKind.live && previewEnabled)
              Row(children:[
                Expanded(child:Text(previewTitle??'انتقل إلى قناة لبدء المعاينة')),
                IconButton(tooltip:previewAudible?'كتم المعاينة':'صوت المعاينة',
                  onPressed:(){
                    setState(()=>previewAudible=!previewAudible);
                    unawaited(previewChannel.invokeMethod<void>('audible',{'value':previewAudible}).catchError((Object _){}));
                  },icon:Icon(previewAudible?Icons.volume_up:Icons.volume_off)),
              ]),
            Expanded(child:Row(children:[
              if(kind==CatalogKind.live && previewEnabled)
                Expanded(flex:2,child:Center(child:AspectRatio(aspectRatio:16/9,
                  child:AndroidView(viewType:'blofy/stream57/previewView',
                    onPlatformViewCreated:(_){if(mounted)previewReady=true;},
                    creationParamsCodec:const StandardMessageCodec())))),
              Expanded(flex:3,child:LibraryTiles(
              rows:rows,live:kind==CatalogKind.live,onFocus:focusPreview,
              onOpen:openItem,
              onFavorite:(item)async{
                final owner=account;
                if(owner==null)return;
                await widget.store.toggleFavorite(owner,item['kind'] as String,item['id'] as String);
                if(mounted && account==owner)await load();
              },
              onDownload:(r){
                final ext=(r['extension'] as String? ?? 'mp4').toLowerCase();
                if(OfflineStore.formats.contains(ext))downloads(OfflineItem('movie',r['id'] as String,ext,r['name'] as String));
              })),
            ])),
            if(!favoritesOnly && !historyOnly && search.text.isEmpty && rows.isNotEmpty && rows.length % 100 == 0)
              TextButton(onPressed:()=>load(append:true),child:const Text('عرض المزيد')),
          ]))),
    );
  }
}
