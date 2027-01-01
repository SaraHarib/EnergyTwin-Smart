import 'dart:math';

import 'package:flutter/material.dart';
import 'package:http/http.dart' as http;
import 'auth.dart';
import 'charts.dart';
import 'estimate.dart';
import 'gateway.dart';
import 'theme.dart';

void main() {
  WidgetsFlutterBinding.ensureInitialized();
  final gatewayUrl = Gateway.configuredUrl();
  final httpClient = http.Client();
  final auth = AuthController(
    config: AuthConfig.fromEnvironment(),
    store: SecureTokenStore(),
    httpClient: httpClient,
  );
  final api = Gateway(
    gatewayUrl,
    httpClient,
    tokenProvider: auth.getValidAccessToken,
    onUnauthorized: auth.expireSession,
  );
  runApp(
    EnergyTwin.authenticated(
      auth: auth,
      api: api,
      journalForUser: (sub) => Journal.forUser(gatewayUrl, sub),
    ),
  );
}

class EnergyTwin extends StatefulWidget {
  final Gateway api;
  final Estimate? estimate;
  final AuthController? auth;
  final Journal Function(String userSub)? journalForUser;

  const EnergyTwin({
    super.key,
    required this.api,
    required Estimate this.estimate,
  }) : auth = null,
       journalForUser = null;

  const EnergyTwin.authenticated({
    super.key,
    required AuthController this.auth,
    required this.api,
    required Journal Function(String userSub) this.journalForUser,
  }) : estimate = null;

  @override
  State<EnergyTwin> createState() => _EnergyTwinState();
}

class _EnergyTwinState extends State<EnergyTwin> {
  String? _activeSub;
  Estimate? _userEstimate;

  @override
  void initState() {
    super.initState();
    final auth = widget.auth;
    if (auth != null) {
      auth.addListener(_syncUserScope);
      auth.restore();
      _syncUserScope();
    }
  }

  void _syncUserScope() {
    final nextSub = widget.auth?.session?.sub;
    if (nextSub == _activeSub) return;
    _userEstimate?.dispose();
    _userEstimate = null;
    _activeSub = nextSub;
    if (nextSub != null && widget.journalForUser != null) {
      _userEstimate = Estimate(widget.api, widget.journalForUser!(nextSub));
    }
    if (mounted) setState(() {});
  }

  @override
  void dispose() {
    widget.auth?.removeListener(_syncUserScope);
    _userEstimate?.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final auth = widget.auth;
    Widget home;
    if (auth == null) {
      home = Dashboard(api: widget.api, estimate: widget.estimate!);
    } else {
      home = ListenableBuilder(
        listenable: auth,
        builder: (_, _) {
          if (!auth.initialized) {
            return const _SplashScreen();
          }
          final session = auth.session;
          if (session == null || _userEstimate == null) {
            return LoginScreen(auth: auth);
          }
          return Dashboard(
            key: ValueKey(session.sub),
            api: widget.api,
            estimate: _userEstimate!,
            session: session,
            onLogout: auth.logout,
            ownsEstimate: false,
          );
        },
      );
    }

    return MaterialApp(
      title: 'EnergyTwin Smart',
      debugShowCheckedModeBanner: false,
      theme: buildEnergyTwinTheme(),
      home: home,
    );
  }
}

class _SplashScreen extends StatelessWidget {
  const _SplashScreen();

  @override
  Widget build(BuildContext context) => const Scaffold(
    body: Center(
      child: Column(
        mainAxisSize: MainAxisSize.min,
        children: [
          EnergyTwinLogo(size: 56),
          SizedBox(height: 16),
          CircularProgressIndicator(color: EtColors.teal),
        ],
      ),
    ),
  );
}

class LoginScreen extends StatelessWidget {
  final AuthController auth;
  const LoginScreen({super.key, required this.auth});

  @override
  Widget build(BuildContext context) => Scaffold(
    body: Container(
      decoration: const BoxDecoration(
        gradient: RadialGradient(
          center: Alignment(0.85, -0.95),
          radius: 1.15,
          colors: [Color(0x22F9A06E), EtColors.canvas],
        ),
      ),
      child: SafeArea(
        child: Center(
          child: SingleChildScrollView(
            padding: const EdgeInsets.all(20),
            child: ConstrainedBox(
              constraints: const BoxConstraints(maxWidth: 440),
              child: EtPanel(
                padding: const EdgeInsets.all(24),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    const Row(
                      children: [
                        EnergyTwinLogo(size: 46),
                        SizedBox(width: 12),
                        Expanded(
                          child: Column(
                            crossAxisAlignment: CrossAxisAlignment.start,
                            children: [
                              Text.rich(
                                TextSpan(
                                  children: [
                                    TextSpan(
                                      text: 'EnergyTwin ',
                                      style: TextStyle(
                                        fontSize: 20,
                                        fontWeight: FontWeight.w800,
                                        letterSpacing: -0.5,
                                        color: EtColors.ink,
                                      ),
                                    ),
                                    TextSpan(
                                      text: 'Smart',
                                      style: TextStyle(
                                        fontSize: 20,
                                        fontWeight: FontWeight.w800,
                                        letterSpacing: -0.5,
                                        color: EtColors.teal,
                                      ),
                                    ),
                                  ],
                                ),
                              ),
                              Text(
                                'Suivi énergétique sécurisé',
                                style: TextStyle(
                                  fontSize: 12,
                                  color: EtColors.muted,
                                ),
                              ),
                            ],
                          ),
                        ),
                      ],
                    ),
                    const SizedBox(height: 18),
                    const EtEyebrow('Keycloak · OIDC + PKCE', dot: true),
                    const SizedBox(height: 8),
                    const Text(
                      'Connectez-vous à votre espace',
                      style: TextStyle(
                        fontSize: 22,
                        fontWeight: FontWeight.w800,
                        letterSpacing: -0.6,
                        color: EtColors.ink,
                      ),
                    ),
                    const SizedBox(height: 6),
                    const Text(
                      'Accédez à vos compteurs, vos estimations horaires et vos alertes. Vos demandes locales restent séparées par compte.',
                      style: TextStyle(
                        fontSize: 13,
                        color: EtColors.muted,
                        height: 1.45,
                      ),
                    ),
                    if (auth.error != null) ...[
                      const SizedBox(height: 14),
                      Container(
                        padding: const EdgeInsets.all(12),
                        decoration: BoxDecoration(
                          color: EtColors.errorSoft,
                          borderRadius: BorderRadius.circular(12),
                          border: Border.all(color: EtColors.errorBorder),
                        ),
                        child: Text(
                          auth.error!,
                          style: const TextStyle(
                            fontSize: 12.5,
                            fontWeight: FontWeight.w600,
                            color: EtColors.error,
                          ),
                        ),
                      ),
                    ] else if (auth.notice != null) ...[
                      const SizedBox(height: 14),
                      Container(
                        padding: const EdgeInsets.all(12),
                        decoration: BoxDecoration(
                          color: EtColors.tealSoft,
                          borderRadius: BorderRadius.circular(12),
                          border: Border.all(color: EtColors.tealBorder),
                        ),
                        child: Text(
                          auth.notice!,
                          style: const TextStyle(
                            fontSize: 12.5,
                            fontWeight: FontWeight.w600,
                            color: EtColors.tealDeep,
                          ),
                        ),
                      ),
                    ],
                    const SizedBox(height: 18),
                    FilledButton.icon(
                      onPressed: auth.busy ? null : auth.login,
                      icon: auth.busy
                          ? const SizedBox(
                              width: 18,
                              height: 18,
                              child: CircularProgressIndicator(
                                strokeWidth: 2.2,
                                color: Colors.white,
                              ),
                            )
                          : const Icon(Icons.login_rounded),
                      label: Text(
                        auth.busy
                            ? 'Connexion en cours...'
                            : 'Se connecter avec Keycloak',
                      ),
                    ),
                  ],
                ),
              ),
            ),
          ),
        ),
      ),
    ),
  );
}

