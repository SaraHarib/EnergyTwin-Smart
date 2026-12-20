# Meter Service — Import CSV horaire (Phase 4)

## Périmètre

Ce module importe uniquement des observations **déjà normalisées en heures UTC et kWh** dans la base privée `meter_db`. Il ne convertit pas automatiquement les CSV UCI bruts de 10 minutes / 1 minute, ne remplit pas les heures absentes et ne lit aucune base des autres services.

## Format requis

Encodage UTF-8, séparateur `,`, un en-tête exact et trois colonnes :

```csv
interval_start_utc,consumption_kwh,source_name
2026-12-20T10:00:00Z,0.800000,manual
2026-12-20T11:00:00Z,1.250000,manual
```

- Heure au début exact de l'intervalle UTC, suffixe `Z`.
- kWh positif ou nul, au maximum 8 chiffres entiers et 6 décimales ; ne pas convertir kW en kWh sans connaître la durée.
- `source_name` : 1–80 caractères (`A-Z`, `a-z`, `0-9`, `_`, `-`, `.`).
- Un fichier <= 1 MiB, <= 1000 lignes de données non vides. Une ligne physique = un enregistrement ; les champs multiligne ne sont pas pris en charge.
- Ordre des lignes conservé ; les numéros de ligne commencent à 2 après l'en-tête.

## Endpoint via Gateway

`POST /api/v1/meters/{meterId}/observations/import` — `multipart/form-data`, champ `file`.

- `?dryRun=true` (défaut) : prévisualisation, **aucune écriture** ; compteurs `ready`, `skipped`, `rejected`.
- `?dryRun=false` : insertion des lignes valides, rejet des valeurs incorrectes et saut des doublons (dans le fichier ou déjà en base). Réponse `processed`, `created`, `ready`, `skipped`, `rejected`, `rows[{lineNumber,status,detail}]`.
- L'unicité PostgreSQL `(meter_id, interval_start_utc)` garantit l'idempotence. Si une importation concurrente provoque une violation d'unicité pendant l'enregistrement, toute la requête est annulée avec 409.
- Une ligne invalide est signalée `REJECTED` et n'empêche pas l'insertion des autres lignes valides. Les erreurs du format général du fichier (entête/encodage/taille) provoquent HTTP 400 et aucune écriture.
- Un second import du même fichier renverra `SKIPPED` pour les heures existantes.

## Test rapide sous PowerShell

```powershell
$base = 'http://localhost:8090/api/v1/meters'
$externalId = 'csv-test-' + [guid]::NewGuid().ToString('N').Substring(0,8)
$meter = Invoke-RestMethod -Uri $base -Method Post -ContentType 'application/json' -Body (@{ externalId=$externalId; displayName='CSV verification' } | ConvertTo-Json)
$csv = Join-Path $env:TEMP 'meter-hours-demo.csv'
@'
interval_start_utc,consumption_kwh,source_name
2026-12-20T10:00:00Z,0.800000,manual
2026-12-20T11:00:00Z,1.250000,manual
2026-12-20T11:30:00Z,0.500000,manual
'@ | Set-Content -LiteralPath $csv -Encoding UTF8
# curl.exe et non l'alias PowerShell curl
curl.exe -sS -F "file=@$csv" "$base/$($meter.id)/observations/import?dryRun=true"
curl.exe -sS -F "file=@$csv" "$base/$($meter.id)/observations/import?dryRun=false"
Invoke-RestMethod -Uri "$base/$($meter.id)/observations?page=0&size=10"
```

Résultat attendu : prévisualisation avec deux lignes READY et une REJECTED, puis import avec deux CREATED et une REJECTED, historique de deux observations. Ne jamais employer `docker compose down -v`.
