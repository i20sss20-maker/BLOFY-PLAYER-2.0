import 'package:flutter_test/flutter_test.dart';
import 'package:blofy_stream_flutter/offline/resume_policy.dart';
void main(){
  test('resume requires exact strong validator, length and range',(){
    expect(validDownloadResume(offset:100,total:500,responseLength:400,
      contentRange:'bytes 100-499/500',expectedEtag:'"v1"',responseEtag:'"v1"'),isTrue);
    expect(validDownloadResume(offset:100,total:500,responseLength:400,
      contentRange:'bytes 100-499/500',expectedEtag:'W/"v1"',responseEtag:'W/"v1"'),isFalse);
    expect(validDownloadResume(offset:100,total:500,responseLength:400,
      contentRange:'bytes 99-498/500',expectedEtag:'"v1"',responseEtag:'"v1"'),isFalse);
    expect(validDownloadResume(offset:100,total:500,responseLength:400,
      contentRange:'bytes 100-499/500',expectedEtag:'"v1"',responseEtag:'"v2"'),isFalse);
    expect(validDownloadResume(offset:100,total:500,responseLength:399,
      contentRange:'bytes 100-499/500',expectedEtag:'"v1"',responseEtag:'"v1"'),isFalse);
  });
}
