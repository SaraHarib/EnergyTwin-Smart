import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:http/http.dart' as http;

typedef Json = Map<String, dynamic>;

class ApiError implements Exception {
  final int status;
  const ApiError(this.status);
  bool get retryable => status == 408 || status == 429 || status >= 500;
}

class Offline implements Exception {}

class DataPage {
  final List<Json> rows;
  final int pages;
  DataPage(this.rows, this.pages);
}

class Gateway {
  final Uri base;
  final http.Client client;
  Gateway(this.base, this.client);

  static Uri configuredUrl() {
    const override = String.fromEnvironment('GATEWAY_URL');
    return Uri.parse(
      override.isNotEmpty
          ? override
          : Platform.isAndroid
          ? 'http://10.0.2.2:8090'
          : 'http://localhost:8090',
    );
  }

  Future<Json> _request(
    String path, {
    Map<String, String>? query,
    String? body,
    String? key,
  }) async {
    final uri = base.resolve('/api/v1/$path').replace(queryParameters: query);
    try {
      final response =
          await (body == null
                  ? client.get(uri)
                  : client.post(
                      uri,
                      headers: {
                        'Content-Type': 'application/json; charset=utf-8',
                        'Idempotency-Key': key!,
                      },
                      body: body,
                      encoding: utf8,
                    ))
              .timeout(const Duration(seconds: 12));
      if (response.statusCode < 200 || response.statusCode >= 300) {
        throw ApiError(response.statusCode);
      }
      return jsonDecode(utf8.decode(response.bodyBytes)) as Json;
    } on TimeoutException {
      throw Offline();
    } on http.ClientException {
      throw Offline();
    } on SocketException {
      throw Offline();
    }
  }

  Future<DataPage> _page(
    String path,
    int page, {
    int size = 20,
    String? meter,
    bool spring = false,
    bool archive = false,
  }) async {
    final data = await _request(
      path,
      query: {'page': '$page', 'size': '$size', 'meter_id': ?meter},
    );
    return DataPage(
      (data[archive ? 'forecasts' : 'content'] as List).cast<Json>(),
      data[spring ? 'totalPages' : 'total_pages'] as int,
    );
  }

  Future<DataPage> meters(int page) =>
      _page('meters', page, size: 100, spring: true);
  Future<DataPage> observations(String id, int page) =>
      _page('meters/$id/observations', page, spring: true);
  Future<DataPage> archive(String id, int page) =>
      _page('forecasts/requests', page, meter: id, archive: true);
  Future<DataPage> alerts(String id, int page) =>
      _page('alerts', page, meter: id);

  Future<Json> submit(String key, String body) =>
      _request('forecasts/requests', key: key, body: body);
  Future<Json> status(String id) => _request('forecasts/requests/$id');
}
