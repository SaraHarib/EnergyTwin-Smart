import 'package:flutter/widgets.dart' show Scrollable;
import 'dart:async';
import 'dart:convert';
import 'dart:io';
import 'dart:ui';

import 'package:energytwin_mobile/estimate.dart';
import 'package:energytwin_mobile/gateway.dart';
import 'package:energytwin_mobile/main.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';

final url = Uri.parse('http://localhost:8090');
http.Response reply(Json json, [int code = 200]) =>
    http.Response.bytes(utf8.encode(jsonEncode(json)), code);

class MemoryJournal extends Journal {
  Json data = {};
  MemoryJournal() : super(() => throw UnimplementedError());
  @override
  Future<Json> read() async => data;
  @override
  Future<void> save(Json data) async {
    this.data = data;
  }
}

void main() {
  testWidgets(
    'Hors ligne, les essais automatiques plafonnent à trente secondes',
    (tester) async {
      int posts = 0;
      final flow = Estimate(
        Gateway(
          url,
          MockClient((request) async {
            posts++;
            throw http.ClientException('offline');
          }),
        ),
        MemoryJournal(),
      );

      await flow.restore();
      await flow.start('m1', 'Maison');
      expect(posts, 1);
      for (final seconds in [2, 4, 8, 16, 30, 30]) {
        final before = posts;
        await tester.pump(Duration(seconds: seconds - 1));
        expect(posts, before);
        await tester.pump(const Duration(seconds: 1));
        expect(posts, before + 1);
      }
      flow.dispose();
    },
  );
  test('Pages du Gateway : routes, filtres et enveloppes réelles', () async {
    final routes = <String>[];
    final api = Gateway(
      url,
      MockClient((r) async {
        routes.add(r.url.path);
        expect(r.url.queryParameters['page'], '1');
        expect(
          r.url.queryParameters['size'],
          r.url.path == '/api/v1/meters' ? '100' : '20',
        );
        final archive = r.url.path.endsWith('/forecasts/requests');
        final spring = r.url.path.contains('/meters');
        if (!spring) expect(r.url.queryParameters['meter_id'], 'm1');
        return reply({
          archive ? 'forecasts' : 'content': [
            {'id': 'entrée'},
          ],
          spring ? 'totalPages' : 'total_pages': 3,
        });
      }),
    );
    for (final page in await Future.wait([
      api.meters(1),
      api.observations('m1', 1),
      api.archive('m1', 1),
      api.alerts('m1', 1),
    ])) {
      expect(page.pages, 3);
      expect(page.rows.single['id'], 'entrée');
    }
    expect(routes, [
      '/api/v1/meters',
      '/api/v1/meters/m1/observations',
      '/api/v1/forecasts/requests',
      '/api/v1/alerts',
    ]);
  });

  test(
    'POST perdu, redémarrage, POST identique puis reprise uniquement par GET',
    () async {
      final dir = await Directory.systemTemp.createTemp('energytwin');
      addTearDown(() => dir.delete(recursive: true));
      Journal open() => Journal(() async => File('${dir.path}/estimate.json'));
      final calls = <http.Request>[];
      final api = Gateway(
        url,
        MockClient((r) async {
          calls.add(r);
          final saved = (await open().read())['job'];
          if (r.method == 'POST') {
            expect(r.url.path, '/api/v1/forecasts/requests');
            expect(r.body, saved['body']);
            expect(r.headers['Idempotency-Key'], saved['key']);
            expect(jsonDecode(r.body), {'meter_id': 'm1'});
            if (calls.length == 1) throw http.ClientException('response lost');
            expect(r.bodyBytes, calls.first.bodyBytes);
            expect(
              r.headers['Idempotency-Key'],
              calls.first.headers['Idempotency-Key'],
            );
            return reply({'request_id': 'r1', 'status': 'PENDING'}, 202);
          }
          expect(saved['request_id'], 'r1');
          expect(r.url.path, '/api/v1/forecasts/requests/r1');
          if (calls.length == 4) throw http.ClientException('offline');
          if (calls.length == 3) {
            return reply({
              'request_id': 'r1',
              'status': 'RUNNING',
              'error_code': 'WORKER_INTERRUPTED',
            });
          }
          return reply({
            'request_id': 'r1',
            'status': 'COMPLETED',
            'forecast_for': '2026-12-20T10:00:00Z',
            'result': {'predicted_kwh': 2.5, 'unit': 'kWh'},
          });
        }),
      );
      var flow = Estimate(api, open());
      await flow.restore();
      await flow.start('m1', 'Maison');
      expect(flow.notice, contains('Hors ligne'));
      flow.dispose();
      flow = Estimate(api, open());
      await flow.restore();
      expect(flow.job!['status'], 'PENDING');
      flow.dispose();
      flow = Estimate(api, open());
      await flow.restore();
      expect(flow.job!['status'], 'RUNNING');
      await flow.sync();
      expect(flow.notice, contains('Hors ligne'));
      expect(flow.job!['status'], 'RUNNING');
      flow.dispose();
      flow = Estimate(api, open());
      await flow.restore();
      flow.dispose();
      flow = Estimate(api, open());
      await flow.restore();
      expect(flow.last!['error_code'], isNull);
      expect(flow.last!['result']['predicted_kwh'], 2.5);
      expect(calls.map((r) => r.method), ['POST', 'POST', 'GET', 'GET', 'GET']);
      flow.dispose();
    },
  );

  test(
    'Une clé refusée est terminale et le dernier résultat reste disponible',
    () async {
      final store = MemoryJournal()
        ..data = {
          'last': {
            'result': {'predicted_kwh': 1.2},
          },
        };
      final flow = Estimate(
        Gateway(url, MockClient((r) async => reply({}, 409))),
        store,
      );
      await flow.restore();
      await flow.start('m2', 'Bureau');
      expect(flow.active, false);
      expect(flow.job!['http'], 409);
      expect(flow.last!['result']['predicted_kwh'], 1.2);
      flow.dispose();
    },
  );

  testWidgets('Deux clics pendant un POST ne créent qu’une demande', (
    tester,
  ) async {
    final pending = Completer<http.Response>();
    int posts = 0;
    final api = Gateway(
      url,
      MockClient((r) async {
        if (r.method == 'POST') {
          posts++;
          return pending.future;
        }
        return reply({
          'content': [
            {'id': 'm1', 'displayName': 'Maison', 'externalId': 'ABC'},
          ],
          'totalPages': 1,
        });
      }),
    );
    await tester.pumpWidget(
      EnergyTwin(api: api, estimate: Estimate(api, MemoryJournal())),
    );
    await tester.tap(find.text('Choisir un compteur'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Maison'));
    await tester.pumpAndSettle();
    final button = find.text('Estimer ma consommation');
    await tester.tap(button);
    await tester.tap(button);
    await tester.pump();
    expect(posts, 1);
    pending.complete(
      reply({
        'request_id': 'r',
        'status': 'FAILED',
        'error_code': 'FORECAST_PROCESSING_FAILED',
      }),
    );
    await tester.pumpAndSettle();
    expect(
      find.text('Impossible de calculer votre estimation'),
      findsOneWidget,
    );
  });

  testWidgets(
    'Coupure pendant GET : backoff progressif sur le même request_id puis COMPLETED à la reconnexion',
    (tester) async {
      final gets = <String>[];
      int getAttempts = 0;
      final api = Gateway(
        url,
        MockClient((r) async {
          if (r.method == 'POST') {
            return reply({
              'request_id': 'req-4g',
              'status': 'PENDING',
              'forecast_for': '2026-12-30T15:00:00Z',
              'historical': false,
            }, 202);
          }
          gets.add(r.url.path);
          getAttempts++;
          if (getAttempts <= 3) {
            throw http.ClientException('4G lost during GET');
          }
          return reply({
            'request_id': 'req-4g',
            'status': 'COMPLETED',
            'forecast_for': '2026-12-30T15:00:00Z',
            'historical': false,
            'result': {'predicted_kwh': 1.45, 'unit': 'kWh'},
          });
        }),
      );
      final flow = Estimate(api, MemoryJournal());
      await flow.restore();
      await flow.start('m1', 'Maison');
      expect(flow.job!['status'], 'PENDING');
      expect(gets, isEmpty);

      // Polling normal à 3 s -> 1ère coupure GET -> backoff 2 s
      await tester.pump(const Duration(seconds: 3));
      expect(getAttempts, 1);
      expect(flow.notice, contains('Hors ligne'));

      // Backoff 2 s -> 2ème coupure GET -> backoff 4 s
      await tester.pump(const Duration(seconds: 1));
      expect(getAttempts, 1);
      await tester.pump(const Duration(seconds: 1));
      expect(getAttempts, 2);

      // Backoff 4 s -> 3ème coupure GET -> backoff 8 s
      await tester.pump(const Duration(seconds: 3));
      expect(getAttempts, 2);
      await tester.pump(const Duration(seconds: 1));
      expect(getAttempts, 3);

      // Reconnexion après 8 s -> passage à COMPLETED sur le même request_id
      await tester.pump(const Duration(seconds: 8));
      expect(getAttempts, 4);
      expect(gets, List.filled(4, '/api/v1/forecasts/requests/req-4g'));
      expect(flow.job!['status'], 'COMPLETED');
      expect(flow.last!['result']['predicted_kwh'], 1.45);
      expect(flow.notice, isNull);
      flow.dispose();
    },
  );

  testWidgets(
    'Consultation hors connexion de la dernière estimation, distinction historique/actuelle et liste Alertes vide sans "0 page"',
    (tester) async {
      final store = MemoryJournal()
        ..data = {
          'last': {
            'name': 'Maison',
            'forecast_for': '2026-12-29T10:00:00Z',
            'historical': true,
            'result': {'predicted_kwh': 1.85, 'unit': 'kWh'},
          },
          'job': {
            'name': 'Maison',
            'request_id': 'r-hist',
            'status': 'COMPLETED',
            'forecast_for': '2026-12-29T10:00:00Z',
            'historical': true,
          },
        };
      final offlineApi = Gateway(
        url,
        MockClient((r) async => throw http.ClientException('offline')),
      );
      await tester.pumpWidget(
        EnergyTwin(api: offlineApi, estimate: Estimate(offlineApi, store)),
      );
      await tester.pumpAndSettle();

      // Dernière estimation consultable hors connexion avec distinction simulation historique et date sur job
      expect(
        find.text('Dernière estimation · Estimation sur données passées'),
        findsOneWidget,
      );
      expect(find.text('1,85 kWh'), findsOneWidget);
      await tester.scrollUntilVisible(
        find.text('Votre estimation est disponible'),
        150,
        scrollable: find.byType(Scrollable).first,
      );
      await tester.pumpAndSettle();

      expect(find.text('Votre estimation est disponible'), findsOneWidget);
      expect(
        find.textContaining('Estimation sur données passées · 29/12/2026'),
        findsOneWidget,
      );

      // Liste Alertes vide : pas de "0 page"
      final alertsApi = Gateway(
        url,
        MockClient((r) async {
          if (r.url.path == '/api/v1/meters') {
            return reply({
              'content': [
                {'id': 'm1', 'displayName': 'Maison', 'externalId': 'EXT-1'},
              ],
              'totalPages': 1,
            });
          }
          if (r.url.path.contains('/observations')) {
            return reply({'content': [], 'totalPages': 0});
          }
          return reply({'content': [], 'total_pages': 0});
        }),
      );
      await tester.pumpWidget(
        EnergyTwin(
          api: alertsApi,
          estimate: Estimate(alertsApi, MemoryJournal()),
        ),
      );
      await tester.tap(find.text('Choisir un compteur'));
      await tester.pumpAndSettle();
      await tester.tap(find.text('Maison'));
      await tester.pumpAndSettle();
      await tester.tap(find.text('Alertes'));
      await tester.pumpAndSettle();

      expect(find.text('Aucune alerte.'), findsOneWidget);
      expect(find.text('0 page'), findsNothing);
    },
  );

  test(
    'isHistoricalRun distingue prévision actuelle et simulation historique selon l’heure UTC d’émission',
    () {
      expect(
        isHistoricalRun({
          'forecast_for': '2026-12-30T14:00:00Z',
          'issued_at': '2026-12-30T14:54:55Z',
        }),
        false,
      );
      expect(
        isHistoricalRun({
          'forecast_for': '2026-12-30T14:00:00Z',
          'issued_at': '2026-12-30T15:00:00Z',
        }),
        true,
      );
      expect(isHistoricalRun({'forecast_for': '2026-12-30T14:00:00Z'}), isNull);
    },
  );

  testWidgets(
    'Tableau de bord affiche la consommation mesurée, distingue les compteurs homonymes et protège le changement de compteur pendant une demande',
    (tester) async {
      final api = Gateway(
        url,
        MockClient((r) async {
          if (r.url.path == '/api/v1/meters') {
            return reply({
              'content': [
                {
                  'id': 'm-a',
                  'displayName': 'Compteur Test',
                  'externalId': 'ext-a',
                },
                {
                  'id': 'm-b',
                  'displayName': 'Compteur Test',
                  'externalId': 'ext-b',
                },
              ],
              'totalPages': 1,
            });
          }
          if (r.url.path == '/api/v1/meters/m-a/observations') {
            return reply({
              'content': [
                {
                  'consumptionKwh': 1.35,
                  'intervalStartUtc': '2026-12-30T14:00:00Z',
                },
              ],
              'totalPages': 1,
            });
          }
          if (r.url.path == '/api/v1/meters/m-b/observations') {
            return reply({'content': [], 'totalPages': 0});
          }
          if (r.method == 'POST') {
            return reply({
              'request_id': 'req-a',
              'status': 'PENDING',
              'forecast_for': '2026-12-30T15:00:00Z',
              'historical': false,
            }, 202);
          }
          return reply({
            'request_id': 'req-a',
            'status': 'PENDING',
            'forecast_for': '2026-12-30T15:00:00Z',
            'historical': false,
          });
        }),
      );
      final flow = Estimate(api, MemoryJournal());
      await tester.pumpWidget(EnergyTwin(api: api, estimate: flow));
      await tester.pumpAndSettle();

      // Sélection du compteur A -> affiche la dernière consommation mesurée
      await tester.tap(find.text('Choisir un compteur'));
      await tester.pumpAndSettle();
      await tester.tap(find.text('ext-a'));
      await tester.pumpAndSettle();
      expect(find.text('1,35 kWh'), findsOneWidget);

      // Lancement d'une estimation sur A -> identifiant externe visible dans la carte job
      await tester.tap(find.text('Estimer ma consommation'));
      await tester.pump();
      expect(find.text('Votre demande est en attente'), findsOneWidget);
      expect(find.textContaining('Compteur Test (ext-a)'), findsOneWidget);

      // Changement vers compteur homonyme B pendant la demande active sur A
      await tester.tap(find.text('ext-a'));
      await tester.pump(const Duration(milliseconds: 400));
      await tester.pump(const Duration(milliseconds: 400));
      await tester.tap(find.text('ext-b'));
      await tester.pump(const Duration(milliseconds: 400));
      await tester.pump(const Duration(milliseconds: 400));
      expect(
        find.text('Une demande est déjà en cours pour un autre compteur.'),
        findsOneWidget,
      );
    },
  );

  testWidgets(
    'Graphiques de consommation, statistiques récentes et écran mobile compact (360x780) sans débordement',
    (tester) async {
      tester.view.physicalSize = const Size(360, 780);
      tester.view.devicePixelRatio = 1.0;
      addTearDown(tester.view.reset);

      final api = Gateway(
        url,
        MockClient((r) async {
          if (r.url.path == '/api/v1/meters') {
            return reply({
              'content': [
                {
                  'id': 'm1',
                  'displayName': 'Compteur Maison',
                  'externalId': 'home-01',
                },
              ],
              'totalPages': 1,
            });
          }
          if (r.url.path == '/api/v1/meters/m1/observations') {
            return reply({
              'content': [
                {
                  'consumptionKwh': 1.4,
                  'intervalStartUtc': '2026-12-30T14:00:00Z',
                },
                {
                  'consumptionKwh': 1.0,
                  'intervalStartUtc': '2026-12-30T13:00:00Z',
                },
                {
                  'consumptionKwh': 1.8,
                  'intervalStartUtc': '2026-12-30T12:00:00Z',
                },
              ],
              'totalPages': 1,
            });
          }
          return reply({'content': [], 'total_pages': 0});
        }),
      );

      await tester.pumpWidget(
        EnergyTwin(api: api, estimate: Estimate(api, MemoryJournal())),
      );
      await tester.pumpAndSettle();

      await tester.tap(find.text('Choisir un compteur'));
      await tester.pumpAndSettle();
      await tester.tap(find.text('home-01'));
      await tester.pumpAndSettle();

      expect(find.text('1,4 kWh'), findsOneWidget);
      expect(find.text('Moyenne récente'), findsOneWidget);
      expect(find.text('Consommation maximale'), findsOneWidget);
      expect(find.text('Évolution de la consommation'), findsOneWidget);

      await tester.tap(find.text('Ma conso'));
      await tester.pumpAndSettle();
      expect(find.text('Consommation par heure'), findsOneWidget);
    },
  );
}
