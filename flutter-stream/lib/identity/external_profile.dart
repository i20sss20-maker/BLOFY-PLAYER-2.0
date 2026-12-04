import 'dart:convert';
import 'package:crypto/crypto.dart';
import 'package:flutter_secure_storage/flutter_secure_storage.dart';

Uri externalHttps(String raw) {
  final u=Uri.tryParse(raw.trim());
  if(u==null || u.scheme!='https' || u.host.isEmpty || u.userInfo.isNotEmpty ||
      u.hasFragment || raw.length>8192)throw const FormatException('HTTPS source required');
  return u;
}

class ExternalProfile {
  final String name,type,source,username,password;
  ExternalProfile({required this.name,required this.type,required this.source,
    this.username='',this.password=''}) {
    final u=externalHttps(source);
    if(name.trim().isEmpty || name.length>80 || !['xtream','m3u'].contains(type)){
      throw const FormatException('Invalid profile');
    }
    if(type=='xtream' && (u.hasQuery || username.isEmpty || password.isEmpty ||
        username.length>256 || password.length>256 || [username,password].any((v)=>
          v=='.' || v=='..' || v.contains('/') || v.contains('\\')))){
      throw const FormatException('Invalid Xtream credentials');
    }
  }
  Uri get root=>externalHttps(source);
  String get id=>'external-'+sha256.convert(utf8.encode(jsonEncode([type,root.toString(),username]))).toString();
  Uri api(String? action,{Map<String,String> parameters=const {}}){
    if(type!='xtream')throw StateError('Not Xtream');
    final segments=root.pathSegments.where((p)=>p.isNotEmpty).toList();
    return root.replace(pathSegments:[...segments,'player_api.php'],queryParameters:{
      ...parameters,'username':username,'password':password,if(action!=null)'action':action});
  }
  Uri media(String kind,String id,String extension){
    if(type!='xtream' || !['live','movie','series'].contains(kind) ||
      !RegExp(r'^[0-9]{1,15}$').hasMatch(id) ||
      !RegExp(r'^[a-zA-Z0-9]{1,8}$').hasMatch(extension)){
      throw const FormatException('Invalid media');
    }
    return root.replace(pathSegments:[...root.pathSegments.where((p)=>p.isNotEmpty),
      kind,username,password,id+'.'+extension]);
  }
  Map<String,String> toJson()=>{'name':name,'type':type,'source':source,'username':username,'password':password};
  factory ExternalProfile.fromJson(Map<String,dynamic> m)=>ExternalProfile(
    name:m['name'] as String,type:m['type'] as String,source:m['source'] as String,
    username:m['username'] as String? ?? '',password:m['password'] as String? ?? '');
}

class ExternalProfiles {
  final FlutterSecureStorage storage;
  ExternalProfiles(this.storage);
  static const key='stream57.externalProfiles';
  Future<List<ExternalProfile>> load()async{
    final value=await storage.read(key:key);
    if(value==null)return [];
    final data=jsonDecode(value);
    if(data is! List || data.length>20)throw const FormatException('Invalid profiles');
    return data.map((r)=>ExternalProfile.fromJson(Map<String,dynamic>.from(r as Map))).toList();
  }
  Future<void> save(List<ExternalProfile> values)async{
    if(values.length>20)throw StateError('Profile limit');
    await storage.write(key:key,value:jsonEncode(values.map((p)=>p.toJson()).toList()));
  }
}
