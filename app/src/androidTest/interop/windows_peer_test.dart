import 'dart:async';
import 'dart:convert';
import 'dart:io';
import 'package:flutter_test/flutter_test.dart';
import 'package:crypto/crypto.dart';
import 'package:my_system/data/app_database.dart';
import 'package:my_system/platform/lan_sync.dart';

class Secrets implements SyncCredentials {
  final data = <String, String>{};
  Future<void> write(String key, String value) async { data[key] = value; }
  Future<String?> read(String key) async => data[key];
}

void main() {
  test('real Windows endpoint with native Android instrumented client', () async {
    final root = Directory(Platform.environment['SYNC_FIXTURE_ROOT']!);
    final db = await AppDatabase.open(directory: Directory('${root.path}/windows-db'));
    final native = List<int>.generate(chunkSize + 107, (i) => i % 239);
    final win = List<int>.generate(chunkSize + 233, (i) => i % 113);
    final hash = sha256.convert(native).toString();
    final winHash = sha256.convert(win).toString();
    final done = Completer<void>();
    var paired = false;
    late final LanSync server;
    Future<void> changed() async {
      final phone = await db.byId(db.db, 'notes', 'interop-phone');
      if (phone == null) return;
      // Initial exchange makes rows visible; wait for the first acknowledgement.
      final peer = (await db.list('sync_peers')).single;
      if (!paired && peer['last_sync_at'] != null) {
        paired = true;
        expect(phone['content'], '手机/原文😀');
        final audio = await db.byId(db.db, 'media_attachments', 'interop-audio');
        expect(audio?['edited_transcript'], '校订稿');
        expect(await server.media.file(hash).readAsBytes(), native);
        final photos = (await db.list('media_attachments'))
            .where((row) => row['host_id'] == 'interop-phone' && row['type'] == 'photo')
            .toList()..sort((a,b) => (a['created_at'] as String).compareTo(b['created_at'] as String));
        expect(photos.length, 3);
        for (var i = 0; i < photos.length; i++) {
          expect(photos[i]['id'], 'interop-batch-$i');
          final path = server.media.file(photos[i]['sha256'] as String);
          expect(await path.readAsBytes(), [37, i+1, 81]);
        }
        await db.update('notes', 'interop-win', {'content':'电脑离线稿'});
        await db.remove('notes','interop-erase');
      }
      final note = await db.byId(db.db, 'notes', 'interop-win');
      if (note?['content'] == '人工合并稿' && !done.isCompleted) done.complete();
    }
    server = LanSync(db, desktop: true, changed: changed, secrets: Secrets(), bindAddress: InternetAddress.loopbackIPv4);
    addTearDown(() async { await server.close(); await db.close(); });
    await db.create('notes', {'id':'interop-win','content':'电脑/原文😀','entry_date':'2026-12-11'});
    await db.create('notes', {'id':'interop-erase','content':'同步软删除','entry_date':'2026-12-11'});
    await server.media.append(hash, 0, native.length, native.sublist(0,31));
    await server.media.append(winHash, 0, win.length, win.sublist(0,chunkSize));
    await server.media.append(winHash, chunkSize, win.length, win.sublist(chunkSize));
    await db.create('media_attachments', {'id':'interop-image','host_type':'note','host_id':'interop-win',
      'type':'photo','sha256':winHash,'relative_path':'media/$winHash','byte_size':win.length});
    await File('${root.path}/READY').writeAsString('waiting');
    while (!await File('${root.path}/START').exists()) {
      await Future<void>.delayed(const Duration(milliseconds:500));
    }
    final code = jsonDecode(await server.offer()) as Map<String,dynamic>;
    code['host'] = '10.0.2.2'; // Emulator alias for the Windows host loopback.
    await File('${root.path}/offer.b64').writeAsString(base64Encode(utf8.encode(jsonEncode(code))));
    await done.future.timeout(const Duration(minutes:4));
    // Keep endpoint available for the client's final acknowledgement.
    await Future<void>.delayed(const Duration(seconds:3));
    final peer = (await db.list('sync_peers')).single;
    final cursor = jsonDecode(peer['cursor'] as String);
    expect(cursor['notes/interop-win'], isNotNull);
    expect((await db.byId(db.db, 'notes','interop-win'))?['content'], '人工合并稿');
    expect(await db.byId(db.db,'notes','interop-erase'),isNull);
  },timeout: const Timeout(Duration(minutes:25)));
}