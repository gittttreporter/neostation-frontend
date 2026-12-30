import 'dart:convert';
import 'dart:io';

import 'package:flutter/material.dart';
import 'package:path/path.dart' as path;
import 'package:path_provider/path_provider.dart';

import '../themes/corner_radii.dart';
import 'logger_service.dart';

/// Writes the current theme where the built-in Android emulator reads it, so
/// its in-game menu looks like the rest of NeoStation. It runs in another
/// process, without Flutter.
class BuiltInTheme {
  static String? _written;

  /// The theme as the emulator reads it: ARGB colors and a radius in dp.
  static Map<String, num> describe(ThemeData theme) {
    final colors = theme.colorScheme;
    final radii = theme.extension<CornerRadii>();
    return {
      'background': theme.cardColor.toARGB32(),
      'onSurface': colors.onSurface.toARGB32(),
      'primary': colors.primary.toARGB32(),
      'onPrimary': colors.onPrimary.toARGB32(),
      'radius': radii?.radiusExternal.topLeft.x ?? 12,
    };
  }

  /// Safe to call on every rebuild: it only writes what changed.
  static Future<void> sync(ThemeData theme) async {
    if (!Platform.isAndroid) return;
    final json = jsonEncode(describe(theme));
    if (json == _written) return;
    _written = json;
    try {
      final dir = await getApplicationSupportDirectory();
      await File(path.join(dir.path, 'builtin_theme.json')).writeAsString(json);
    } catch (e) {
      _written = null;
      LoggerService.instance.w('Could not write the emulator theme: $e');
    }
  }
}
