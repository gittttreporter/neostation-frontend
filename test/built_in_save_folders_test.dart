import 'package:flutter_test/flutter_test.dart';
import 'package:neostation/services/built_in_save_folders.dart';

void main() {
  test("every built-in core of a system shares one folder id", () {
    const id = 'gb.com.neogamelab.neostation';
    expect(BuiltInSaveFolders.slugFor(id), id);
    expect(BuiltInSaveFolders.slugFor('$id.sameboy'), id);
  });

  test('other emulators have none', () {
    expect(BuiltInSaveFolders.slugFor('gb.ra64.sameboy'), isNull);
    expect(BuiltInSaveFolders.slugFor('psp.org.ppsspp.ppsspp'), isNull);
    expect(BuiltInSaveFolders.slugFor(''), isNull);
  });
}
