import 'dart:async';
import 'package:flutter/material.dart';
import 'package:media_kit/media_kit.dart';
import 'package:media_kit_video/media_kit_video.dart';
import 'offline_store.dart';

class DownloadsPage extends StatefulWidget{
  final OfflineStore store;
  final String account;
  final OfflineItem? requested;
  const DownloadsPage({super.key,required this.store,required this.account,this.requested});
  @override
  State<DownloadsPage> createState()=>_DownloadsPageState();
}
class _DownloadsPageState extends State<DownloadsPage> with WidgetsBindingObserver{
  List<OfflineItem> rows=[];
  String status='';
  bool busy=false;
  double progress=0;
  @override
  void initState(){super.initState();WidgetsBinding.instance.addObserver(this);load();}
  @override
  void didChangeAppLifecycleState(AppLifecycleState state){
    if(state==AppLifecycleState.paused || state==AppLifecycleState.detached)widget.store.cancel();
  }
  Future<void> load()async{
    try{
      final values=await widget.store.list(widget.account);
      if(mounted)setState(()=>rows=values);
    }catch(_){if(mounted)setState(()=>status='تعذر قراءة التنزيلات');}
  }
  Future<void> download(OfflineItem item)async{
    if(busy)return;
    final allowed=await showDialog<bool>(context:context,builder:(context)=>AlertDialog(
      title:const Text('تنزيل للمشاهدة دون إنترنت'),
      content:const Text('أكد أن لديك إذنًا بتنزيل هذا الفيديو. لا يتم تنزيل البث المباشر أو المحتوى المحمي. أبقِ هذه الصفحة مفتوحة حتى اكتمال التنزيل.'),
      actions:[TextButton(onPressed:()=>Navigator.pop(context,false),child:const Text('إلغاء')),
        FilledButton(onPressed:()=>Navigator.pop(context,true),child:const Text('لدي إذن بالتنزيل'))]));
    if(allowed!=true || !mounted || busy)return;
    setState((){busy=true;progress=0;status='جارٍ التنزيل';});
    try{
      await widget.store.download(widget.account,item,(n,total){
        if(mounted)setState(()=>progress=n/total);
      });
      if(mounted)setState(()=>status='اكتمل التنزيل');
      await load();
    }catch(_){if(mounted)setState(()=>status='تعذر التنزيل أو أُلغي. تحقق من المصدر والمساحة والاتصال.');}
    finally{if(mounted)setState(()=>busy=false);}
  }
  Future<void> play(OfflineItem item)async{
    final file=await widget.store.ready(widget.account,item);
    if(!mounted || file==null)return;
    await Navigator.push<void>(context,MaterialPageRoute(builder:(_)=>LocalVideoPage(filePath:file.path)));
  }
  @override
  void dispose(){WidgetsBinding.instance.removeObserver(this);widget.store.cancel();super.dispose();}
  @override
  Widget build(BuildContext context)=>Scaffold(
    appBar:AppBar(title:const Text('التنزيلات')),
    body:SafeArea(child:Column(children:[
      if(widget.requested!=null) ListTile(title:Text(widget.requested!.title),
        trailing:FilledButton(onPressed:busy?null:()=>download(widget.requested!),child:const Text('تنزيل'))),
      Text(status),
      if(busy)...[LinearProgressIndicator(value:progress),TextButton(onPressed:widget.store.cancel,child:const Text('إيقاف التنزيل'))],
      Expanded(child:ListView.builder(itemCount:rows.length,itemBuilder:(context,i){
        final item=rows[i];
        return ListTile(title:Text(item.title),leading:const Icon(Icons.download_done),
          onTap:busy?null:()=>play(item),trailing:IconButton(icon:const Icon(Icons.delete_outline),
            onPressed:busy?null:()async{await widget.store.remove(widget.account,item);await load();}));
      })),
    ])),
  );
}
class LocalVideoPage extends StatefulWidget{
  final String filePath;
  const LocalVideoPage({super.key,required this.filePath});
  @override
  State<LocalVideoPage> createState()=>_LocalVideoPageState();
}
class _LocalVideoPageState extends State<LocalVideoPage>{
  late final Player player;
  late final VideoController controller;
  @override
  void initState(){super.initState();player=Player();controller=VideoController(player);
    unawaited(player.open(Media(Uri.file(widget.filePath).toString())));}
  @override
  void dispose(){unawaited(player.dispose());super.dispose();}
  @override
  Widget build(BuildContext context)=>Scaffold(appBar:AppBar(title:const Text('مشاهدة دون إنترنت')),
    body:Center(child:Video(controller:controller)));
}