String amount(dynamic value) => value == null
    ? 'Indisponible'
    : '${value.toString().replaceAll('.', ',')} kWh';

String _compactKwh(double value) =>
    '${value.toStringAsFixed(value >= 10 ? 1 : 2).replaceAll('.', ',')} kWh';

double? _asDouble(dynamic value) {
  if (value is num) return value.toDouble();
  return double.tryParse('$value');
}

String date(dynamic value) {
  final d = DateTime.tryParse('$value')?.toLocal();
  if (d == null) return 'Date indisponible';
  String two(int n) => n.toString().padLeft(2, '0');
  return '${two(d.day)}/${two(d.month)}/${d.year} à ${two(d.hour)} h ${two(d.minute)}';
}

String? kindLabel(dynamic historical) => switch (historical) {
  true => 'Estimation sur données passées',
  false => 'Estimation pour l’heure en cours',
  _ => null,
};

bool? isHistoricalRun(Json row) {
  if (row['historical'] is bool) return row['historical'] as bool;
  final forecastFor = DateTime.tryParse('${row['forecast_for']}')?.toUtc();
  final issuedAt = DateTime.tryParse('${row['issued_at']}')?.toUtc();
  if (forecastFor == null || issuedAt == null) return null;
  final issuedHour = DateTime.utc(
    issuedAt.year,
    issuedAt.month,
    issuedAt.day,
    issuedAt.hour,
  );
  return forecastFor.isBefore(issuedHour);
}

String meterLabel(dynamic name, dynamic externalId) {
  final display = name is String && name.isNotEmpty ? name : 'Compteur';
  final ext = externalId is String && externalId.isNotEmpty ? externalId : null;
  return ext == null ? display : '$display ($ext)';
}

class Dashboard extends StatefulWidget {
  final Gateway api;
  final Estimate estimate;
  final AuthSession? session;
  final Future<void> Function()? onLogout;
  final bool ownsEstimate;
  const Dashboard({
    super.key,
    required this.api,
    required this.estimate,
    this.session,
    this.onLogout,
    this.ownsEstimate = true,
  });

  @override
  State<Dashboard> createState() => _DashboardState();
}

class _DashboardState extends State<Dashboard> {
  Json? meter;
  Future<List<Json>>? recentObservations;
  int tab = 0;

  static const titles = [
    'Tableau de bord',
    'Ma consommation',
    'Mes estimations',
    'Alertes',
  ];

  Estimate get estimate => widget.estimate;

  @override
  void initState() {
    super.initState();
    estimate.restore();
  }

  @override
  void dispose() {
    if (widget.ownsEstimate) {
      estimate.dispose();
    }
    super.dispose();
  }

