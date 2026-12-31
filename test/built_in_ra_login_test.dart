import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:neostation/services/built_in_ra_login.dart';

void main() {
  test('a password is posted and exchanged for a token', () async {
    final client = MockClient((request) async {
      expect(request.method, 'POST');
      expect(request.url.query, isEmpty);
      expect(request.bodyFields, {'r': 'login2', 'u': 'ana', 'p': 'a&b c'});
      return http.Response('{"Success":true,"User":"Ana","Token":"t1"}', 200);
    });

    expect(await BuiltInRaLogin.signIn(' ana ', 'a&b c', client: client), {
      'username': 'Ana',
      'token': 't1',
    });
  });

  test('a refused password gives nothing', () async {
    final client = MockClient(
      (_) async => http.Response('{"Success":false}', 401),
    );

    expect(await BuiltInRaLogin.signIn('ana', 'no', client: client), isNull);
  });

  test('a server error is not taken for a wrong password', () async {
    final client = MockClient(
      (_) async => http.Response('{"Success":false}', 503),
    );

    expect(
      BuiltInRaLogin.signIn('ana', 'pw', client: client),
      throwsA(isA<HttpException>()),
    );
  });
}
