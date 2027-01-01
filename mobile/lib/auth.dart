import 'dart:async';
import 'dart:convert';
import 'dart:io';
import 'dart:math';

import 'package:crypto/crypto.dart';
import 'package:flutter/foundation.dart';
import 'package:flutter_secure_storage/flutter_secure_storage.dart';
import 'package:flutter_web_auth_2/flutter_web_auth_2.dart';
import 'package:http/http.dart' as http;

class AuthConfig {
  final Uri keycloakBaseUrl;
  final String realm;
  final String clientId;
  final String redirectUri;
  final String callbackUrlScheme;

  const AuthConfig({
    required this.keycloakBaseUrl,
    required this.realm,
    required this.clientId,
    required this.redirectUri,
    required this.callbackUrlScheme,
  });

  factory AuthConfig.fromEnvironment() {
    const keycloakOverride = String.fromEnvironment('KEYCLOAK_URL');
    const realmOverride = String.fromEnvironment('KEYCLOAK_REALM');
    const clientOverride = String.fromEnvironment('KEYCLOAK_CLIENT_ID');
    const redirectOverride = String.fromEnvironment('OIDC_REDIRECT_URI');

    final defaultBase = Platform.isAndroid
        ? 'http://10.0.2.2:8085'
        : 'http://localhost:8085';
    final base = Uri.parse(
      (keycloakOverride.isNotEmpty ? keycloakOverride : defaultBase).replaceAll(
        RegExp(r'/+$'),
        '',
      ),
    );
    final realm = realmOverride.isNotEmpty ? realmOverride : 'energytwin';
    final clientId = clientOverride.isNotEmpty
        ? clientOverride
        : 'energytwin-mobile';

    final redirect = redirectOverride.isNotEmpty
        ? redirectOverride
        : Platform.isAndroid
        ? 'ma.energytwin.mobile://callback'
        : 'http://localhost:43823/callback';

    final redirectParsed = Uri.parse(redirect);
    final scheme = redirectParsed.scheme == 'http' || redirectParsed.scheme == 'https'
        ? '${redirectParsed.scheme}://${redirectParsed.host}:${redirectParsed.port}'
        : redirectParsed.scheme;

    return AuthConfig(
      keycloakBaseUrl: base,
      realm: realm,
      clientId: clientId,
      redirectUri: redirect,
      callbackUrlScheme: scheme,
    );
  }

  Uri get authorizationEndpoint =>
      keycloakBaseUrl.resolve('/realms/$realm/protocol/openid-connect/auth');
  Uri get tokenEndpoint =>
      keycloakBaseUrl.resolve('/realms/$realm/protocol/openid-connect/token');
  Uri get logoutEndpoint =>
      keycloakBaseUrl.resolve('/realms/$realm/protocol/openid-connect/logout');
  String get expectedIssuer => '${keycloakBaseUrl.toString()}/realms/$realm';
}

abstract class TokenStore {
  Future<String?> read(String key);
  Future<void> write(String key, String value);
  Future<void> delete(String key);
}

class SecureTokenStore implements TokenStore {
  final FlutterSecureStorage _storage;
  SecureTokenStore([FlutterSecureStorage? storage])
    : _storage = storage ?? const FlutterSecureStorage();

  @override
  Future<String?> read(String key) => _storage.read(key: key);

  @override
  Future<void> write(String key, String value) =>
      _storage.write(key: key, value: value);

  @override
  Future<void> delete(String key) => _storage.delete(key: key);
}

class MemoryTokenStore implements TokenStore {
  final Map<String, String> _values = {};

  @override
  Future<String?> read(String key) async => _values[key];

  @override
  Future<void> write(String key, String value) async {
    _values[key] = value;
  }

  @override
  Future<void> delete(String key) async {
    _values.remove(key);
  }
}

typedef BrowserAuthenticator =
    Future<Uri> Function(Uri authorizationUrl, String callbackUrlScheme);

Future<Uri> defaultBrowserAuthenticator(
  Uri authorizationUrl,
  String callbackUrlScheme,
) async {
  final result = await FlutterWebAuth2.authenticate(
    url: authorizationUrl.toString(),
    callbackUrlScheme: callbackUrlScheme,
    options: const FlutterWebAuth2Options(useWebview: false),
  );
  return Uri.parse(result);
}