  Future<void> _showAccountSheet() async {
    final session = widget.session;
    if (session == null) return;
    await showModalBottomSheet<void>(
      context: context,
      showDragHandle: true,
      backgroundColor: EtColors.canvas,
      shape: const RoundedRectangleBorder(
        borderRadius: BorderRadius.vertical(top: Radius.circular(24)),
      ),
      builder: (ctx) => SafeArea(
        top: false,
        child: Padding(
          padding: const EdgeInsets.fromLTRB(20, 4, 20, 20),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              const EtEyebrow('Compte connecté', dot: true),
              const SizedBox(height: 6),
              Text(
                session.name,
                style: Theme.of(ctx).textTheme.headlineSmall,
              ),
              const SizedBox(height: 2),
              Text(
                session.email ?? session.username,
                style: const TextStyle(fontSize: 13, color: EtColors.muted),
              ),
              const SizedBox(height: 10),
              Align(
                alignment: Alignment.centerLeft,
                child: EtStatusPill(
                  label: session.primaryRoleLabel,
                  background: EtColors.tealSoft,
                  foreground: EtColors.tealDeep,
                  borderColor: EtColors.tealBorder,
                  icon: Icons.verified_user_outlined,
                ),
              ),
              const SizedBox(height: 18),
              OutlinedButton.icon(
                onPressed: () async {
                  Navigator.pop(ctx);
                  await widget.onLogout?.call();
                },
                icon: const Icon(Icons.logout_rounded),
                label: const Text('Se déconnecter'),
              ),
            ],
          ),
        ),
      ),
    );
  }

  void _selectMeter(Json selected) {
    final id = selected['id'] as String?;
    setState(() {
      meter = selected;
      recentObservations = id == null ? null : _loadRecentObservations(id);
    });
  }

  Future<List<Json>> _loadRecentObservations(String meterId) async {
    final page = await widget.api.observations(meterId, 0);
    return page.rows;
  }

  Future<void> choose() async {
    final selected = await showModalBottomSheet<Json>(
      context: context,
      showDragHandle: true,
      isScrollControlled: true,
      backgroundColor: EtColors.canvas,
      shape: const RoundedRectangleBorder(
        borderRadius: BorderRadius.vertical(top: Radius.circular(26)),
      ),
      builder: (ctx) => SafeArea(
        top: false,
        child: FractionallySizedBox(
          heightFactor: .78,
          child: Padding(
            padding: const EdgeInsets.fromLTRB(16, 4, 16, 12),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                const EtEyebrow('Compteurs enregistrés', dot: true),
                const SizedBox(height: 6),
                Text(
                  'Mes compteurs',
                  style: Theme.of(ctx).textTheme.headlineSmall,
                ),
                const SizedBox(height: 12),
                Expanded(
                  child: PagedList(
                    load: widget.api.meters,
                    empty: 'Aucun compteur disponible.',
                    emptyIcon: Icons.electric_meter_outlined,
                    tile: (row) {
                      final isSelected = meter?['id'] == row['id'];
                      return Padding(
                        padding: const EdgeInsets.only(bottom: 10),
                        child: Material(
                          color: isSelected
                              ? EtColors.surfaceSoft
                              : EtColors.surface,
                          shape: RoundedRectangleBorder(
                            borderRadius: BorderRadius.circular(16),
                            side: BorderSide(
                              color: isSelected
                                  ? EtColors.teal
                                  : EtColors.border,
                              width: isSelected ? 1.5 : 1,
                            ),
                          ),
                          child: ListTile(
                            contentPadding: const EdgeInsets.symmetric(
                              horizontal: 14,
                              vertical: 4,
                            ),
                            leading: Container(
                              width: 40,
                              height: 40,
                              decoration: BoxDecoration(
                                color: EtColors.tealSoft,
                                borderRadius: BorderRadius.circular(12),
                              ),
                              child: const Icon(
                                Icons.electric_meter_outlined,
                                color: EtColors.teal,
                                size: 20,
                              ),
                            ),
                            title: Text(
                              '${row['displayName'] ?? 'Compteur'}',
                              style: const TextStyle(
                                fontWeight: FontWeight.w700,
                                color: EtColors.ink,
                              ),
                            ),
                            subtitle: Text(
                              '${row['externalId'] ?? ''}',
                              style: const TextStyle(
                                fontSize: 12,
                                color: EtColors.muted,
                              ),
                            ),
                            trailing: isSelected
                                ? const Icon(
                                    Icons.check_circle_rounded,
                                    color: EtColors.teal,
                                  )
                                : const Icon(
                                    Icons.chevron_right_rounded,
                                    color: EtColors.subtle,
                                  ),
                            onTap: () => Navigator.pop(ctx, row),
                          ),
                        ),
                      );
                    },
                  ),
                ),
              ],
            ),
          ),
        ),
      ),
    );
    if (mounted && selected != null) _selectMeter(selected);
  }

  Widget _brandHeader() => ListenableBuilder(
    listenable: estimate,
    builder: (_, _) {
      final isOffline =
          estimate.notice != null && estimate.notice!.contains('Hors ligne');
      return Container(
        decoration: const BoxDecoration(
          color: Color(0xEBFFFFFF),
          border: Border(bottom: BorderSide(color: Color(0xFFE6EFF1))),
        ),
        padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 11),
        child: Row(
          children: [
            const EnergyTwinLogo(size: 38),
            const SizedBox(width: 11),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                mainAxisSize: MainAxisSize.min,
                children: [
                  Text.rich(
                    TextSpan(
                      children: [
                        const TextSpan(
                          text: 'EnergyTwin ',
                          style: TextStyle(
                            fontSize: 16,
                            fontWeight: FontWeight.w800,
                            letterSpacing: -0.4,
                            color: EtColors.ink,
                          ),
                        ),
                        const TextSpan(
                          text: 'Smart',
                          style: TextStyle(
                            fontSize: 16,
                            fontWeight: FontWeight.w800,
                            letterSpacing: -0.4,
                            color: EtColors.teal,
                          ),
                        ),
                      ],
                    ),
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                  ),
                  Text(
                    titles[tab],
                    style: const TextStyle(
                      fontSize: 12,
                      fontWeight: FontWeight.w600,
                      color: EtColors.muted,
                    ),
                  ),
                ],
              ),
            ),
            EtStatusPill(
              label: isOffline ? 'Hors ligne' : 'Suivi actif',
              background: isOffline ? EtColors.warmSoft : EtColors.tealSoft,
              foreground: isOffline ? EtColors.warmInk : EtColors.tealDeep,
              borderColor: isOffline
                  ? const Color(0xFFF6D4BE)
                  : EtColors.tealBorder,
              icon: isOffline ? Icons.wifi_off_rounded : Icons.sensors_rounded,
            ),
            if (widget.session != null) ...[
              const SizedBox(width: 6),
              IconButton(
                tooltip: 'Compte et déconnexion',
                onPressed: _showAccountSheet,
                icon: const Icon(
                  Icons.account_circle_outlined,
                  color: EtColors.inkSecondary,
                ),
              ),
            ],
          ],
        ),
      );
    },
  );

  Widget _meterSelectorBar() {
    final hasMeter = meter != null;
    final extId = meter?['externalId'] as String?;
    return Padding(
      padding: const EdgeInsets.fromLTRB(16, 12, 16, 4),
      child: Material(
        color: EtColors.surface,
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.circular(16),
          side: BorderSide(
            color: hasMeter ? EtColors.tealBorder : EtColors.border,
          ),
        ),
        child: InkWell(
          borderRadius: BorderRadius.circular(16),
          onTap: choose,
          child: Padding(
            padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 11),
            child: Row(
              children: [
                Container(
                  width: 38,
                  height: 38,
                  decoration: BoxDecoration(
                    color: hasMeter ? EtColors.tealSoft : EtColors.canvas,
                    borderRadius: BorderRadius.circular(11),
                  ),
                  child: Icon(
                    Icons.electric_meter_outlined,
                    size: 20,
                    color: hasMeter ? EtColors.teal : EtColors.muted,
                  ),
                ),
                const SizedBox(width: 12),
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      Text(
                        meter?['displayName'] as String? ??
                            'Choisir un compteur',
                        style: const TextStyle(
                          fontSize: 14.5,
                          fontWeight: FontWeight.w700,
                          color: EtColors.ink,
                        ),
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                      ),
                      if (extId != null)
                        Text(
                          extId,
                          style: const TextStyle(
                            fontSize: 11.5,
                            color: EtColors.muted,
                          ),
                          maxLines: 1,
                          overflow: TextOverflow.ellipsis,
                        ),
                    ],
                  ),
                ),
                Container(
                  padding: const EdgeInsets.all(6),
                  decoration: BoxDecoration(
                    color: EtColors.canvas,
                    borderRadius: BorderRadius.circular(9),
                  ),
                  child: const Icon(
                    Icons.expand_more_rounded,
                    size: 18,
                    color: EtColors.inkSecondary,
                  ),
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }

  Widget _lastEstimateCard(Json last) {
    final lastKind = kindLabel(last['historical']);
    final isHist = last['historical'] == true;
    return EtPanel(
      gradient: LinearGradient(
        colors: isHist
            ? const [Color(0xFFFFFFFF), Color(0xFFFFF8EE)]
            : const [Color(0xFFFFFFFF), Color(0xFFEFFCF9), Color(0xFFFFF5EE)],
        begin: Alignment.topLeft,
        end: Alignment.bottomRight,
      ),
      borderColor: isHist ? const Color(0xFFF3DEC1) : EtColors.tealBorder,
      padding: const EdgeInsets.all(16),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            children: [
              Container(
                width: 32,
                height: 32,
                decoration: BoxDecoration(
                  color: isHist ? EtColors.amberSoft : EtColors.warmSoft,
                  borderRadius: BorderRadius.circular(10),
                ),
                child: Icon(
                  isHist ? Icons.history_rounded : Icons.bolt_rounded,
                  size: 18,
                  color: isHist ? EtColors.amberInk : EtColors.warm,
                ),
              ),
              const SizedBox(width: 10),
              Expanded(
                child: Text(
                  lastKind == null
                      ? 'Dernière estimation'
                      : 'Dernière estimation · $lastKind',
                  style: const TextStyle(
                    fontSize: 12.5,
                    fontWeight: FontWeight.w700,
                    color: EtColors.inkSecondary,
                  ),
                ),
              ),
            ],
          ),
          const SizedBox(height: 10),
          FittedBox(
            fit: BoxFit.scaleDown,
            alignment: Alignment.centerLeft,
            child: Text(
              amount(last['result']?['predicted_kwh']),
              style: const TextStyle(
                fontSize: 28,
                fontWeight: FontWeight.w800,
                letterSpacing: -0.9,
                color: EtColors.ink,
                fontFeatures: [FontFeature.tabularFigures()],
              ),
            ),
          ),
          const SizedBox(height: 4),
          Text(
            "${meterLabel(last['name'], last['external_id'])} · ${date(last['forecast_for'])}",
            style: const TextStyle(fontSize: 12, color: EtColors.muted),
          ),
        ],
      ),
    );
  }

  Widget _jobStatusCard(Json job) {
    final status = job['status'] as String?;
    final label = switch (status) {
      'LOCAL' => 'En attente d’envoi',
      'PENDING' => 'Votre demande est en attente',
      'RUNNING' => 'Calcul de votre estimation',
      'COMPLETED' => 'Votre estimation est disponible',
      'FAILED' => 'Impossible de calculer votre estimation',
      'REFUSED' =>
        'La demande n’a pas été acceptée. Vérifiez le compteur et réessayez.',
      _ => '',
    };
    final (icon, iconColor, iconBg, borderColor) = switch (status) {
      'COMPLETED' => (
        Icons.check_circle_outline_rounded,
        EtColors.success,
        EtColors.successSoft,
        EtColors.successBorder,
      ),
      'FAILED' || 'REFUSED' => (
        Icons.error_outline_rounded,
        EtColors.error,
        EtColors.errorSoft,
        EtColors.errorBorder,
      ),
      'RUNNING' => (
        Icons.autorenew_rounded,
        EtColors.teal,
        EtColors.tealSoft,
        EtColors.tealBorder,
      ),
      _ => (
        Icons.schedule_rounded,
        EtColors.warmInk,
        EtColors.warmSoft,
        const Color(0xFFF3DEC1),
      ),
    };
    final jobDetails = <String>[
      meterLabel(job['name'], job['external_id']),
      ?kindLabel(job['historical']),
      if (job['forecast_for'] != null) date(job['forecast_for']),
    ];

    return AnimatedSwitcher(
      duration: const Duration(milliseconds: 220),
      child: EtPanel(
        key: ValueKey('$status-${job['request_id']}'),
        borderColor: borderColor,
        padding: const EdgeInsets.all(15),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Container(
                  width: 38,
                  height: 38,
                  decoration: BoxDecoration(
                    color: iconBg,
                    borderRadius: BorderRadius.circular(11),
                  ),
                  child: Icon(icon, size: 20, color: iconColor),
                ),
                const SizedBox(width: 12),
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(
                        label,
                        style: const TextStyle(
                          fontSize: 14.5,
                          fontWeight: FontWeight.w700,
                          color: EtColors.ink,
                        ),
                      ),
                      const SizedBox(height: 3),
                      Text(
                        jobDetails.join(' · '),
                        style: const TextStyle(
                          fontSize: 12,
                          color: EtColors.muted,
                        ),
                      ),
                    ],
                  ),
                ),
              ],
            ),
            if (estimate.active) ...[
              const SizedBox(height: 12),
              ClipRRect(
                borderRadius: BorderRadius.circular(999),
                child: const LinearProgressIndicator(
                  minHeight: 4,
                  backgroundColor: EtColors.tealSoft,
                  valueColor: AlwaysStoppedAnimation(EtColors.teal),
                ),
              ),
            ],
          ],
        ),
      ),
    );
  }

  Widget _observationsOverview(Json? last) {
    final current = meter;
    final future = recentObservations;
    if (current == null || future == null) return const SizedBox.shrink();

    final lastMatchesMeter =
        last != null &&
        (last['meter_id'] == null || last['meter_id'] == current['id']);
    final predictedVal = lastMatchesMeter
        ? _asDouble(last['result']?['predicted_kwh'])
        : null;

    return FutureBuilder<List<Json>>(
      future: future,
      builder: (ctx, snapshot) {
        if (snapshot.connectionState != ConnectionState.done) {
          return const EtPanel(
            padding: EdgeInsets.all(16),
            child: Row(
              children: [
                SizedBox(
                  width: 20,
                  height: 20,
                  child: CircularProgressIndicator(
                    strokeWidth: 2.2,
                    color: EtColors.teal,
                  ),
                ),
                SizedBox(width: 12),
                Expanded(
                  child: Text(
                    'Chargement de la dernière consommation mesurée...',
                    style: TextStyle(fontSize: 13, color: EtColors.muted),
                  ),
                ),
              ],
            ),
          );
        }
        if (snapshot.hasError) {
          return EtMetricTile(
            label: 'Dernière consommation mesurée',
            value: '—',
            subtitle: snapshot.error is Offline
                ? 'Indisponible hors ligne'
                : snapshot.error is ApiError &&
                      (snapshot.error as ApiError).status == 403
                ? 'Accès refusé'
                : 'Lecture impossible',
            icon: Icons.show_chart_rounded,
            iconColor: EtColors.warmInk,
            iconBg: EtColors.warmSoft,
            glowColor: const Color(0xFFFFDFB1),
            trailing: IconButton(
              tooltip: 'Actualiser la mesure',
              onPressed: () => _selectMeter(current),
              icon: const Icon(Icons.refresh_rounded, size: 19),
            ),
          );
        }

        final rows = snapshot.data ?? const <Json>[];
        final latest = rows.isEmpty ? null : rows.first;
        final points = parseConsumptionPoints(rows);

        final measuredTile = EtMetricTile(
          label: 'Dernière consommation mesurée',
          value: latest == null
              ? 'Aucun relevé'
              : amount(latest['consumptionKwh']),
          subtitle: latest == null
              ? 'Aucun relevé enregistré'
              : date(latest['intervalStartUtc']),
          icon: Icons.show_chart_rounded,
          iconColor: EtColors.teal,
          iconBg: EtColors.tealSoft,
          glowColor: const Color(0xFFB9F8ED),
          trailing: IconButton(
            tooltip: 'Actualiser la mesure',
            onPressed: () => _selectMeter(current),
            icon: const Icon(Icons.refresh_rounded, size: 19),
          ),
        );

        if (points.length < 2) return measuredTile;

        final avg =
            points.map((p) => p.kwh).reduce((a, b) => a + b) / points.length;
        final peak = points.map((p) => p.kwh).reduce(max);

        return Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            measuredTile,
            const SizedBox(height: 12),
            Row(
              children: [
                Expanded(
                  child: EtMetricTile(
                    label: 'Moyenne récente',
                    value: _compactKwh(avg),
                    subtitle: 'Sur ${points.length} relevés horaires',
                    icon: Icons.analytics_outlined,
                    iconColor: EtColors.indigo,
                    iconBg: EtColors.indigoSoft,
                    glowColor: const Color(0xFFD0E6FF),
                  ),
                ),
                const SizedBox(width: 12),
                Expanded(
                  child: EtMetricTile(
                    label: 'Consommation maximale',
                    value: _compactKwh(peak),
                    subtitle: 'Maximum récent',
                    icon: Icons.trending_up_rounded,
                    iconColor: EtColors.warmInk,
                    iconBg: EtColors.warmSoft,
                    glowColor: const Color(0xFFFFDFB1),
                  ),
                ),
              ],
            ),
            const SizedBox(height: 12),
            EtPanel(
              padding: const EdgeInsets.all(18),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  const EtEyebrow('Consommation mesurée'),
                  const SizedBox(height: 4),
                  const Text(
                    'Évolution de la consommation',
                    style: TextStyle(
                      fontSize: 16,
                      fontWeight: FontWeight.w800,
                      letterSpacing: -0.3,
                      color: EtColors.ink,
                    ),
                  ),
                  const SizedBox(height: 12),
                  ConsumptionTrendChart(
                    points: points,
                    predictedKwh: predictedVal,
                  ),
                ],
              ),
            ),
          ],
        );
      },
    );
  }

  Widget summary() {
    final job = estimate.job;
    final last = estimate.last;
    final activeForOtherMeter =
        estimate.active &&
        meter != null &&
        job?['meter_id'] is String &&
        job!['meter_id'] != meter!['id'];
    final canStart =
        meter != null && estimate.ready && !estimate.busy && !estimate.active;

    return ListView(
      padding: const EdgeInsets.fromLTRB(16, 10, 16, 20),
      children: [
        EtPanel(
          gradient: EtColors.heroGradient,
          borderColor: const Color(0xFFE0EFEC),
          padding: const EdgeInsets.all(16),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              const EtEyebrow('Suivi de votre consommation', dot: true),
              const SizedBox(height: 8),
              Text.rich(
                TextSpan(
                  children: [
                    const TextSpan(
                      text: 'Comprendre votre ',
                      style: TextStyle(
                        fontSize: 21,
                        fontWeight: FontWeight.w800,
                        letterSpacing: -0.7,
                        height: 1.15,
                        color: EtColors.ink,
                      ),
                    ),
                    const TextSpan(
                      text: 'consommation.',
                      style: TextStyle(
                        fontSize: 21,
                        fontWeight: FontWeight.w800,
                        letterSpacing: -0.7,
                        height: 1.15,
                        color: EtColors.teal,
                      ),
                    ),
                  ],
                ),
              ),
              const SizedBox(height: 6),
              Text(
                meter == null
                    ? 'Suivez votre consommation d’électricité et consultez vos alertes. Choisissez un compteur pour commencer.'
                    : 'Estimez votre consommation d’électricité pour l’heure en cours ou consultez vos mesures.',
                style: const TextStyle(
                  fontSize: 12.5,
                  color: EtColors.muted,
                  height: 1.4,
                ),
              ),
              const SizedBox(height: 8),
              const Text(
                '1 kWh correspond à un appareil de 1 000 W utilisé pendant une heure.',
                style: TextStyle(fontSize: 11.5, color: EtColors.muted),
              ),
              const SizedBox(height: 12),
              SizedBox(
                width: double.infinity,
                child: FilledButton.icon(
                  onPressed: canStart
                      ? () => estimate.start(
                          meter!['id'],
                          '${meter!['displayName'] ?? 'Compteur'}',
                          externalId: meter!['externalId'] as String?,
                        )
                      : null,
                  icon: const Icon(Icons.bolt_rounded),
                  label: const Text('Estimer ma consommation'),
                ),
              ),
            ],
          ),
        ),
        if (activeForOtherMeter) ...[
          const SizedBox(height: 12),
          Container(
            padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 12),
            decoration: BoxDecoration(
              color: EtColors.amberSoft,
              borderRadius: BorderRadius.circular(14),
              border: Border.all(color: const Color(0xFFF3D5A5)),
            ),
            child: const Row(
              children: [
                Icon(Icons.info_outline_rounded, color: EtColors.amberInk),
                SizedBox(width: 10),
                Expanded(
                  child: Text(
                    'Une demande est déjà en cours pour un autre compteur.',
                    style: TextStyle(
                      fontSize: 13,
                      fontWeight: FontWeight.w600,
                      color: EtColors.amberInk,
                    ),
                  ),
                ),
              ],
            ),
          ),
        ],
        if (estimate.notice != null) ...[
          const SizedBox(height: 12),
          Container(
            padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 12),
            decoration: BoxDecoration(
              color: EtColors.warmSoft,
              borderRadius: BorderRadius.circular(14),
              border: Border.all(color: const Color(0xFFF6D4BE)),
            ),
            child: Row(
              children: [
                Icon(
                  estimate.notice!.contains('Hors ligne')
                      ? Icons.wifi_off_rounded
                      : Icons.info_outline_rounded,
                  color: EtColors.warmInk,
                ),
                const SizedBox(width: 10),
                Expanded(
                  child: Text(
                    estimate.notice!,
                    style: const TextStyle(
                      fontSize: 13,
                      fontWeight: FontWeight.w600,
                      color: EtColors.warmInk,
                    ),
                  ),
                ),
                if (!estimate.ready)
                  TextButton(
                    onPressed: estimate.restore,
                    child: const Text('Réessayer'),
                  ),
              ],
            ),
          ),
        ],
        if (last != null) ...[
          const SizedBox(height: 12),
          _lastEstimateCard(last),
        ],
        if (job != null) ...[const SizedBox(height: 12), _jobStatusCard(job)],
        if (meter != null) ...[
          const SizedBox(height: 12),
          _observationsOverview(last),
        ],
      ],
    );
  }

  Widget records(String id) {
    final api = widget.api;
    return PagedList(
      key: ValueKey((tab, id)),
      load: (p) => switch (tab) {
        1 => api.observations(id, p),
        2 => api.archive(id, p),
        _ => api.alerts(id, p),
      },
      empty: [
        '',
        'Aucune mesure enregistrée.',
        'Aucune estimation enregistrée.',
        'Aucune alerte.',
      ][tab],
      emptyIcon: [
        Icons.home_outlined,
        Icons.show_chart_rounded,
        Icons.history_rounded,
        Icons.notifications_none_rounded,
      ][tab],
      emptyHint: [
        null,
        'Les relevés horaires enregistrés pour ce compteur apparaîtront ici.',
        'Estimez votre consommation depuis l’accueil pour retrouver vos résultats ici.',
        'Aucune consommation dépassant la limite n’a été détectée.',
      ][tab],
      headerBuilder: tab == 1
          ? (rows) {
              final points = parseConsumptionPoints(rows);
              if (points.length < 2) return null;
              return Padding(
                padding: const EdgeInsets.only(bottom: 12),
                child: EtPanel(
                  padding: const EdgeInsets.all(16),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      const EtEyebrow('Relevés horaires'),
                      const SizedBox(height: 4),
                      const Text(
                        'Consommation par heure',
                        style: TextStyle(
                          fontSize: 16,
                          fontWeight: FontWeight.w800,
                          color: EtColors.ink,
                        ),
                      ),
                      const SizedBox(height: 12),
                      ConsumptionBarChart(points: points),
                    ],
                  ),
                ),
              );
            }
          : null,
      tile: (row) {
        if (tab == 1) {
          return Padding(
            padding: const EdgeInsets.only(bottom: 9),
            child: EtPanel(
              padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 12),
              child: Row(
                children: [
                  Container(
                    width: 36,
                    height: 36,
                    decoration: BoxDecoration(
                      color: EtColors.tealSoft,
                      borderRadius: BorderRadius.circular(10),
                    ),
                    child: const Icon(
                      Icons.show_chart_rounded,
                      size: 18,
                      color: EtColors.teal,
                    ),
                  ),
                  const SizedBox(width: 12),
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(
                          amount(row['consumptionKwh']),
                          style: const TextStyle(
                            fontSize: 15.5,
                            fontWeight: FontWeight.w800,
                            color: EtColors.ink,
                            fontFeatures: [FontFeature.tabularFigures()],
                          ),
                        ),
                        const SizedBox(height: 2),
                        Text(
                          date(row['intervalStartUtc']),
                          style: const TextStyle(
                            fontSize: 12,
                            color: EtColors.muted,
                          ),
                        ),
                      ],
                    ),
                  ),
                ],
              ),
            ),
          );
        }
        if (tab == 2) {
          final isFailed = row['status'] == 'FAILED';
          final hist = isHistoricalRun(row);
          final runKind = kindLabel(hist);
          final actual = row['actual_kwh'];
          return Padding(
            padding: const EdgeInsets.only(bottom: 9),
            child: EtPanel(
              padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 12),
              child: Row(
                crossAxisAlignment: CrossAxisAlignment.center,
                children: [
                  Container(
                    width: 38,
                    height: 38,
                    decoration: BoxDecoration(
                      color: isFailed
                          ? EtColors.errorSoft
                          : hist == true
                          ? EtColors.amberSoft
                          : EtColors.tealSoft,
                      borderRadius: BorderRadius.circular(11),
                    ),
                    child: Icon(
                      isFailed
                          ? Icons.error_outline_rounded
                          : hist == true
                          ? Icons.history_rounded
                          : Icons.bolt_rounded,
                      size: 19,
                      color: isFailed
                          ? EtColors.error
                          : hist == true
                          ? EtColors.amberInk
                          : EtColors.teal,
                    ),
                  ),
                  const SizedBox(width: 12),
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(
                          isFailed
                              ? 'Calcul échoué'
                              : amount(row['predicted_kwh']),
                          style: TextStyle(
                            fontSize: 15.5,
                            fontWeight: FontWeight.w800,
                            color: isFailed ? EtColors.error : EtColors.ink,
                            fontFeatures: const [FontFeature.tabularFigures()],
                          ),
                        ),
                        const SizedBox(height: 3),
                        Text(
                          runKind == null
                              ? date(row['forecast_for'])
                              : '${date(row['forecast_for'])} · $runKind',
                          style: const TextStyle(
                            fontSize: 12,
                            color: EtColors.muted,
                          ),
                        ),
                        if (actual != null) ...[
                          const SizedBox(height: 2),
                          Text(
                            'Consommation réelle · ${amount(actual)}',
                            style: const TextStyle(
                              fontSize: 11.5,
                              fontWeight: FontWeight.w600,
                              color: EtColors.tealDeep,
                            ),
                          ),
                        ],
                      ],
                    ),
                  ),
                  if (runKind != null) ...[
                    const SizedBox(width: 8),
                    EtStatusPill(
                      label: hist == true ? 'Passée' : 'Actuelle',
                      background: hist == true
                          ? EtColors.amberSoft
                          : EtColors.tealSoft,
                      foreground: hist == true
                          ? EtColors.amberInk
                          : EtColors.tealDeep,
                    ),
                  ],
                ],
              ),
            ),
          );
        }
        final (state, bg, fg) = switch (row['status']) {
          'OPEN' => ('Ouverte', EtColors.warmSoft, EtColors.warmInk),
          'ACKNOWLEDGED' => (
            'Prise en compte',
            EtColors.indigoSoft,
            EtColors.indigo,
          ),
          'RESOLVED' => ('Résolue', EtColors.successSoft, EtColors.success),
          _ => ('État inconnu', EtColors.canvas, EtColors.muted),
        };
        return Padding(
          padding: const EdgeInsets.only(bottom: 10),
          child: EtPanel(
            padding: EdgeInsets.zero,
            child: Theme(
              data: Theme.of(
                context,
              ).copyWith(dividerColor: Colors.transparent),
              child: ExpansionTile(
                tilePadding: const EdgeInsets.symmetric(
                  horizontal: 14,
                  vertical: 4,
                ),
                childrenPadding: const EdgeInsets.fromLTRB(14, 0, 14, 14),
                leading: Container(
                  width: 36,
                  height: 36,
                  decoration: BoxDecoration(
                    color: bg,
                    borderRadius: BorderRadius.circular(10),
                  ),
                  child: Icon(
                    Icons.notifications_active_outlined,
                    size: 18,
                    color: fg,
                  ),
                ),
                title: Text(
                  'Consommation élevée · $state',
                  style: const TextStyle(
                    fontSize: 14,
                    fontWeight: FontWeight.w700,
                    color: EtColors.ink,
                  ),
                ),
                subtitle: Text(
                  date(row['detected_at']),
                  style: const TextStyle(fontSize: 12, color: EtColors.muted),
                ),
                children: [
                  Container(
                    width: double.infinity,
                    padding: const EdgeInsets.all(12),
                    decoration: BoxDecoration(
                      color: EtColors.canvas,
                      borderRadius: BorderRadius.circular(12),
                      border: Border.all(color: EtColors.borderSoft),
                    ),
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(
                          "Consommation estimée · ${amount(row['predicted_kwh'])}",
                          style: const TextStyle(
                            fontSize: 13.5,
                            fontWeight: FontWeight.w700,
                            color: EtColors.ink,
                          ),
                        ),
                        const SizedBox(height: 4),
                        Text(
                          [
                            "Limite de consommation · ${amount(row['threshold_snapshot_kwh'])}",
                            if (row['forecast_for'] != null)
                              "Heure visée · ${date(row['forecast_for'])}",
                          ].join(' · '),
                          style: const TextStyle(
                            fontSize: 12,
                            color: EtColors.muted,
                          ),
                        ),
                      ],
                    ),
                  ),
                ],
              ),
            ),
          ),
        );
      },
    );
  }

  @override
  Widget build(BuildContext context) => Scaffold(
    body: Container(
      decoration: const BoxDecoration(
        gradient: RadialGradient(
          center: Alignment(0.85, -0.95),
          radius: 1.15,
          colors: [Color(0x1FF9A06E), EtColors.canvas],
        ),
      ),
      child: SafeArea(
        child: Column(
          children: [
            _brandHeader(),
            Expanded(
              child: Center(
                child: ConstrainedBox(
                  constraints: const BoxConstraints(maxWidth: 760),
                  child: Column(
                    children: [
                      _meterSelectorBar(),
                      Expanded(
                        child: tab == 0
                            ? ListenableBuilder(
                                listenable: estimate,
                                builder: (_, _) => summary(),
                              )
                            : meter == null
                            ? Center(
                                child: Padding(
                                  padding: const EdgeInsets.all(24),
                                  child: EtEmptyBox(
                                    icon: Icons.electric_meter_outlined,
                                    message: 'Sélectionnez un compteur',
                                    hint:
                                        'Choisissez un compteur pour afficher ses données.',
                                    onRefresh: choose,
                                  ),
                                ),
                              )
                            : records(meter!['id']),
                      ),
                    ],
                  ),
                ),
              ),
            ),
          ],
        ),
      ),
    ),
    bottomNavigationBar: Container(
      decoration: const BoxDecoration(
        border: Border(top: BorderSide(color: EtColors.border)),
      ),
      child: NavigationBar(
        selectedIndex: tab,
        onDestinationSelected: (i) => setState(() => tab = i),
        destinations: const [
          NavigationDestination(
            icon: Icon(Icons.dashboard_outlined),
            selectedIcon: Icon(Icons.dashboard_rounded),
            label: 'Accueil',
          ),
          NavigationDestination(
            icon: Icon(Icons.show_chart_rounded),
            label: 'Ma conso',
          ),
          NavigationDestination(
            icon: Icon(Icons.history_rounded),
            label: 'Estimations',
          ),
          NavigationDestination(
            icon: Icon(Icons.notifications_outlined),
            selectedIcon: Icon(Icons.notifications_rounded),
            label: 'Alertes',
          ),
        ],
      ),
    ),
  );
}

