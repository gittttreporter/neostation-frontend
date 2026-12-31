import 'package:flutter_test/flutter_test.dart';
import 'package:neostation/services/launcher_service.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  final launcher = LauncherService.instance;

  setUpAll(() async {
    expect(await launcher.loadSystemConfig('gb.json'), isTrue);
  });

  test('a removed RetroArch choice keeps its core', () {
    for (final id in ['gb.ra.sameboy', 'gb.ra64.sameboy', 'gb.ra.fixgb']) {
      expect(
        launcher.builtInReplacement('gb', id),
        'gb.com.neogamelab.neostation.${id.split('.').last}',
      );
    }
  });

  test('a core without a built-in entry gets the default one', () {
    final fallback = launcher.builtInReplacement('gb', 'gb.ra.nothing');

    expect(fallback, 'gb.com.neogamelab.neostation');
    expect(launcher.builtInReplacement('gb', null), fallback);
  });
}
