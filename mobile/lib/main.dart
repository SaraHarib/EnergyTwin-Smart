import 'package:flutter/material.dart';
import 'package:http/http.dart' as http;
import 'estimate.dart';
import 'gateway.dart';

void main() {
  WidgetsFlutterBinding.ensureInitialized();
  final url = Gateway.configuredUrl();
  final api = Gateway(url, http.Client());
  runApp(
    EnergyTwin(api: api, estimate: Estimate(api, Journal.forGateway(url))),
  );
}

class EnergyTwin extends StatelessWidget {
  final Gateway api;
  final Estimate estimate;
  const EnergyTwin({super.key, required this.api, required this.estimate});
  @override
  Widget build(BuildContext context) => MaterialApp(
    title: 'EnergyTwin',
    debugShowCheckedModeBanner: false,
    theme: ThemeData(
      colorScheme: ColorScheme.fromSeed(seedColor: const Color(0xff006b60)),
      scaffoldBackgroundColor: const Color(0xfff5f8f6),
    ),
    home: Dashboard(api: api, estimate: estimate),
  );
}

String amount(dynamic value) => value == null
    ? 'Indisponible'
    : '${value.toString().replaceAll('.', ',')} kWh';
String date(dynamic value) {
  final d = DateTime.tryParse('$value')?.toLocal();
  if (d == null) return 'Date indisponible';
  String two(int n) => n.toString().padLeft(2, '0');
  return '${two(d.day)}/${two(d.month)}/${d.year} à ${two(d.hour)} h ${two(d.minute)}';
}

String? kindLabel(dynamic historical) => switch (historical) {
  true => 'Simulation historique',
  false => 'Prévision actuelle',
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
  const Dashboard({super.key, required this.api, required this.estimate});
  @override
  State<Dashboard> createState() => _DashboardState();
}

class _DashboardState extends State<Dashboard> {
  Json? meter;
  Future<Json?>? latestObservation;
  int tab = 0;
  static const titles = [
    'Tableau de bord',
    'Relevés',
    'Historique',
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
    estimate.dispose();
    super.dispose();
  }

  void _selectMeter(Json selected) {
    final id = selected['id'] as String?;
    setState(() {
      meter = selected;
      latestObservation = id == null ? null : _loadLatestObservation(id);
    });
  }

  Future<Json?> _loadLatestObservation(String meterId) async {
    final page = await widget.api.observations(meterId, 0);
    return page.rows.isEmpty ? null : page.rows.first;
  }

  Future<void> choose() async {
    final selected = await showModalBottomSheet<Json>(
      context: context,
      showDragHandle: true,
      isScrollControlled: true,
      builder: (ctx) => FractionallySizedBox(
        heightFactor: .75,
        child: Column(
          children: [
            Text('Mes compteurs', style: Theme.of(ctx).textTheme.headlineSmall),
            Expanded(
              child: PagedList(
                load: widget.api.meters,
                empty: 'Aucun compteur disponible.',
                tile: (row) => ListTile(
                  leading: const Icon(Icons.electric_meter_outlined),
                  title: Text('${row['displayName'] ?? 'Compteur'}'),
                  subtitle: Text('${row['externalId'] ?? ''}'),
                  onTap: () => Navigator.pop(ctx, row),
                ),
              ),
            ),
          ],
        ),
      ),
    );
    if (mounted && selected != null) _selectMeter(selected);
  }

  Widget measuredCard() {
    final current = meter;
    final future = latestObservation;
    if (current == null || future == null) return const SizedBox.shrink();
    return FutureBuilder<Json?>(
      future: future,
      builder: (ctx, snapshot) {
        if (snapshot.connectionState != ConnectionState.done) {
          return const Card(
            child: ListTile(
              leading: SizedBox(
                width: 20,
                height: 20,
                child: CircularProgressIndicator(strokeWidth: 2),
              ),
              title: Text('Dernière consommation mesurée'),
              subtitle: Text('Chargement...'),
            ),
          );
        }
        if (snapshot.hasError) {
          return Card(
            child: ListTile(
              leading: const Icon(Icons.show_chart),
              title: const Text('Dernière consommation mesurée'),
              subtitle: Text(
                snapshot.error is Offline
                    ? 'Indisponible hors ligne'
                    : 'Lecture impossible',
              ),
              trailing: IconButton(
                tooltip: 'Actualiser la mesure',
                onPressed: () => _selectMeter(current),
                icon: const Icon(Icons.refresh),
              ),
            ),
          );
        }
        final reading = snapshot.data;
        return Card(
          child: ListTile(
            leading: const Icon(Icons.show_chart),
            title: Text(
              reading == null
                  ? 'Aucun relevé disponible'
                  : amount(reading['consumptionKwh']),
            ),
            subtitle: Text(
              reading == null
                  ? 'Dernière consommation mesurée'
                  : 'Dernière consommation mesurée · ${date(reading['intervalStartUtc'])}',
            ),
            trailing: IconButton(
              tooltip: 'Actualiser la mesure',
              onPressed: () => _selectMeter(current),
              icon: const Icon(Icons.refresh),
            ),
          ),
        );
      },
    );
  }

