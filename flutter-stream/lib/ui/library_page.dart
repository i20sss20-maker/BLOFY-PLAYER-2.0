import 'dart:async';
import 'package:flutter/material.dart';
import '../catalog/catalog_item.dart';
import '../catalog/catalog_store.dart';
import '../catalog/catalog_sync.dart';
import '../identity/stream_identity.dart';

class LibraryPage extends StatefulWidget {
  final StreamIdentity identity;
  final CatalogStore store;
  final CatalogSync sync;
  const LibraryPage({super.key, required this.identity, required this.store, required this.sync});
  @override
  State<LibraryPage> createState() => _LibraryPageState();
}
class _LibraryPageState extends State<LibraryPage> {
  final code = TextEditingController();
  final search = TextEditingController();
  String? account;
  String status = '';
  bool busy = false, loading = true;
  CatalogKind kind = CatalogKind.live;
  List<Map<String,Object?>> rows = [];
  int request = 0;
  Timer? debounce;
  @override
  void initState() { super.initState(); initialize(); }
  Future<void> initialize() async {
    try {
      final saved = await widget.identity.account();
      if (!mounted) return;
      setState(() { account = saved; loading = false; });
      await load();
    } catch (_) {
      if (mounted) setState(() { loading=false; status='تعذر قراءة الاشتراك المحفوظ'; });
    }
  }
  Future<void> load() async {
    final id = account;
    if (id == null) return;
    final sequence = ++request;
    final q = search.text.trim();
    final result = q.isEmpty ? await widget.store.browse(id,kind) :
      await widget.store.search(id,q,kind:kind);
    if (mounted && sequence == request && account == id) setState(() => rows=result);
  }
  Future<void> activate() async {
    if (busy) return;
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
  Future<void> refresh() async {
    final id=account;
    if (id==null || busy) return;
    setState(() { busy=true; status='جارٍ تحديث المحتوى'; });
    try {
      await widget.sync.refresh(id);
      if (mounted) setState(() => status='تم تحديث المحتوى');
      await load();
    } catch (_) {
      if (mounted) setState(() => status='تعذر التحديث، المكتبة السابقة محفوظة');
    } finally {
      if (mounted) setState(() => busy=false);
    }
  }
  @override
  void dispose() { debounce?.cancel(); code.dispose(); search.dispose(); super.dispose(); }
  @override
  Widget build(BuildContext context) {
    if (loading) return const Scaffold(body:Center(child:CircularProgressIndicator()));
    return Scaffold(
      appBar:AppBar(title:const Text('BLOFY STREAM 57 • QA')),
      body:SafeArea(child:Padding(padding:const EdgeInsets.all(16),
        child:account==null ? Center(child:ConstrainedBox(
          constraints:const BoxConstraints(maxWidth:440),
          child:Column(mainAxisSize:MainAxisSize.min,children:[
            const Text('نسخة اختبار مستقلة — لا تستخدم كود جهازك الحالي'),
            TextField(controller:code,obscureText:true,decoration:const InputDecoration(labelText:'كود اختبار')),
            FilledButton(onPressed:busy?null:activate,child:const Text('تفعيل')),
            Text(status),
          ]))) : Column(children:[
            Wrap(spacing:8,children:[
              for(final k in CatalogKind.values)
                ChoiceChip(label:Text(switch(k){CatalogKind.live=>'القنوات',CatalogKind.movie=>'الأفلام',CatalogKind.series=>'المسلسلات'}),
                  selected:kind==k,onSelected:(_) {setState(()=>kind=k); load();}),
              FilledButton(onPressed:busy?null:refresh,child:const Text('تحديث المحتوى')),
            ]),
            Text(status),
            if(busy) const LinearProgressIndicator(),
            TextField(controller:search,decoration:const InputDecoration(labelText:'البحث'),
              onChanged:(_) {debounce?.cancel(); debounce=Timer(const Duration(milliseconds:250),load);}),
            Expanded(child:ListView.builder(itemCount:rows.length,itemBuilder:(context,i)=>
              ListTile(title:Text(rows[i]['name'] as String),subtitle:Text(rows[i]['kind'] as String)))),
          ]))),
    );
  }
}