class AuthSession {
  final String sub;
  final String username;
  final String name;
  final String? email;
  final List<String> roles;
  final String accessToken;
  final String? refreshToken;
  final String? idToken;
  final DateTime expiresAt;

  const AuthSession({
    required this.sub,
    required this.username,
    required this.name,
    required this.roles,
    required this.accessToken,
    required this.expiresAt,
    this.email,
    this.refreshToken,
    this.idToken,
  });

  bool get isExpiredSoon => DateTime.now().toUtc().isAfter(
    expiresAt.subtract(const Duration(seconds: 30)),
  );

  String get primaryRoleLabel {
    if (roles.contains('ADMIN')) return 'Administrateur';
    if (roles.contains('OPERATOR')) return 'Opérateur';
    if (roles.contains('USER')) return 'Utilisateur';
    return 'Connecté';
  }

  Map<String, dynamic> toJson() => {
    'sub': sub,
    'username': username,
    'name': name,
    if (email != null) 'email': email,
    'roles': roles,
    'access_token': accessToken,
    if (refreshToken != null) 'refresh_token': refreshToken,
    if (idToken != null) 'id_token': idToken,
    'expires_at': expiresAt.toUtc().toIso8601String(),
  };

  static AuthSession? fromJson(Map<String, dynamic> data) {
    final sub = data['sub'];
    final accessToken = data['access_token'];
    final expiresAt = DateTime.tryParse('${data['expires_at']}')?.toUtc();
    if (sub is! String ||
        sub.isEmpty ||
        accessToken is! String ||
        accessToken.isEmpty ||
        expiresAt == null) {
      return null;
    }
    return AuthSession(
      sub: sub,
      username: '${data['username'] ?? sub}',
      name: '${data['name'] ?? data['username'] ?? sub}',
      email: data['email'] as String?,
      roles: (data['roles'] as List?)?.map((e) => '$e').toList() ?? const [],
      accessToken: accessToken,
      refreshToken: data['refresh_token'] as String?,
      idToken: data['id_token'] as String?,
      expiresAt: expiresAt,
    );
  }
}

class AuthController extends ChangeNotifier {
  final AuthConfig config;
  final TokenStore store;
  final http.Client httpClient;
  final BrowserAuthenticator authenticate;

  AuthController({
    required this.config,
    required this.store,
    required this.httpClient,
    this.authenticate = defaultBrowserAuthenticator,
  });

  AuthSession? _session;
  AuthSession? get session => _session;
  bool get authenticated => _session != null;
  bool initialized = false;
  bool busy = false;
  String? notice;
  String? error;
  Future<String?>? _refreshInFlight;

  String get _storageKey {
    final digest = sha256
        .convert(utf8.encode('${config.keycloakBaseUrl}|${config.realm}|${config.clientId}'))
        .toString();
    return 'energytwin_session_$digest';
  }

  Future<void> restore() async {
    if (initialized) return;
    busy = true;
    notifyListeners();
    try {
      final raw = await store.read(_storageKey);
      if (raw != null && raw.isNotEmpty) {
        final decoded = jsonDecode(raw);
        if (decoded is Map<String, dynamic>) {
          final restored = AuthSession.fromJson(decoded);
          if (restored != null) {
            _session = restored;
            if (restored.isExpiredSoon) {
              await _refreshToken(allowOfflineKeep: true);
            }
          }
        }
      }
    } catch (_) {
      await store.delete(_storageKey);
      _session = null;
    } finally {
      initialized = true;
      busy = false;
      notifyListeners();
    }
  }

