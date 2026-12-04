import 'package:flutter/material.dart';
import '../ai/stream_ai.dart';

class AiSearchPage extends StatefulWidget {
  final StreamAi ai;
  final String account;
  const AiSearchPage({super.key,required this.ai,required this.account});
  @override
  State<AiSearchPage> createState()=>_AiSearchPageState();
}
class _AiSearchPageState extends State<AiSearchPage> {
  final input=TextEditingController();
  bool busy=false;
  final messages=<String>[];
  List<Map<String,Object?>> rows=[];
  Future<void> send() async {
    final text=input.text.trim();
    if(busy || text.length<3)return;
    setState((){busy=true;messages.add('أنت: $text');rows=[];});
    input.clear();
    try {
      final result=await widget.ai.search(widget.account,text);
      if(mounted)setState((){
        rows=result;
        messages.add(result.isEmpty?'لم أجد اقتراحًا مطابقًا في مكتبة اشتراكك.':'هذه نتائج مطابقة من مكتبة اشتراكك.');
      });
    } catch (_) {
      if(mounted)setState(()=>messages.add('تعذر الاتصال بخدمة الذكاء الاصطناعي. استخدم البحث المحلي.'));
    } finally {if(mounted)setState(()=>busy=false);}
  }
  @override
  void dispose(){input.dispose();super.dispose();}
  @override
  Widget build(BuildContext context)=>Scaffold(
    appBar:AppBar(title:const Text('مساعد بلوفي')),
    body:SafeArea(child:Column(children:[
      const Padding(padding:EdgeInsets.all(12),child:Text('البحث الذكي يعرض المحتوى الموجود في اشتراكك فقط.')),
      Expanded(child:ListView(children:[
        for(final m in messages) ListTile(title:Text(m)),
        for(final row in rows) ListTile(title:Text(row['name'] as String),
          subtitle:Text(row['kind'] as String),onTap:()=>Navigator.pop(context,row)),
      ])),
      if(busy)const LinearProgressIndicator(),
      Padding(padding:const EdgeInsets.all(12),child:Row(children:[
        Expanded(child:TextField(controller:input,maxLength:160,
          decoration:const InputDecoration(hintText:'اقترح لي فيلمًا أو مسلسلًا'),onSubmitted:(_)=>send())),
        IconButton(onPressed:busy?null:send,icon:const Icon(Icons.send)),
      ])),
    ])),
  );
}
