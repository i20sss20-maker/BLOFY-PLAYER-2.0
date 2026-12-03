String normalizeSearch(String input) => input.toLowerCase()
  .replaceAll(RegExp(r'[\u064b-\u065f\u0670\u0640]'), '')
  .replaceAll(RegExp('[أإآٱ]'), 'ا')
  .replaceAll('ى', 'ي').replaceAll('ؤ', 'و').replaceAll('ئ', 'ي')
  .replaceAll(RegExp(r'[^\p{L}\p{N}]+', unicode: true), ' ')
  .trim();
String escapeLike(String value) => value.replaceAll('\\', '\\\\')
  .replaceAll('%', '\\%').replaceAll('_', '\\_');