  Future<bool> login() async {
    if (busy) return false;
    busy = true;
    error = null;
    notice = null;
    notifyListeners();
    try {
      final verifier = _randomUrlSafe(32);
      final challenge = _pkceChallenge(verifier);
      final state = _randomUrlSafe(24);
      final nonce = _randomUrlSafe(24);

      final authUrl = config.authorizationEndpoint.replace(
        queryParameters: {
          'client_id': config.clientId,
          'redirect_uri': config.redirectUri,
          'response_type': 'code',
          'scope': 'openid profile email',
          'state': state,
          'nonce': nonce,
          'code_challenge': challenge,
          'code_challenge_method': 'S256',
        },
      );

      final callback = await authenticate(authUrl, config.callbackUrlScheme);
      final returnedError = callback.queryParameters['error'];
      if (returnedError != null && returnedError.isNotEmpty) {
        error = 'Connexion annulée ou refusée par Keycloak.';
        return false;
      }
      final returnedState = callback.queryParameters['state'];
      final code = callback.queryParameters['code'];
      if (returnedState != state || code == null || code.isEmpty) {
        error = 'Réponse d’authentification invalide (état PKCE incohérent).';
        return false;
      }

      final tokenResponse = await httpClient
          .post(
            config.tokenEndpoint,
            headers: {'Content-Type': 'application/x-www-form-urlencoded'},
            body: {
              'grant_type': 'authorization_code',
              'client_id': config.clientId,
              'redirect_uri': config.redirectUri,
              'code': code,
              'code_verifier': verifier,
            },
          )
          .timeout(const Duration(seconds: 15));

      if (tokenResponse.statusCode < 200 || tokenResponse.statusCode >= 300) {
        error =
            'Échec de validation du code d’autorisation (HTTP ${tokenResponse.statusCode}).';
        return false;
      }

      final payload =
          jsonDecode(utf8.decode(tokenResponse.bodyBytes))
              as Map<String, dynamic>;
      final created = _parseTokenPayload(payload, expectedNonce: nonce);
      if (created == null) {
        error = 'Jeton Keycloak invalide ou incomplet.';
        return false;
      }
      _session = created;
      await store.write(_storageKey, jsonEncode(created.toJson()));
      notice = null;
      error = null;
      return true;
    } on TimeoutException {
      error = 'Keycloak ne répond pas. Vérifiez la connexion réseau.';
      return false;
    } on SocketException {
      error = 'Serveur Keycloak inaccessible.';
      return false;
    } on http.ClientException {
      error = 'Serveur Keycloak inaccessible.';
      return false;
    } catch (_) {
      error = 'Connexion annulée ou impossible.';
      return false;
    } finally {
      busy = false;
      notifyListeners();
    }
  }

  Future<String?> getValidAccessToken({bool forceRefresh = false}) async {
    final current = _session;
    if (current == null) return null;
    if (!forceRefresh && !current.isExpiredSoon) {
      return current.accessToken;
    }
    return _refreshToken(allowOfflineKeep: false);
  }

  Future<String?> _refreshToken({required bool allowOfflineKeep}) async {
    if (_refreshInFlight != null) {
      return _refreshInFlight!;
    }
    final completer = Completer<String?>();
    _refreshInFlight = completer.future;
    try {
      final current = _session;
      final refresh = current?.refreshToken;
      if (current == null || refresh == null || refresh.isEmpty) {
        await expireSession();
        completer.complete(null);
        return null;
      }
      final response = await httpClient
          .post(
            config.tokenEndpoint,
            headers: {'Content-Type': 'application/x-www-form-urlencoded'},
            body: {
              'grant_type': 'refresh_token',
              'client_id': config.clientId,
              'refresh_token': refresh,
            },
          )
          .timeout(const Duration(seconds: 12));

      if (response.statusCode == 400 || response.statusCode == 401) {
        await expireSession();
        completer.complete(null);
        return null;
      }
      if (response.statusCode < 200 || response.statusCode >= 300) {
        completer.complete(allowOfflineKeep ? current.accessToken : null);
        return allowOfflineKeep ? current.accessToken : null;
      }
      final payload =
          jsonDecode(utf8.decode(response.bodyBytes)) as Map<String, dynamic>;
      final refreshed = _parseTokenPayload(
        payload,
        fallbackRefreshToken: refresh,
        fallbackIdToken: current.idToken,
      );
      if (refreshed == null) {
        await expireSession();
        completer.complete(null);
        return null;
      }
      _session = refreshed;
      await store.write(_storageKey, jsonEncode(refreshed.toJson()));
      notifyListeners();
      completer.complete(refreshed.accessToken);
      return refreshed.accessToken;
    } on TimeoutException {
      completer.complete(allowOfflineKeep ? _session?.accessToken : null);
      return allowOfflineKeep ? _session?.accessToken : null;
    } on SocketException {
      completer.complete(allowOfflineKeep ? _session?.accessToken : null);
      return allowOfflineKeep ? _session?.accessToken : null;
    } on http.ClientException {
      completer.complete(allowOfflineKeep ? _session?.accessToken : null);
      return allowOfflineKeep ? _session?.accessToken : null;
    } finally {
      _refreshInFlight = null;
    }
  }

