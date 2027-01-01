import 'dart:convert';

import 'package:crypto/crypto.dart';
import 'package:energytwin_mobile/auth.dart';
import 'package:energytwin_mobile/estimate.dart';
import 'package:energytwin_mobile/gateway.dart';
import 'package:energytwin_mobile/main.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';

String fakeJwt(Map<String, dynamic> claims) {
  String b64(Map<String, dynamic> obj) =>
      base64UrlEncode(utf8.encode(jsonEncode(obj))).replaceAll('=', '');
  return '${b64({'alg': 'RS256', 'typ': 'JWT'})}.${b64(claims)}.sig';
}

class MemoryJournal extends Journal {
  Json data = {};
  MemoryJournal() : super(() => throw UnimplementedError());
  @override
  Future<Json> read() async => Map<String, dynamic>.from(data);
  @override
  Future<void> save(Json data) async {
    this.data = Map<String, dynamic>.from(data);
  }
}

void main() {
  final authConfig = AuthConfig(
    keycloakBaseUrl: Uri.parse('http://localhost:8085'),
    realm: 'energytwin',
    clientId: 'energytwin-mobile',
    redirectUri: 'ma.energytwin.mobile://callback',
    callbackUrlScheme: 'ma.energytwin.mobile',
  );
  final gatewayUrl = Uri.parse('http://localhost:8090');

  test('Connexion OIDC + PKCE S256 vérifie state, code_challenge et stocke les jetons', () async {
    final store = MemoryTokenStore();
    String? capturedChallenge;
    String? capturedMethod;
    String? capturedNonce;
    String? exchangedVerifier;

    final httpClient = MockClient((request) async {
      expect(request.url.path, '/realms/energytwin/protocol/openid-connect/token');
      final form = Uri.splitQueryString(request.body);
      exchangedVerifier = form['code_verifier'];
      expect(form['grant_type'], 'authorization_code');
      expect(form['client_id'], 'energytwin-mobile');
      expect(form['code'], 'auth-code-123');
      final expectedChallenge = base64UrlEncode(
        sha256.convert(ascii.encode(exchangedVerifier!)).bytes,
      ).replaceAll('=', '');
      expect(capturedChallenge, expectedChallenge);
      expect(capturedMethod, 'S256');

      final access = fakeJwt({
        'sub': 'sub-user-1',
        'preferred_username': 'resident1',
        'name': 'Resident Un',
        'email': 'resident1@energytwin.local',
        'realm_access': {
          'roles': ['USER'],
        },
      });
      final idToken = fakeJwt({
        'sub': 'sub-user-1',
        'nonce': capturedNonce,
        'preferred_username': 'resident1',
        'name': 'Resident Un',
      });
      return http.Response(
        jsonEncode({
          'access_token': access,
          'refresh_token': 'ref-1',
          'id_token': idToken,
          'expires_in': 300,
        }),
        200,
      );
    });

    final auth = AuthController(
      config: authConfig,
      store: store,
      httpClient: httpClient,
      authenticate: (url, scheme) async {
        expect(scheme, 'ma.energytwin.mobile');
        capturedChallenge = url.queryParameters['code_challenge'];
        capturedMethod = url.queryParameters['code_challenge_method'];
        capturedNonce = url.queryParameters['nonce'];
        final state = url.queryParameters['state']!;
        return Uri.parse(
          'ma.energytwin.mobile://callback?code=auth-code-123&state=$state',
        );
      },
    );

    await auth.restore();
    expect(auth.authenticated, false);
    final ok = await auth.login();
    expect(ok, true);
    expect(auth.session?.sub, 'sub-user-1');
    expect(auth.session?.username, 'resident1');
    expect(auth.session?.roles, ['USER']);
    expect(exchangedVerifier, isNotNull);
  });

  testWidgets(
    'Déconnexion et changement de compte isolent totalement le journal local, la demande en cours et la dernière estimation',
    (tester) async {
      final store = MemoryTokenStore();
      final journals = <String, MemoryJournal>{
        'sub-a': MemoryJournal(),
        'sub-b': MemoryJournal(),
      };
      String nextUser = 'sub-a';
      String? lastNonce;
      final authHeadersSeen = <String>[];

      final httpClient = MockClient((request) async {
        if (request.url.path.endsWith('/token')) {
          final isA = nextUser == 'sub-a';
          final access = fakeJwt({
            'sub': nextUser,
            'preferred_username': isA ? 'resident1' : 'resident2',
            'name': isA ? 'Resident Un' : 'Resident Deux',
            'realm_access': {
              'roles': ['USER'],
            },
          });
          final id = fakeJwt({'sub': nextUser, 'nonce': lastNonce});
          return http.Response(
            jsonEncode({
              'access_token': access,
              'refresh_token': isA ? 'ref-a' : 'ref-b',
              'id_token': id,
              'expires_in': 300,
            }),
            200,
          );
        }
        if (request.url.path.endsWith('/logout')) {
          return http.Response('', 204);
        }
        authHeadersSeen.add(request.headers['Authorization'] ?? '');
        if (request.url.path == '/api/v1/meters') {
          final rawToken = request.headers['Authorization']!.replaceFirst('Bearer ', '');
          final payloadPart = base64Url.normalize(rawToken.split('.')[1]);
          final claims = jsonDecode(utf8.decode(base64Url.decode(payloadPart))) as Map<String, dynamic>;
          final isA = claims['sub'] == 'sub-a';
          return http.Response(
            jsonEncode({
              'content': [
                {
                  'id': isA ? 'meter-a' : 'meter-b',
                  'displayName': isA ? 'Maison A' : 'Maison B',
                  'externalId': isA ? 'EXT-A' : 'EXT-B',
                },
              ],
              'totalPages': 1,
            }),
            200,
          );
        }
        if (request.url.path.contains('/observations')) {
          return http.Response(jsonEncode({'content': [], 'totalPages': 0}), 200);
        }
        if (request.method == 'POST' &&
            request.url.path == '/api/v1/forecasts/requests') {
          return http.Response(
            jsonEncode({
              'request_id': 'req-a-1',
              'status': 'COMPLETED',
              'forecast_for': '2026-12-30T15:00:00Z',
              'historical': false,
              'result': {'predicted_kwh': 3.21, 'unit': 'kWh'},
            }),
            200,
          );
        }
        return http.Response(jsonEncode({'content': [], 'total_pages': 0}), 200);
      });

      final auth = AuthController(
        config: authConfig,
        store: store,
        httpClient: httpClient,
        authenticate: (url, scheme) async {
          lastNonce = url.queryParameters['nonce'];
          final state = url.queryParameters['state']!;
          return Uri.parse('ma.energytwin.mobile://callback?code=c&state=$state');
        },
      );
      final api = Gateway(
        gatewayUrl,
        httpClient,
        tokenProvider: auth.getValidAccessToken,
        onUnauthorized: auth.expireSession,
      );

      await tester.pumpWidget(
        EnergyTwin.authenticated(
          auth: auth,
          api: api,
          journalForUser: (sub) => journals[sub]!,
        ),
      );
      await tester.pumpAndSettle();

      // Écran de connexion affiché avant authentification
      expect(find.text('Se connecter avec Keycloak'), findsOneWidget);

      // Connexion User A -> sélection compteur A -> lancement estimation (3,21 kWh)
      await tester.tap(find.text('Se connecter avec Keycloak'));
      await tester.pumpAndSettle();
      await tester.tap(find.text('Choisir un compteur'));
      await tester.pumpAndSettle();
      await tester.tap(find.text('Maison A'));
      await tester.pumpAndSettle();
      await tester.tap(find.text('Estimer ma consommation'));
      await tester.pumpAndSettle();
      expect(find.text('3,21 kWh'), findsOneWidget);
      expect(authHeadersSeen.every((h) => h.startsWith('Bearer ')), true);

      // Déconnexion User A
      await tester.tap(find.byTooltip('Compte et déconnexion'));
      await tester.pumpAndSettle();
      expect(find.text('Resident Un'), findsOneWidget);
      await tester.tap(find.text('Se déconnecter'));
      await tester.pumpAndSettle();
      expect(find.text('Se connecter avec Keycloak'), findsOneWidget);
      expect(find.text('3,21 kWh'), findsNothing);

      // Connexion User B -> aucune trace de User A (ni compteur, ni dernière estimation, ni demande)
      nextUser = 'sub-b';
      await tester.tap(find.text('Se connecter avec Keycloak'));
      await tester.pumpAndSettle();
      expect(find.text('Choisir un compteur'), findsOneWidget);
      expect(find.text('3,21 kWh'), findsNothing);
      expect(find.text('Maison A'), findsNothing);
      expect(journals['sub-b']!.data, isEmpty);
      expect(journals['sub-a']!.data['last'], isNotNull);
    },
  );

  test('Renouvellement de jeton sur 401 et expiration propre sans marquer une demande REFUSED', () async {
    final store = MemoryTokenStore();
    int meterCalls = 0;
    bool allowRefresh = true;

    final httpClient = MockClient((request) async {
      if (request.url.path.endsWith('/token')) {
        final form = Uri.splitQueryString(request.body);
        if (form['grant_type'] == 'refresh_token') {
          if (!allowRefresh) {
            return http.Response('{"error":"invalid_grant"}', 400);
          }
          return http.Response(
            jsonEncode({
              'access_token': fakeJwt({
                'sub': 'u1',
                'preferred_username': 'resident1',
                'realm_access': {
                  'roles': ['USER'],
                },
              }),
              'refresh_token': 'ref-2',
              'expires_in': 300,
            }),
            200,
          );
        }
      }
      if (request.url.path == '/api/v1/meters') {
        meterCalls++;
        if (meterCalls == 1) {
          return http.Response('{"error":"UNAUTHORIZED"}', 401);
        }
        return http.Response(jsonEncode({'content': [], 'totalPages': 0}), 200);
      }
      return http.Response('{"error":"UNAUTHORIZED"}', 401);
    });

    final auth = AuthController(
      config: authConfig,
      store: store,
      httpClient: httpClient,
    );
    await store.write(
      'energytwin_session_${sha256.convert(utf8.encode('${authConfig.keycloakBaseUrl}|${authConfig.realm}|${authConfig.clientId}'))}',
      jsonEncode(
        AuthSession(
          sub: 'u1',
          username: 'resident1',
          name: 'Resident Un',
          roles: const ['USER'],
          accessToken: 'stale-token',
          refreshToken: 'ref-1',
          expiresAt: DateTime.now().toUtc().add(const Duration(minutes: 5)),
        ).toJson(),
      ),
    );
    await auth.restore();
    expect(auth.authenticated, true);

    final api = Gateway(
      gatewayUrl,
      httpClient,
      tokenProvider: auth.getValidAccessToken,
      onUnauthorized: auth.expireSession,
    );

    // 1er appel renvoie 401 -> refresh automatique -> 2e appel réussit
    final page = await api.meters(0);
    expect(page.pages, 0);
    expect(meterCalls, 2);

    // Si le refresh échoue sur une estimation en attente -> session expirée mais job conservé (pas REFUSED)
    allowRefresh = false;
    final journal = MemoryJournal();
    final estimate = Estimate(api, journal);
    await estimate.restore();
    await estimate.start('m1', 'Maison');
    expect(auth.authenticated, false);
    expect(auth.notice, contains('expiré'));
    expect(estimate.job!['status'], 'LOCAL');
    expect(estimate.active, true);
    estimate.dispose();
  });
}
