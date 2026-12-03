# Static reference: Hot Player 2.2.6
User-provided APK, SHA256 879766d5f64014da33c819088215cbcb1972b03c927cca84411dec8b9dfbd3cd.
Observed 84 unique package:hotplayer Dart file path strings in ARM64 libapp.so. These are references in compiled AOT code, not source files.
Native ARM64 and ARMv7 libs include libflutter, libapp, libmedia3ext, libmpv, libmediakitandroidhelper, libvlc, libvlcjni, libavcodec, libavutil, libswresample, libswscale.
Observed module examples: parser/prepared_list.dart, parser/parser_layer.dart, parser/m3u_parser.dart, parser/sort_list.dart, player/player_media3x.dart, player/controller_media3x.dart, player/player_media_kit.dart, player/live_reconnect.dart, player/track_choice.dart, pages/choose_list.dart, pages/xtream.dart, event_keyboard.dart.
Observed standard Xtream actions and _items_local.json, localstore, safe_local_storage, Dio, HTTP, media_kit and media_kit_video references. No runtime trace or proprietary source reconstruction.
BLOFY uses independent catalog, player, search, identity, TV UI and storage modules. No Hot Player code, binaries, credentials, branding or assets imported.
