import 'dart:async';
import 'package:flutter/material.dart';
import 'package:media_kit/media_kit.dart';
import 'package:media_kit_video/media_kit_video.dart';
import '../identity/stream_identity.dart';
import 'vod_relay.dart';

/// Private QA alternative for progressive VOD. The default remains Media3
/// until the two engines have been measured on real devices.
class MpvVodPage extends StatefulWidget {
  final StreamIdentity identity;
  final String account, id, kind, extension;
  const MpvVodPage({super.key,required this.identity,required this.account,
    required this.id,required this.kind,required this.extension});
  @override
  State<MpvVodPage> createState()=>_MpvVodPageState();
}
class _MpvVodPageState extends State<MpvVodPage> with WidgetsBindingObserver {
  Player? player;
  VideoController? controller;
  VodRelay? relay;
  StreamSubscription<String>? errors;
  bool failed=false;
  bool closed=false;
  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    unawaited(start());
  }
  Future<void> start() async {
    try {
      final local=await VodRelay.start(widget.identity,widget.account,widget.kind,widget.id,widget.extension);
      if (closed) { await local.close(); return; }
      relay=local;
      final p=Player();
      player=p;
      controller=VideoController(p);
      errors=p.stream.error.listen((_) {
        if (mounted) setState(()=>failed=true);
      });
      if (mounted) setState((){});
      await p.open(Media(local.url.toString()));
    } catch (_) {
      if (mounted) setState(()=>failed=true);
    }
  }
  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state==AppLifecycleState.paused) { final p=player; if(p!=null) unawaited(p.pause()); }
  }
  Future<void> release() async {
    await errors?.cancel();
    try { await player?.dispose(); } finally { await relay?.close(); }
  }
  @override
  void dispose() {
    closed=true;
    WidgetsBinding.instance.removeObserver(this);
    unawaited(release());
    super.dispose();
  }
  @override
  Widget build(BuildContext context) => Scaffold(
    appBar:AppBar(title:const Text('MPV • QA')),
    body:failed ? Center(child:Column(mainAxisSize:MainAxisSize.min,children:[
      const Text('تعذر تشغيل الفيديو بمحرك MPV'),
      FilledButton(onPressed:()=>Navigator.pop(context,true),child:const Text('التبديل إلى Media3')),
    ])) : Center(child:controller==null ? const CircularProgressIndicator() :
      Video(controller:controller!)),
  );
}
