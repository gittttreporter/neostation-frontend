import 'dart:convert';
import 'dart:io';

import 'package:http/http.dart' as http;
import 'package:path/path.dart' as path;
import 'package:path_provider/path_provider.dart';

import 'logger_service.dart';

/// Signs the built-in Android emulator in to RetroAchievements from
/// NeoStation's own sign-in form.
///
/// The web API key NeoStation uses can only read a profile. Unlocking needs the
/// token RetroAchievements gives for a password, so the password is exchanged
/// for one here and never stored.
class BuiltInRaLogin {
  static const _fileName = 'builtin_ra.json';

  /// The username and token for [password]; null when it is refused.
  /// Throws when RetroAchievements can't be asked.
  static Future<Map<String, String>?> signIn(
    String username,
    String password, {
    http.Client? client,
  }) async {
    final post = client?.post ?? http.post;
    final response = await post(
      Uri.parse('https://retroachievements.org/dorequest.php'),
      headers: {'User-Agent': 'NeoStation/1.0'},
      // In the body, so it can't end up in a logged address.
      body: {'r': 'login2', 'u': username.trim(), 'p': password},
    ).timeout(const Duration(seconds: 15));
    final data = jsonDecode(response.body);
    if (data is! Map) throw const FormatException('Unexpected answer');
    final user = data['User'];
    final token = data['Token'];
    if (data['Success'] == true && user is String && token is String) {
      return {'username': user, 'token': token};
    }
    if (response.statusCode >= 500 || response.statusCode == 429) {
      throw HttpException('RetroAchievements answered ${response.statusCode}');
    }
    return null;
  }

  /// Hands [login] from [signIn] to the emulator, which runs in another
  /// process; null signs it out.
  static Future<void> store(Map<String, String>? login) async {
    if (!Platform.isAndroid) return;
    try {
      final dir = await getApplicationSupportDirectory();
      final file = File(path.join(dir.path, _fileName));
      if (login != null) {
        await file.writeAsString(jsonEncode(login), flush: true);
      } else if (await file.exists()) {
        await file.delete();
      }
    } catch (e) {
      LoggerService.instance.w('Could not update the emulator sign-in: $e');
    }
  }
}
