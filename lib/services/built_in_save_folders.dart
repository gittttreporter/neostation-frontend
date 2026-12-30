import 'dart:io';

import 'package:path/path.dart' as path;
import 'package:path_provider/path_provider.dart';

import '../data/datasources/sqlite_service.dart';
import '../repositories/neosync_save_folder_repository.dart';
import '../repositories/system_repository.dart';
import 'logger_service.dart';

/// Gives NeoSync the built-in Android emulator's save folders.
///
/// NeoSync syncs a standalone emulator through a save folder per system, which
/// the player picks. The built-in emulator's is inside the app, where no picker
/// reaches, and known, so it is registered here.
class BuiltInSaveFolders {
  static final _log = LoggerService.instance;

  static const _package = 'com.neogamelab.neostation';

  /// The id the folder of system [emulatorUniqueId] is registered under, or
  /// null for another emulator's. One for all of a system's built-in cores:
  /// they share the folder.
  static String? slugFor(String emulatorUniqueId) {
    final end = emulatorUniqueId.indexOf('.$_package');
    if (end <= 0) return null;
    return emulatorUniqueId.substring(0, end + _package.length + 1);
  }

  /// Registers the folder of every system that syncs and has a built-in
  /// emulator. Safe to run at each start.
  static Future<void> register() async {
    if (!Platform.isAndroid) return;
    try {
      final base = await getExternalStorageDirectory();
      if (base == null) return;
      for (final system in await SystemRepository.getAllSystems()) {
        final id = system.id;
        if (id == null || !system.neosync.sync) continue;
        final emulators = await SqliteService.getStandaloneEmulatorsBySystemId(
          id,
        );
        final slug = emulators
            .map((e) => slugFor(e['unique_identifier']?.toString() ?? ''))
            .nonNulls
            .firstOrNull;
        if (slug == null) continue;
        // The emulator activity names the folder by the system's id.
        final systemId = slug.substring(0, slug.indexOf('.'));
        final folder = path.join(base.path, 'builtin', 'saves', systemId);
        await Directory(folder).create(recursive: true);
        await NeoSyncSaveFolderRepository.saveFolder(
          system.folderName,
          slug,
          folder,
        );
      }
    } catch (e) {
      _log.w('Could not register the built-in save folders: $e');
    }
  }
}
