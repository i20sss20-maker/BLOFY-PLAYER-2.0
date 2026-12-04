import 'package:flutter/material.dart';
import '../ai/stream_ai.dart';

class MovieDetails extends StatefulWidget {
  final StreamAi ai;
  final String account,title,overview,cast,rating;
  const MovieDetails({super.key,required this.ai,required this.account,required this.title,
    required this.overview,required this.cast,required this.rating});
  @override
  State<MovieDetails> createState()=>_MovieDetailsState();
}
class _MovieDetailsState extends State<MovieDetails> {
  late String title,overview;
  bool busy=false;
  String status='';
  @override
  void initState(){super.initState();title=widget.title;overview=widget.overview;}
  Future<void> translate()async{
    if(busy)return;
    setState(()=>busy=true);
    try{
      final result=await widget.ai.translate(widget.account,widget.title,widget.overview);
      if(mounted)setState((){title=result['title']!;overview=result['overview']!;status='';});
    }catch(_){if(mounted)setState(()=>status='تعذرت الترجمة، الوصف الأصلي محفوظ');}
    finally{if(mounted)setState(()=>busy=false);}
  }
  @override
  Widget build(BuildContext context)=>AlertDialog(
    title:Text(title),
    content:SizedBox(width:540,child:SingleChildScrollView(child:Column(
      crossAxisAlignment:CrossAxisAlignment.start,children:[
        if(widget.rating.isNotEmpty)Text('التقييم: '+widget.rating),
        if(widget.cast.isNotEmpty)Text('الممثلون: '+widget.cast),
        const SizedBox(height:12),
        Text(overview.isEmpty?'لا يوجد وصف متاح':overview),
        if(status.isNotEmpty)Text(status),
        if(busy)const LinearProgressIndicator(),
      ]))),
    actions:[
      TextButton(onPressed:busy?null:translate,child:const Text('ترجمة بالذكاء الاصطناعي')),
      TextButton(onPressed:()=>Navigator.pop(context,false),child:const Text('إغلاق')),
      FilledButton(onPressed:()=>Navigator.pop(context,true),child:const Text('تشغيل')),
    ],
  );
}
