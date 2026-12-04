import 'dart:async';
import 'package:flutter/material.dart';
import 'package:media_kit/media_kit.dart';
import 'package:media_kit_video/media_kit_video.dart';
import '../identity/stream_identity.dart';
import 'vod_relay.dart';
import 'playback_outcome.dart';

class MpvVodPage extends StatefulWidget {
  final StreamIdentity identity;
  final String account, id, kind, extension;
  final int resumeMs;
  const MpvVodPage({super.key,required this.identity,required this.account,
    required this.id,required this.kind,required this.extension,this.resumeMs=0});
  @override
  State<MpvVodPage> createState()=>_MpvVodPageState();
}
class _MpvVodPageState extends State<MpvVodPage> with WidgetsBindingObserver {
  Player? player;
  VideoController? controller;
  VodRelay? relay;
  StreamSubscription<String>? errors;
  Future<void>? releasing;
  bool failed=false, closed=false, allowPop=false, opened=false, exiting=false;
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
        if (mounted && !closed) setState(()=>failed=true);
      });
      if (mounted) setState((){});
      await p.open(Media(local.url.toString()),play:false);
      if (closed) return;
      if (widget.resumeMs>0) {
        await p.seek(Duration(milliseconds:widget.resumeMs));
      }
      if (closed) return;
      await p.play();
      opened=true;
    } catch (_) {
      if (mounted && !closed) setState(()=>failed=true);
    }
  }
  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state==AppLifecycleState.paused) {
      final p=player; if(p!=null && !closed) unawaited(p.pause());
    }
  }
  Future<void> release() => releasing ??= _release();
  Future<void> _release() async {
    closed=true;
    try { await errors?.cancel(); } catch (_) {}
    try { await player?.dispose(); } catch (_) {}
    try { await relay?.close(); } catch (_) {}
  }
  Future<void> exit(bool fallback) async {
    if (exiting) return;
    exiting=true;
    final state=player?.state;
    final valid=opened && state!=null && state.duration>Duration.zero;
    final result=PlaybackOutcome(
      positionMs:valid && state!=null ? state.position.inMilliseconds : -1,
      durationMs:valid && state!=null ? state.duration.inMilliseconds : -1,
      completed:valid && state!=null && state.completed,fallback:fallback);
    await release();
    if (!mounted) return;
    setState(()=>allowPop=true);
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted) Navigator.pop(context,result);
    });
  }
  @override
  void dispose() {
    closed=true;
    WidgetsBinding.instance.removeObserver(this);
    unawaited(release());
    super.dispose();
  }
  @override
  Widget build(BuildContext context) => PopScope<PlaybackOutcome>(
    canPop:allowPop,
    onPopInvokedWithResult:(didPop,result) { if (!didPop) unawaited(exit(false)); },
    child:Scaffold(
      appBar:AppBar(title:const Text('MPV • QA'),
        leading:IconButton(icon:const Icon(Icons.arrow_back),onPressed:()=>exit(false)),
        actions:[TextButton(onPressed:()=>exit(true),child:const Text('Media3'))]),
      body:failed ? Center(child:Column(mainAxisSize:MainAxisSize.min,children:[
        const Text('تعذر تشغيل الفيديو بمحرك MPV'),
        FilledButton(onPressed:()=>exit(true),child:const Text('التبديل إلى Media3')),
      ])) : Center(child:controller==null || exiting ? const CircularProgressIndicator() :
        Video(controller:controller!)),
    ));
}
