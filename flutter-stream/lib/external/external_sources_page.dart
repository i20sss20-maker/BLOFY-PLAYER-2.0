import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:http/http.dart' as http;
import '../identity/external_profile.dart';
import '../catalog/catalog_store.dart';
import '../catalog/catalog_sync.dart';
import '../catalog/catalog_item.dart';
import '../catalog/episode.dart';
import '../search/normalize.dart';
import 'external_client.dart';
import 'm3u_parser.dart';

class ExternalSourcesPage extends StatefulWidget{
  final ExternalProfiles profiles;
  final CatalogStore store;
  const ExternalSourcesPage({super.key,required this.profiles,required this.store});
  @override
  State<ExternalSourcesPage> createState()=>_ExternalSourcesPageState();
}
class _ExternalSourcesPageState extends State<ExternalSourcesPage>{
  List<ExternalProfile> profiles=[];
  ExternalProfile? active;
  ExternalCatalogClient? client;
  http.Client? transport;
  List<PlaylistEntry> playlist=[];
  List<Map<String,Object?>> rows=[];
  CatalogKind kind=CatalogKind.live;
  final search=TextEditingController();
  String status='';
  bool busy=false,playing=false,loading=true;
  int offset=0,sequence=0;
  @override
  void initState(){super.initState();initialize();}
  Future<void> initialize()async{
    try{
      final saved=await widget.profiles.load();
      if(mounted)setState(()=>profiles=saved);
    }catch(_){if(mounted)setState(()=>status='تعذر قراءة الحسابات المحفوظة');}
    finally{if(mounted)setState(()=>loading=false);}
  }
  Future<void> add()async{
    final result=await showDialog<ExternalProfile>(context:context,builder:(_)=>const _ProfileDialog());
    if(result==null || !mounted)return;
    final next=[...profiles.where((p)=>p.id!=result.id),result];
    try{
      await widget.profiles.save(next);
      if(mounted){setState(()=>profiles=next);await select(result);}
    }catch(_){if(mounted)setState(()=>status='تعذر حفظ الحساب');}
  }
  Future<void> select(ExternalProfile profile)async{
    if(busy || playing)return;
    transport?.close();
    final t=http.Client();
    transport=t;
    client=ExternalCatalogClient(profile,t);
    setState((){active=profile;playlist=[];rows=[];search.clear();offset=0;kind=CatalogKind.live;});
    await refresh();
  }
  Future<void> refresh()async{
    final p=active,c=client;
    if(p==null || c==null || busy || playing)return;
    setState((){busy=true;status='جارٍ تحديث الحساب';});
    try{
      if(p.type=='m3u'){
        final list=await c.playlist();
        if(mounted)setState(()=>playlist=list);
      }else{
        await c.validate();
        final sync=CatalogSync(widget.store,c,()async=>active?.id);
        await sync.refresh(p.id);
      }
      if(mounted)setState(()=>status='اكتمل التحديث');
    }catch(_){if(mounted)setState(()=>status='تعذر تحديث المصدر، المحتوى المحفوظ لم يتغير');}
    finally{if(mounted)setState(()=>busy=false);}
    if(mounted)await load();
  }
  Future<void> load({bool append=false})async{
    final p=active;
    if(p==null || p.type!='xtream')return;
    final n=++sequence;
    final q=search.text.trim(),k=kind;
    final next=append?offset+100:0;
    try{
      final result=q.isEmpty?await widget.store.browse(p.id,k,offset:next):
        await widget.store.search(p.id,q,kind:k);
      if(mounted && n==sequence && active?.id==p.id)setState((){rows=append?[...rows,...result]:result;offset=next;});
    }catch(_){if(mounted)setState(()=>status='تعذر قراءة المكتبة');}
  }
  Future<void> play(Uri uri,bool live,{String? id,String? type})async{
    final owner=active;
    if(owner==null || playing || busy)return;
    setState(()=>playing=true);
    try{
      final resume=id==null || type==null?0:await widget.store.progress(owner.id,type,id);
      final result=await const MethodChannel('blofy/stream57/playback')
        .invokeMapMethod<String,dynamic>('openExternal',{'url':uri.toString(),'live':live,'resumeMs':resume});
      final pos=result?['positionMs'];
      if(!live && id!=null && type!=null && pos is int && pos>=0){
        await widget.store.saveProgress(owner.id,type,id,result?['completed']==true?0:pos);
      }
    }catch(_){if(mounted)setState(()=>status='تعذر تشغيل المصدر الخارجي');}
    finally{if(mounted)setState(()=>playing=false);}
  }
  Future<void> openRow(Map<String,Object?> row)async{
    final p=active,c=client;
    if(p==null || c==null || busy || playing)return;
    final id=row['id'] as String,type=row['kind'] as String;
    if(type=='series'){
      try{
        setState(()=>busy=true);
        final episodes=Episode.parse(await c.object(p.id,'get_series_info',parameters:{'series_id':id}));
        if(!mounted)return;
        final e=await showDialog<Episode>(context:context,builder:(context)=>AlertDialog(
          title:Text(row['name'] as String),content:SizedBox(width:520,height:400,
            child:ListView.builder(itemCount:episodes.length,itemBuilder:(context,i)=>ListTile(
              title:Text(episodes[i].name),onTap:()=>Navigator.pop(context,episodes[i]))))));
        if(mounted)setState(()=>busy=false);
        if(e!=null && mounted && active?.id==p.id)await play(p.media('series',e.id,e.extension),false,id:e.id,type:'episode');
      }catch(_){if(mounted)setState(()=>status='تعذر جلب الحلقات');}
      finally{if(mounted)setState(()=>busy=false);}
    }else{
      await play(p.media(type,id,type=='live'?'ts':row['extension'] as String? ?? 'mp4'),type=='live',id:id,type:type);
    }
  }
  @override
  void dispose(){transport?.close();search.dispose();super.dispose();}
  @override
  Widget build(BuildContext context){
    final p=active;
    final q=normalizeSearch(search.text);
    final filtered=playlist.where((e)=>(kind==CatalogKind.live)==e.live &&
      normalizeSearch(e.name+' '+e.group).contains(q)).toList();
    return Scaffold(appBar:AppBar(title:const Text('الحسابات الخارجية'),actions:[
      IconButton(tooltip:'إضافة حساب',onPressed:loading||busy||playing?null:add,icon:const Icon(Icons.add)),
      IconButton(tooltip:'تحديث',onPressed:p==null||busy||playing?null:refresh,icon:const Icon(Icons.refresh))]),
      body:SafeArea(child:Padding(padding:const EdgeInsets.all(12),child:Column(children:[
        const Text('حسابات مستقلة عن اشتراك بلوفي • HTTPS فقط'),
        DropdownButton<ExternalProfile>(value:p,isExpanded:true,hint:const Text('اختر حسابًا'),
          items:profiles.map((a)=>DropdownMenuItem(value:a,child:Text(a.name+' • '+a.type))).toList(),
          onChanged:busy||playing?null:(v){if(v!=null)select(v);}),
        if(p!=null)...[
          Wrap(spacing:8,children:[for(final k in CatalogKind.values)
            if(p.type=='xtream'||k!=CatalogKind.series)ChoiceChip(label:Text(k.name),selected:k==kind,
              onSelected:busy||playing?null:(_){setState((){kind=k;rows=[];offset=0;});load();})]),
          TextField(controller:search,decoration:const InputDecoration(labelText:'بحث'),onChanged:(_){setState((){});load();}),
        ],
        Text(status),
        if(busy||loading)const LinearProgressIndicator(),
        Expanded(child:p?.type=='m3u'?ListView.builder(itemCount:filtered.length,itemBuilder:(context,i){
          final e=filtered[i];
          return ListTile(title:Text(e.name),subtitle:Text(e.group),onTap:()=>play(e.url,e.live));
        }):ListView.builder(itemCount:rows.length,itemBuilder:(context,i)=>ListTile(
          title:Text(rows[i]['name'] as String),onTap:()=>openRow(rows[i])))),
        if(p?.type=='xtream' && search.text.isEmpty && rows.isNotEmpty && rows.length%100==0)
          TextButton(onPressed:()=>load(append:true),child:const Text('عرض المزيد')),
      ]))));
  }
}
class _ProfileDialog extends StatefulWidget{
  const _ProfileDialog();
  @override
  State<_ProfileDialog> createState()=>_ProfileDialogState();
}
class _ProfileDialogState extends State<_ProfileDialog>{
  final name=TextEditingController(),source=TextEditingController(),user=TextEditingController(),pass=TextEditingController();
  String type='xtream',error='';
  @override
  void dispose(){name.dispose();source.dispose();user.dispose();pass.dispose();super.dispose();}
  @override
  Widget build(BuildContext context)=>AlertDialog(title:const Text('إضافة حساب خارجي'),
    content:SingleChildScrollView(child:Column(mainAxisSize:MainAxisSize.min,children:[
      DropdownButton<String>(value:type,items:const [
        DropdownMenuItem(value:'xtream',child:Text('Xtream')),DropdownMenuItem(value:'m3u',child:Text('M3U'))],
        onChanged:(v){if(v!=null)setState(()=>type=v);}),
      TextField(controller:name,decoration:const InputDecoration(labelText:'اسم الحساب')),
      TextField(controller:source,obscureText:type=='m3u',decoration:const InputDecoration(labelText:'رابط HTTPS')),
      if(type=='xtream')...[
        TextField(controller:user,decoration:const InputDecoration(labelText:'Username')),
        TextField(controller:pass,obscureText:true,decoration:const InputDecoration(labelText:'Password')),
      ],
      Text(error),
    ])),
    actions:[TextButton(onPressed:()=>Navigator.pop(context),child:const Text('إلغاء')),
      FilledButton(onPressed:(){
        try{
          Navigator.pop(context,ExternalProfile(name:name.text.trim(),type:type,source:source.text.trim(),
            username:type=='xtream'?user.text:'',password:type=='xtream'?pass.text:''));
        }catch(_){setState(()=>error='تحقق من الرابط والبيانات');}
      },child:const Text('حفظ'))]);
}
