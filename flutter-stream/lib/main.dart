import 'package:flutter/material.dart';
import 'package:media_kit/media_kit.dart';

void main() {
  WidgetsFlutterBinding.ensureInitialized();
  MediaKit.ensureInitialized();
  runApp(const BlofyStreamApp());
}

class BlofyStreamApp extends StatelessWidget {
  const BlofyStreamApp({super.key});
  @override
  Widget build(BuildContext context) => MaterialApp(
    debugShowCheckedModeBanner: false,
    theme: ThemeData.dark(useMaterial3: true).copyWith(
      colorScheme: ColorScheme.fromSeed(
        seedColor: const Color(0xff38c9b4), brightness: Brightness.dark)),
    home: const Directionality(textDirection: TextDirection.rtl,
      child: Scaffold(body: Center(child: Text(
        'BLOFY STREAM 57\nنسخة هندسية — ربط الاشتراك غير مفعّل',
        textAlign: TextAlign.center)))),
  );
}
