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

  /// The theme as the emulator reads it: ARGB colors, and sizes in dp.
  /// [unit] is what `1.r` measures and [textScale] what text is scaled by, so
  /// the emulator can size its menu as NeoStation sizes its own.
  static Map<String, num> describe(
    ThemeData theme, {
    double unit = 1,
    double textScale = 1,
  }) {
    final colors = theme.colorScheme;
    final radii = theme.extension<CornerRadii>();
    return {
      'surface': colors.surface.toARGB32(),
      'onSurface': colors.onSurface.toARGB32(),
      'primary': colors.primary.toARGB32(),
      'outline': colors.outline.toARGB32(),
      'radiusExternal': radii?.radiusExternal.topLeft.x ?? 14 * unit,
      'radiusInternal': radii?.radiusInternal.topLeft.x ?? 10 * unit,
      'unit': unit,
      'textScale': textScale,
    };
  }

  /// Safe to call on every rebuild: it only writes what changed.
  static Future<void> sync(
    ThemeData theme, {
    required double unit,
    required double textScale,
  }) async {
    if (!Platform.isAndroid) return;
    final json = jsonEncode(describe(theme, unit: unit, textScale: textScale));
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