  Widget summary() {
    final job = estimate.job;
    final last = estimate.last;
    final label = switch (job?['status']) {
      'LOCAL' => 'En attente d’envoi',
      'PENDING' => 'Votre demande est en attente',
      'RUNNING' => 'Calcul de votre estimation',
      'COMPLETED' => 'Votre estimation est disponible',
      'FAILED' => 'Impossible de calculer votre estimation',
      'REFUSED' => 'Le service a refusé la demande (HTTP ${job?['http']}).',
      _ => '',
    };
    final lastKind = kindLabel(last?['historical']);
    final jobMeter = job == null
        ? null
        : meterLabel(job['name'], job['external_id']);
    final jobDetails = <String>[
      ?jobMeter,
      ?kindLabel(job?['historical']),
      if (job?['forecast_for'] != null) date(job!['forecast_for']),
    ];
    final activeForOtherMeter =
        estimate.active &&
        meter != null &&
        job?['meter_id'] is String &&
        job!['meter_id'] != meter!['id'];
    return ListView(
      padding: const EdgeInsets.all(16),
      children: [
        measuredCard(),
        if (last != null)
          Card(
            color: Theme.of(context).colorScheme.primaryContainer,
            child: Padding(
              padding: const EdgeInsets.all(24),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    lastKind == null
                        ? 'Dernière estimation'
                        : 'Dernière estimation · $lastKind',
                  ),
                  Text(
                    amount(last['result']?['predicted_kwh']),
                    style: Theme.of(context).textTheme.displaySmall,
                  ),
                  Text(
                    "${meterLabel(last['name'], last['external_id'])} · ${date(last['forecast_for'])}",
                  ),
                ],
              ),
            ),
          ),
        if (job != null)
          Card(
            child: Column(
              children: [
                ListTile(
                  leading: Icon(
                    estimate.active ? Icons.schedule : Icons.receipt_long,
                  ),
                  title: Text(label),
                  subtitle: Text(jobDetails.join(' · ')),
                ),
                if (estimate.active) const LinearProgressIndicator(),
              ],
            ),
          ),
        if (activeForOtherMeter)
          const ListTile(
            leading: Icon(Icons.info_outline),
            title: Text('Une demande est déjà en cours pour un autre compteur.'),
          ),
        if (estimate.notice != null)
          ListTile(
            leading: const Icon(Icons.info_outline),
            title: Text(estimate.notice!),
            trailing: !estimate.ready
                ? TextButton(
                    onPressed: estimate.restore,
                    child: const Text('Réessayer'),
                  )
                : null,
          ),
        if (meter == null)
          const Padding(
            padding: EdgeInsets.symmetric(vertical: 12),
            child: Text('Choisissez un compteur pour estimer sa consommation.'),
          ),
        FilledButton.icon(
          onPressed:
              meter != null &&
                  estimate.ready &&
                  !estimate.busy &&
                  !estimate.active
              ? () => estimate.start(
                  meter!['id'],
                  '${meter!['displayName'] ?? 'Compteur'}',
                  externalId: meter!['externalId'] as String?,
                )
              : null,
          icon: const Icon(Icons.bolt),
          label: const Text('Estimer ma consommation'),
        ),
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
        'Aucune observation.',
        'Aucune prévision archivée.',
        'Aucune alerte.',
      ][tab],
      tile: (row) {
        if (tab == 1) {
          return ListTile(
            title: Text(amount(row['consumptionKwh'])),
            subtitle: Text(date(row['intervalStartUtc'])),
          );
        }
        if (tab == 2) {
          final runKind = kindLabel(isHistoricalRun(row));
          return ListTile(
            title: Text(
              row['status'] == 'FAILED'
                  ? 'Calcul échoué'
                  : amount(row['predicted_kwh']),
            ),
            subtitle: Text(
              runKind == null
                  ? date(row['forecast_for'])
                  : '${date(row['forecast_for'])} · $runKind',
            ),
          );
        }
        final state = switch (row['status']) {
          'OPEN' => 'Ouverte',
          'ACKNOWLEDGED' => 'Prise en compte',
          'RESOLVED' => 'Résolue',
          _ => 'État inconnu',
        };
        return ExpansionTile(
          title: Text('Seuil dépassé · $state'),
          subtitle: Text(date(row['detected_at'])),
          children: [
            ListTile(
              title: Text("Estimation · ${amount(row['predicted_kwh'])}"),
              subtitle: Text([
                "Seuil · ${amount(row['threshold_snapshot_kwh'])}",
                if (row['forecast_for'] != null)
                  "Heure visée · ${date(row['forecast_for'])}",
              ].join(' · ')),
            ),
          ],
        );
      },
    );
  }

  @override
  Widget build(BuildContext context) => Scaffold(
    appBar: AppBar(title: Text(titles[tab])),
    body: SafeArea(
      child: Center(
        child: ConstrainedBox(
          constraints: const BoxConstraints(maxWidth: 760),
          child: Column(
            children: [
              ListTile(
                leading: const Icon(Icons.electric_meter_outlined),
                title: Text(meter?['displayName'] ?? 'Choisir un compteur'),
                subtitle: meter?['externalId'] != null
                    ? Text(meter!['externalId'])
                    : null,
                trailing: const Icon(Icons.expand_more),
                onTap: choose,
              ),
              const Divider(height: 1),
              Expanded(
                child: tab == 0
                    ? ListenableBuilder(
                        listenable: estimate,
                        builder: (_, _) => summary(),
                      )
                    : meter == null
                    ? Center(
                        child: TextButton(
                          onPressed: choose,
                          child: const Text('Sélectionner un compteur'),
                        ),
                      )
                    : records(meter!['id']),
              ),
            ],
          ),
        ),
      ),
    ),
    bottomNavigationBar: NavigationBar(
      selectedIndex: tab,
      onDestinationSelected: (i) => setState(() => tab = i),
      destinations: const [
        NavigationDestination(
          icon: Icon(Icons.home_outlined),
          label: 'Accueil',
        ),
        NavigationDestination(icon: Icon(Icons.show_chart), label: 'Relevés'),
        NavigationDestination(icon: Icon(Icons.history), label: 'Historique'),
        NavigationDestination(
          icon: Icon(Icons.notifications_outlined),
          label: 'Alertes',
        ),
      ],
    ),
  );
}

