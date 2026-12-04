import 'package:flutter/material.dart';
import '../catalog/episode.dart';
import '../offline/offline_store.dart';

class EpisodeChoice {
  final Episode episode;
  final bool download;
  const EpisodeChoice(this.episode,{this.download=false});
}
class EpisodePicker extends StatelessWidget {
  final String title;
  final List<Episode> episodes;
  const EpisodePicker({super.key,required this.title,required this.episodes});
  @override
  Widget build(BuildContext context)=>AlertDialog(
    title:Text(title),
    content:SizedBox(width:560,height:440,child:episodes.isEmpty?
      const Center(child:Text('لا توجد حلقات متاحة')):
      ListView.builder(itemCount:episodes.length,itemBuilder:(context,i){
        final e=episodes[i];
        return ListTile(autofocus:i==0,
          title:Text(e.name),subtitle:Text('الموسم '+e.season.toString()+' • الحلقة '+e.number.toString()),
          onTap:()=>Navigator.pop(context,EpisodeChoice(e)),
          trailing:OfflineStore.formats.contains(e.extension.toLowerCase())?
            IconButton(tooltip:'تنزيل الحلقة',icon:const Icon(Icons.download),
              onPressed:()=>Navigator.pop(context,EpisodeChoice(e,download:true))):null);
      })),
    actions:[TextButton(onPressed:()=>Navigator.pop(context),child:const Text('إغلاق'))],
  );
}
