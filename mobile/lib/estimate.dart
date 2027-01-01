import 'dart:async';
import 'dart:convert';
import 'dart:io';
import 'dart:math';

import 'package:crypto/crypto.dart';
import 'package:flutter/foundation.dart';
import 'package:path_provider/path_provider.dart';
import 'gateway.dart';

class Journal {
  final Future<File> Function() file;
  Journal(this.file);

  factory Journal.forGateway(Uri base) => Journal(() async {
    final dir = await getApplicationSupportDirectory();
    final name = base64Url.encode(utf8.encode(base.toString()));
    return File('${dir.path}/estimate-$name.json');
  });

  /// Scopes local pending requests and last estimates strictly by Gateway URL and authenticated user subject.
  factory Journal.forUser(Uri base, String userSub) => Journal(() async {
    final dir = await getApplicationSupportDirectory();
    final digest = sha256
        .convert(utf8.encode('${base.toString()}|$userSub'))
        .toString();
    return File('${dir.path}/estimate-u-$digest.json');
  });

  Future<Json> read() async {
    final target = await file();
    if (!await target.exists()) return {};
    return jsonDecode(await target.readAsString()) as Json;
  }

  Future<void> save(Json data) async {
    final target = await file();
    final temp = File('${target.path}.tmp');
    await temp.writeAsString(jsonEncode(data), flush: true);
    await temp.rename(target.path);
  }
}

class Estimate extends ChangeNotifier {
  final Gateway api;
  final Journal journal;
  Estimate(this.api, this.journal);
  Json _data = {};
  Json? get job => _data['job'] as Json?;
  Json? get last => _data['last'] as Json?;
  bool get active =>
      job != null &&
      !{'COMPLETED', 'FAILED', 'REFUSED'}.contains(job!['status']);
  bool ready = false, busy = false, _closed = false;
  String? notice;
  Timer? _timer;
  int _delay = 2;

  void _update() {
    if (!_closed) notifyListeners();
  }

  Future<void> restore() async {
    if (busy || ready) return;
    busy = true;
    try {
      _data = await journal.read();
      ready = true;
      notice = null;
    } catch (_) {
      notice = 'Impossible de lire les demandes enregistrées.';
    } finally {
      busy = false;
      _update();
    }
    if (!_closed && active) await sync();
  }

  Future<void> start(
    String meter,
    String name, {
    String? externalId,
    DateTime? forecastFor,
  }) async {
    if (!ready || active || busy || _closed) return;
    final random = Random.secure();
    final key = base64Url.encode(List.generate(24, (_) => random.nextInt(256)));
    final body = jsonEncode({
      'meter_id': meter,
      if (forecastFor != null)
        'forecast_for': forecastFor.toUtc().toIso8601String(),
    });
    _data = {
      ..._data,
      'job': {
        'key': key,
        'body': body,
        'meter_id': meter,
        'name': name,
        'external_id': ?externalId,
        'status': 'LOCAL',
      },
    };
    _delay = 2;
    await sync();
  }

  Future<void> sync() async {
    if (!active || busy || _closed) return;
    _timer?.cancel();
    busy = true;
    _update();
    final current = job!;
    int? next;
    try {
      // Durably record the exact payload before the first possible transmission.
      await journal.save(_data);
      final id = current['request_id'] as String?;
      final response = id == null
          ? await api.submit(current['key'], current['body'])
          : await api.status(id);
      if (response['request_id'] is! String ||
          (id != null && response['request_id'] != id) ||
          !{
            'PENDING',
            'RUNNING',
            'COMPLETED',
            'FAILED',
          }.contains(response['status'])) {
        throw const FormatException();
      }
      final updated = {
        'key': current['key'],
        'body': current['body'],
        'meter_id': ?current['meter_id'],
        'name': current['name'],
        'external_id': ?current['external_id'],
        ...response,
      };
      _data = {
        ..._data,
        'job': updated,
        if (updated['status'] == 'COMPLETED') 'last': updated,
      };
      _delay = 2;
      notice = null;
      if (active) next = 3;
    } on Offline {
      notice = 'Hors ligne · Reprise automatique dès que possible.';
      next = _backoff();
    } on ApiError catch (error) {
      if (error.status == 401) {
        // Preserve pending request in the user's journal until re-authentication.
        notice = 'Session expirée · Reconnectez-vous pour reprendre le suivi.';
      } else if (error.retryable) {
        notice = 'Service temporairement indisponible. Nouvel essai prévu.';
        next = _backoff();
      } else {
        _data = {
          ..._data,
          'job': {...current, 'status': 'REFUSED', 'http': error.status},
        };
        notice = error.status == 403
            ? 'Accès refusé pour ce compteur.'
            : null;
      }
    } catch (_) {
      notice = 'Suivi interrompu. Vérifiez le stockage et la connexion.';
      next = _backoff();
    }
    try {
      await journal.save(_data);
    } catch (_) {
      // Keep the received ID in memory and retry the write before further I/O.
      notice = 'Sauvegarde locale impossible. Nouvelle tentative prévue.';
      next = _backoff();
    }
    busy = false;
    if (!_closed && next != null) {
      _timer = Timer(Duration(seconds: next), active ? sync : _retrySave);
    }
    _update();
  }

  Future<void> _retrySave() async {
    if (busy || _closed) return;
    busy = true;
    try {
      await journal.save(_data);
      notice = null;
    } catch (_) {
      if (!_closed) _timer = Timer(Duration(seconds: _backoff()), _retrySave);
    } finally {
      busy = false;
      _update();
    }
  }

  int _backoff() {
    final seconds = _delay;
    _delay = min(30, _delay * 2);
    return seconds;
  }

  @override
  void dispose() {
    _closed = true;
    _timer?.cancel();
    super.dispose();
  }
}