class PagedList extends StatefulWidget {
  final Future<DataPage> Function(int) load;
  final Widget Function(Json) tile;
  final String empty;
  const PagedList({
    super.key,
    required this.load,
    required this.tile,
    required this.empty,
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
        return const Center(child: CircularProgressIndicator());
      }
      if (snapshot.hasError) {
        return Center(
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              Text(
                snapshot.error is Offline
                    ? 'Hors ligne. Vérifiez votre connexion.'
                    : 'Lecture impossible.',
              ),
              TextButton(
                onPressed: () => go(index),
                child: const Text('Réessayer'),
              ),
            ],
          ),
        );
      }
      final data = snapshot.requireData;
      return Column(
        children: [
          Expanded(
            child: data.rows.isEmpty
                ? Center(
                    child: Column(
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        Text(widget.empty),
                        TextButton.icon(
                          onPressed: () => go(index),
                          icon: const Icon(Icons.refresh),
                          label: const Text('Actualiser'),
                        ),
                      ],
                    ),
                  )
                : ListView.builder(
                    key: ValueKey(index),
                    itemCount: data.rows.length,
                    itemBuilder: (_, i) => widget.tile(data.rows[i]),
                  ),
          ),
          if (data.pages > 0)
            Row(
              mainAxisAlignment: MainAxisAlignment.center,
              children: [
                IconButton(
                  tooltip: 'Précédente',
                  onPressed: index > 0 ? () => go(index - 1) : null,
                  icon: const Icon(Icons.chevron_left),
                ),
                Text('Page ${index + 1} sur ${data.pages}'),
                IconButton(
                  tooltip: 'Suivante',
                  onPressed: index + 1 < data.pages ? () => go(index + 1) : null,
                  icon: const Icon(Icons.chevron_right),
                ),
                IconButton(
                  tooltip: 'Actualiser',
                  onPressed: () => go(index),
                  icon: const Icon(Icons.refresh),
                ),
              ],
            ),
        ],
      );
    },
  );
}
