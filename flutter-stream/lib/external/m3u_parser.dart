import '../identity/external_profile.dart';

class PlaylistEntry {
  final String name,group;
  final Uri url;
  final bool live;
  const PlaylistEntry(this.name,this.group,this.url,this.live);
}
List<PlaylistEntry> parseM3u(Uri base,String text){
  final lines=text.replaceFirst('\uFEFF','').split(RegExp(r'\r?\n'));
  if(lines.isEmpty || !RegExp(r'^#EXTM3U(?:\s|$)').hasMatch(lines.first.trim())){
    throw const FormatException('Invalid playlist');
  }
  final result=<PlaylistEntry>[];
  final seen=<String>{};
  String? name,group;
  for(final raw in lines.skip(1)){
    final line=raw.trim();
    if(line.toUpperCase().startsWith('#EXT-X-'))throw const FormatException('HLS is not a library');
    if(line.length>8192){name=null;continue;}
    if(line.startsWith('#EXTINF:')){
      var quoted=false,comma=-1;
      for(var i=0;i<line.length;i++){
        if(line[i]=='"')quoted=!quoted;
        if(line[i]==',' && !quoted){comma=i;break;}
      }
      name=comma<0?null:line.substring(comma+1).trim();
      group=comma<0?null:RegExp(r'group-title="([^"]*)"').firstMatch(line.substring(0,comma))?.group(1);
      continue;
    }
    if(line.isEmpty)continue;
    if(line.startsWith('#')){
      if(['#EXTVLCOPT','#KODIPROP','#EXTHTTP'].any((p)=>line.toUpperCase().startsWith(p)))name=null;
      continue;
    }
    final title=name;name=null;
    if(title==null || title.isEmpty)continue;
    try{
      final url=externalHttps(base.resolve(line).toString());
      if(!seen.add(url.toString()))continue;
      final ext=url.path.split('.').last.toLowerCase();
      final live=!['mp4','mkv','mov','webm','avi','m4v'].contains(ext) &&
        !url.pathSegments.any((s)=>['movie','series'].contains(s.toLowerCase()));
      result.add(PlaylistEntry(title,group?.trim().isNotEmpty==true?group!:(live?'Live':'VOD'),url,live));
    }on FormatException{continue;}
    if(result.length>100000)throw const FormatException('Playlist too large');
  }
  if(result.isEmpty)throw const FormatException('No playable entries');
  return result;
}
