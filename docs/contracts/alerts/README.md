# Threshold Service — contrat pour revue

Les routes publiques passent par le Gateway sous `/api/v1/alerts`. Les UUID désignent les identifiants internes. Les valeurs d’énergie sont exprimées en kWh et les horodatages en ISO 8601 UTC.

## Évaluation

`POST /api/v1/alerts/evaluate` prend un objet JSON comme celui-ci (UUID illustratif).

```json
{"forecast_id":"00000000-0000-4000-8000-000000000001"}
```

Exemple de forme de réponse HTTP 200 pour une évaluation sans règle active, avec des données de test.

```json
{
  "forecast_id":"00000000-0000-4000-8000-000000000001",
  "evaluated_at":"2026-01-01T12:15:00Z",
  "timing":"ANTICIPATED",
  "evaluated_rules":0,
  "outcome":"NO_ACTIVE_RULES",
  "created_alert_ids":[],
  "already_existing_alert_ids":[]
}
```

La réponse distingue aussi `NO_THRESHOLD_EXCEEDED`, `CREATED` et `ALREADY_EXISTS`. Si le même appel retrouve des alertes et en crée d’autres, le résultat est `CREATED` et les deux listes contiennent leurs identifiants respectifs. Le compteur de règles porte sur les règles actuellement actives. Les identifiants historiques restent consultables même après désactivation. Les règles GT et GTE comparent exactement les décimales. Une réévaluation utilise les règles actives au moment de cet appel. Pour une cible passée, elle ne reconstitue pas les règles d’une date antérieure.

L’instant de décision précède strictement la cible pour `ANTICIPATED`. À partir du début de l’heure cible, la décision est `RETROSPECTIVE`. Chaque alerte conserve son instant de détection initial, même si une nouvelle évaluation a lieu plus tard.

## Consultation et transitions

| Méthode et chemin relatif | Entrée | Réponse 200 |
|---|---|---|
| GET / | Filtres facultatifs `meter_id`, `status`. Pagination `page` (0 par défaut), `size` (50 par défaut, 1 à 200). Utiliser le chemin de base sans barre finale. | `content`, `page`, `size`, `total_elements`, `total_pages`. Tri par détection puis UUID décroissants. |
| GET /{id} | UUID d’alerte | `alert` et `history` chronologique. |
| POST /{id}/acknowledge | `{"actor_label":"operateur-test"}` | Alerte acquittée. |
| POST /{id}/resolve | Même corps | Alerte résolue. |

La vue contient `id`, `rule_id`, `rule_version`, `forecast_id`, `meter_id`, `forecast_for`, `model_id`, `model_version`, `predicted_kwh`, `threshold_snapshot_kwh`, `comparison_snapshot`, `status`, `detected_at`, `timing`, `acknowledged_at`, `resolved_at`. Chaque événement contient `id`, `action`, `from_status`, `to_status`, `actor_label`, `occurred_at`. Le libellé d’acteur (1 à 100 caractères) est déclaré par l’appelant. Le parcours retenu est OPEN → ACKNOWLEDGED → RESOLVED. La résolution directe depuis OPEN reste une option de mission soumise à validation. Une transition rejouée répond 409.

| HTTP | Cause |
|---|---|
| 400 | JSON, UUID, statut de filtre ou pagination invalide. |
| 404 | Alerte ou prévision introuvable. |
| 409 | Transition incompatible avec le statut courant. |
| 422 | Identifiant de prévision absent du corps, acteur invalide ou prévision inexploitable. |
| 502 | Corps Forecast illisible, absent, identifiant différent ou compteur absent. |
| 503 | Forecast inaccessible, délai dépassé ou erreur HTTP amont autre que 404. |

## Contrat Forecast provisoire à valider avec Houda

La base c92c366 et la référence locale `origin/feature/houda-forecast` (d62c829) ne publient pas encore `GET /api/v1/forecasts/{id}`. Cette dernière expose le catalogue `/models`. Le client Threshold utilise les noms du schéma de runs et de l’exemple public du PDF de Houda.

| Champ du détail proposé | Exigence |
|---|---|
| id, meter_id | UUID du run demandé et UUID interne du compteur. |
| status | SUCCEEDED. |
| issued_at, forecast_for | Émission effective, au plus tard à l’évaluation. La cible commence à une heure UTC exacte. Une cible passée est admise pour les relectures rétrospectives. |
| predicted_kwh | Énergie horaire non négative, compatible avec NUMERIC(14,6). |
| model_id, model_version | Texte non vide, respectivement 80 et 50 caractères maximum. |

Houda doit confirmer ces champs pour un run archivé et l’immuabilité de sa prévision. FastAPI utilise `prediction_kwh` pour son contrat interne. Threshold contacte uniquement Forecast. Un 404 reste possible tant que la route de détail manque.

## Mise en service et tests

Sara doit configurer `FORECAST_URL=http://energy-forecast-service:8082` et `METER_URL=http://meter-service:8081` dans l’environnement du conteneur Threshold. Les défauts locaux sont localhost sur les mêmes ports, avec 2 secondes pour la connexion et 3 secondes pour la lecture.

Depuis la racine, lancer `mvn -B -ntp -pl threshold-service verify` après avoir défini `THRESHOLD_TEST_DB_URL=jdbc:postgresql://127.0.0.1:55433/threshold_test`, `THRESHOLD_TEST_DB_USER` et `THRESHOLD_TEST_DB_PASSWORD` pour une base de test isolée. Les tests utilisent des UUID de fixture et laissent des lignes dans cette base. Le Jenkinsfile lance le cycle Maven standard. Le Testcontainer PostgreSQL 17 du Meter Service est privé à sa suite. Sara doit provisionner une base de test Threshold et injecter les trois variables dans l’agent pour exécuter aussi les tests Threshold.

Les endpoints des règles sont documentés dans le [guide des règles](../../../threshold-service/RULES_GUIDE.md).