  Future<void> expireSession() async {
    await store.delete(_storageKey);
    if (_session != null || notice == null) {
      _session = null;
      error = null;
      notice = 'Votre session a expiré. Veuillez vous reconnecter.';
      notifyListeners();
    }
  }

  Future<void> logout() async {
    final current = _session;
    _session = null;
    error = null;
    notice = 'Vous avez été déconnecté.';
    notifyListeners();
    await store.delete(_storageKey);
    final refresh = current?.refreshToken;
    if (refresh != null && refresh.isNotEmpty) {
      try {
        await httpClient
            .post(
              config.logoutEndpoint,
              headers: {'Content-Type': 'application/x-www-form-urlencoded'},
              body: {
                'client_id': config.clientId,
                'refresh_token': refresh,
              },
            )
            .timeout(const Duration(seconds: 6));
      } catch (_) {
        // Offline logout still clears local credentials and isolates local state.
      }
    }
  }

  AuthSession? _parseTokenPayload(
    Map<String, dynamic> payload, {
    String? expectedNonce,
    String? fallbackRefreshToken,
    String? fallbackIdToken,
  }) {
    final accessToken = payload['access_token'];
    if (accessToken is! String || accessToken.isEmpty) return null;
    final accessClaims = _decodeJwtPayload(accessToken);
    if (accessClaims == null) return null;

    final idToken = payload['id_token'] as String? ?? fallbackIdToken;
    final idClaims = idToken == null ? null : _decodeJwtPayload(idToken);
    if (expectedNonce != null &&
        (idClaims == null || idClaims['nonce'] != expectedNonce)) {
      return null;
    }
    final sub = '${idClaims?['sub'] ?? accessClaims['sub'] ?? ''}';
    if (sub.isEmpty) return null;

    final username =
        '${idClaims?['preferred_username'] ?? accessClaims['preferred_username'] ?? sub}';
    final name = '${idClaims?['name'] ?? accessClaims['name'] ?? username}';
    final email = (idClaims?['email'] ?? accessClaims['email']) as String?;
    final roles = _extractRoles(accessClaims);
    final expiresIn = payload['expires_in'];
    final ttl = expiresIn is num && expiresIn > 0 ? expiresIn.toInt() : 300;
    return AuthSession(
      sub: sub,
      username: username,
      name: name,
      email: email,
      roles: roles.isNotEmpty ? roles : _extractRoles(idClaims),
      accessToken: accessToken,
      refreshToken: payload['refresh_token'] as String? ?? fallbackRefreshToken,
      idToken: idToken,
      expiresAt: DateTime.now().toUtc().add(Duration(seconds: ttl)),
    );
  }

  static Map<String, dynamic>? _decodeJwtPayload(String token) {
    final parts = token.split('.');
    if (parts.length != 3) return null;
    try {
      final normalized = base64Url.normalize(parts[1]);
      final decoded = jsonDecode(utf8.decode(base64Url.decode(normalized)));
      return decoded is Map<String, dynamic> ? decoded : null;
    } catch (_) {
      return null;
    }
  }

  static List<String> _extractRoles(Map<String, dynamic>? claims) {
    if (claims == null) return const [];
    final found = <String>{};
    final realmAccess = claims['realm_access'];
    if (realmAccess is Map && realmAccess['roles'] is List) {
      for (final item in realmAccess['roles'] as List) {
        if (item is String && item.trim().isNotEmpty) {
          found.add(item.trim().toUpperCase());
        }
      }
    }
    if (claims['roles'] is List) {
      for (final item in claims['roles'] as List) {
        if (item is String && item.trim().isNotEmpty) {
          found.add(item.trim().toUpperCase());
        }
      }
    }
    return const ['ADMIN', 'OPERATOR', 'USER']
        .where(found.contains)
        .toList(growable: false);
  }

  static String _randomUrlSafe(int bytes) {
    final rng = Random.secure();
    final data = List<int>.generate(bytes, (_) => rng.nextInt(256));
    return base64UrlEncode(data).replaceAll('=', '');
  }

  static String _pkceChallenge(String verifier) =>
      base64UrlEncode(sha256.convert(ascii.encode(verifier)).bytes)
          .replaceAll('=', '');
}
