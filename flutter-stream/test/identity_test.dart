import 'package:flutter_test/flutter_test.dart';
import 'package:blofy_stream_flutter/identity/stream_identity.dart';
void main() {
  test('matches current STREAM code formats', () {
    expect(StreamIdentity.normalizeCode('١٢٣٤-٥٦٧٨'), '12345678');
    expect(() => StreamIdentity.normalizeCode('123'), throwsFormatException);
  });
}
