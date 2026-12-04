import 'package:flutter/material.dart';
import '../offline/offline_store.dart';

class LibraryTiles extends StatelessWidget {
  final List<Map<String,Object?>> rows;
  final bool live;
  final ValueChanged<Map<String,Object?>> onOpen,onFavorite,onDownload,onFocus;
  const LibraryTiles({super.key,required this.rows,required this.live,
    required this.onOpen,required this.onFavorite,required this.onDownload,required this.onFocus});
  Widget poster(Map<String,Object?> item,{double? height,double? width}){
    final raw=item['icon'];
    final u=raw is String?Uri.tryParse(raw):null;
    final fallback=Center(child:Icon(live?Icons.live_tv:Icons.movie_outlined,size:36));
    return SizedBox(width:width,height:height,child:u!=null && u.scheme=='https' &&
        u.host.isNotEmpty && u.userInfo.isEmpty?
      Image.network(u.toString(),fit:live?BoxFit.contain:BoxFit.cover,
        cacheWidth:live?128:300,errorBuilder:(_,__,___)=>fallback):fallback);
  }
  Widget favorite(Map<String,Object?> item)=>IconButton(
    tooltip:'المفضلة',onPressed:()=>onFavorite(item),
    icon:Icon(item['favorite']==1?Icons.favorite:Icons.favorite_border));
  Widget? download(Map<String,Object?> item){
    if(item['kind']!='movie' || !OfflineStore.formats.contains((item['extension'] as String? ?? 'mp4').toLowerCase()))return null;
    return IconButton(tooltip:'تنزيل',onPressed:()=>onDownload(item),icon:const Icon(Icons.download_outlined));
  }
  @override
  Widget build(BuildContext context){
    if(rows.isEmpty)return const Center(child:Text('لا توجد نتائج للعرض'));
    return FocusTraversalGroup(policy:ReadingOrderTraversalPolicy(),child:LayoutBuilder(
      builder:(context,box){
        if(live)return ListView.builder(itemCount:rows.length,itemBuilder:(context,i){
          final item=rows[i];
          return Card(key:ValueKey('live:'+item['id'].toString()),child:Focus(onFocusChange:(focused){if(focused)onFocus(item);},canRequestFocus:false,child:ListTile(
            autofocus:i==0,focusColor:const Color(0xff185c61),
            leading:poster(item,height:48,width:64),title:Text(item['name'] as String,
              maxLines:2,overflow:TextOverflow.ellipsis),
            trailing:favorite(item),onTap:()=>onOpen(item))));
        });
        return GridView.builder(
          gridDelegate:const SliverGridDelegateWithMaxCrossAxisExtent(
            maxCrossAxisExtent:200,mainAxisSpacing:10,crossAxisSpacing:10,childAspectRatio:0.62),
          itemCount:rows.length,itemBuilder:(context,i){
            final item=rows[i],d=download(rows[i]);
            return Card(key:ValueKey(item['kind'].toString()+':'+item['id'].toString()),
              clipBehavior:Clip.antiAlias,
              child:Column(children:[
                Expanded(child:InkWell(autofocus:i==0,focusColor:const Color(0xff185c61),
                  onTap:()=>onOpen(item),
                  child:Column(crossAxisAlignment:CrossAxisAlignment.stretch,children:[
                    Expanded(child:poster(item)),
                    Padding(padding:const EdgeInsets.all(8),child:Text(item['name'] as String,
                      maxLines:2,overflow:TextOverflow.ellipsis)),
                  ]))),
                Wrap(alignment:WrapAlignment.center,children:[favorite(item),if(d!=null)d]),
              ]));
          });
      }));
  }
}
