/// Resume only when a strong validator and the entire byte range agree.
bool strongDownloadEtag(String? value) => value != null &&
    RegExp(r'^"[^"\r\n]{1,250}"$').hasMatch(value);

bool validDownloadResume({required int offset,required int total,
    required int responseLength,required String? contentRange,
    required String? expectedEtag,required String? responseEtag}) {
  if(offset<=0 || total<=offset || !strongDownloadEtag(expectedEtag) ||
      expectedEtag!=responseEtag || responseLength!=total-offset)return false;
  return contentRange=='bytes '+offset.toString()+'-'+(total-1).toString()+'/'+total.toString();
}