class PagedList extends StatefulWidget {
  final Future<DataPage> Function(int) load;
  final Widget Function(Json) tile;
  final String empty;
  final IconData emptyIcon;
  final String? emptyHint;
  final Widget? Function(List<Json>)? headerBuilder;

  const PagedList({
    super.key,
    required this.load,
    required this.tile,
    required this.empty,
    this.emptyIcon = Icons.inbox_outlined,
    this.emptyHint,
    this.headerBuilder,
  });

  @override
  State<PagedList> createState() => _PagedListState();
}

class _PagedListState extends State<PagedList> {
  int index = 0;
  late Future<DataPage> page = widget.load(index);

  void go(int n) => setState(() {
    index = n;
    page = widget.load(n);
  });

  @override
  Widget build(BuildContext context) => FutureBuilder<DataPage>(
    future: page,
    builder: (ctx, snapshot) {
      if (snapshot.connectionState != ConnectionState.done) {
        return const Center(
          child: CircularProgressIndicator(color: EtColors.teal),
        );
      }
      if (snapshot.hasError) {
        final isOffline = snapshot.error is Offline;
        final isForbidden =
            snapshot.error is ApiError &&
            (snapshot.error as ApiError).status == 403;
        return Center(
          child: Padding(
            padding: const EdgeInsets.all(24),
            child: EtEmptyBox(
              icon: isOffline
                  ? Icons.wifi_off_rounded
                  : isForbidden
                  ? Icons.lock_outline_rounded
                  : Icons.cloud_off_rounded,
              message: isOffline
                  ? 'Hors ligne. Vérifiez votre connexion.'
                  : isForbidden
                  ? 'Accès refusé : vos droits ne permettent pas de consulter ces données.'
                  : 'Impossible de charger vos données. Réessayez.',
              onRefresh: () => go(index),
            ),
          ),
        );
      }
      final data = snapshot.requireData;
      final header = data.rows.isEmpty
          ? null
          : widget.headerBuilder?.call(data.rows);
      return Column(
        children: [
          Expanded(
            child: data.rows.isEmpty
                ? Center(
                    child: Padding(
                      padding: const EdgeInsets.all(20),
                      child: EtEmptyBox(
                        icon: widget.emptyIcon,
                        message: widget.empty,
                        hint: widget.emptyHint,
                        onRefresh: () => go(index),
                      ),
                    ),
                  )
                : ListView.builder(
                    key: ValueKey(index),
                    padding: const EdgeInsets.fromLTRB(16, 10, 16, 12),
                    itemCount: data.rows.length + (header == null ? 0 : 1),
                    itemBuilder: (_, i) {
                      if (header != null && i == 0) return header;
                      return widget.tile(data.rows[header == null ? i : i - 1]);
                    },
                  ),
          ),
          if (data.pages > 0)
            Container(
              padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 6),
              decoration: const BoxDecoration(
                color: EtColors.surface,
                border: Border(top: BorderSide(color: EtColors.borderSoft)),
              ),
              child: Row(
                mainAxisAlignment: MainAxisAlignment.center,
                children: [
                  IconButton(
                    tooltip: 'Précédente',
                    onPressed: index > 0 ? () => go(index - 1) : null,
                    icon: const Icon(Icons.chevron_left_rounded),
                  ),
                  Text(
                    'Page ${index + 1} sur ${data.pages}',
                    style: const TextStyle(
                      fontSize: 12.5,
                      fontWeight: FontWeight.w700,
                      color: EtColors.inkSecondary,
                    ),
                  ),
                  IconButton(
                    tooltip: 'Suivante',
                    onPressed: index + 1 < data.pages
                        ? () => go(index + 1)
                        : null,
                    icon: const Icon(Icons.chevron_right_rounded),
                  ),
                  IconButton(
                    tooltip: 'Actualiser',
                    onPressed: () => go(index),
                    icon: const Icon(Icons.refresh_rounded, size: 20),
                  ),
                ],
              ),
            ),
        ],
      );
    },
  );
}
