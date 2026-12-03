import 'dart:convert';

/// Incremental strict array reader. Reject incomplete or malformed responses.
Stream<Map<String, dynamic>> readCatalogRows(Stream<List<int>> input,
    {int maxRowChars = 1024 * 1024}) async* {
  var state = 0; // start, first/empty, required row, separator, end
  var depth = 0;
  var quoted = false;
  var escaped = false;
  var rowLength = 0;
  var row = StringBuffer();
  bool space(String c) => c == ' ' || c == '\r' || c == '\n' || c == '\t';
  await for (final chunk in utf8.decoder.bind(input)) {
    for (var i = 0; i < chunk.length; i++) {
      final c = chunk[i];
      if (depth > 0) {
        row.write(c);
        if (++rowLength > maxRowChars) {
          throw const FormatException('Catalog row exceeds limit');
        }
        if (quoted) {
          if (escaped) {
            escaped = false;
          } else if (c == '\\') {
            escaped = true;
          } else if (c == '"') {
            quoted = false;
          }
        } else if (c == '"') {
          quoted = true;
        } else if (c == '{' || c == '[') {
          depth++;
        } else if (c == '}' || c == ']') {
          depth--;
          if (depth == 0) {
            final value = jsonDecode(row.toString());
            if (value is! Map<String, dynamic>) {
              throw const FormatException('Expected catalog object');
            }
            state = 3;
            row = StringBuffer();
            rowLength = 0;
            yield value;
          }
        }
        continue;
      }
      if (space(c)) continue;
      if (state == 0 && c == '[') {
        state = 1;
      } else if ((state == 1 || state == 3) && c == ']') {
        state = 4;
      } else if (state == 3 && c == ',') {
        state = 2;
      } else if ((state == 1 || state == 2) && c == '{') {
        depth = 1;
        row.write(c);
        rowLength = 1;
      } else {
        throw const FormatException('Invalid catalog array');
      }
    }
  }
  if (state != 4 || depth != 0) {
    throw const FormatException('Incomplete catalog array');
  }
}
