import 'package:flutter_test/flutter_test.dart';
import 'package:neostation/services/built_in_theme.dart';
import 'package:neostation/themes/dark_theme.dart';

void main() {
  testWidgets('the emulator gets the theme colors as ARGB', (tester) async {
    final described = BuiltInTheme.describe(
      darkTheme.copyWith(extensions: const []),
    );

    expect(described['background'], 0xFF111216);
    expect(described['primary'], 0xFFF1EDE4);
    expect(described['onPrimary'], 0xFF111216);
    expect(described['radius'], 12);
  });
}
