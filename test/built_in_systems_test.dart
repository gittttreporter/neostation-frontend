import 'dart:convert';
import 'dart:io';

import 'package:flutter_test/flutter_test.dart';

/// Checks every system file's Android entries for the built-in emulator.
void main() {
  final extra = RegExp(r'--es (\w+) "([^"]*)"');

  for (final file in Directory(
    'assets/systems',
  ).listSync().whereType<File>().where((f) => f.path.endsWith('.json'))) {
    final config = jsonDecode(file.readAsStringSync()) as Map<String, dynamic>;
    final id = config['system']['id'] as String;
    final emulators = (config['emulators'] as List? ?? const [])
        .cast<Map<String, dynamic>>()
        .where((e) => e['platforms']?['android'] != null)
        .toList();
    String arguments(Map<String, dynamic> e) =>
        e['platforms']['android']['launch_arguments']?.toString() ?? '';
    final builtIns = emulators
        .where((e) => arguments(e).contains('.builtin.BuiltInEmulatorActivity'))
        .toList();

    test('$id offers no RetroArch on Android', () {
      expect(
        emulators.where((e) => jsonEncode(e).contains('com.retroarch')),
        isEmpty,
      );
    });

    if (builtIns.isEmpty) continue;

    test('$id has sound built-in entries', () {
      final ids = [for (final e in builtIns) e['unique_id'] as String];
      expect(ids.toSet(), hasLength(ids.length));
      expect(ids, contains('$id.com.neogamelab.neostation'));
      expect(
        emulators.where((e) => e['default_standalone'] == true),
        hasLength(1),
      );

      for (final entry in builtIns) {
        final extras = {
          for (final m in extra.allMatches(arguments(entry))) m[1]: m[2],
        };
        expect(extras['SYSTEM'], id);
        expect(extras['CORE'], matches(r'^[A-Za-z0-9_-]+$'));
        expect(extras['EXT'], isNotEmpty);
        expect(
          extras['ROM'],
          extras['LOAD'] == 'direct' ? '{file.path}' : '{file.localuri}',
        );
        expect(
          extras.containsKey('RA'),
          entry['is_retroachievements_compatible'],
        );
      }
    });
  }
}
