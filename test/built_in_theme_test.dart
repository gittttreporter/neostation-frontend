import 'package:flutter_test/flutter_test.dart';
import 'package:neostation/services/built_in_theme.dart';
import 'package:neostation/themes/dark_theme.dart';

void main() {
  testWidgets('the emulator gets the theme colors and sizes', (tester) async {
    final described = BuiltInTheme.describe(
      darkTheme.copyWith(extensions: const []),
      unit: 0.5,
    );

    expect(described['surface'], 0xFF24252D);
    expect(described['primary'], 0xFFF1EDE4);
    expect(described['outline'], 0xFF2E3039);
    expect(described['radiusExternal'], 7);
    expect(described['unit'], 0.5);
    expect(described['textScale'], 1);
  });
}
