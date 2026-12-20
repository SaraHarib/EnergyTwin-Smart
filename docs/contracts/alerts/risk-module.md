# Module scientifique risque et décision

Ce contrat décrit les fonctions Python isolées de `ai-inference/app/risk/`. Leur import ne charge aucun modèle. Le service FastAPI et Threshold ne les appellent pas encore.

## Origine et paramètres

- Le notebook V5 reprend `5DEFG/alerts.py` pour le cutoff fixe et journalier, `5H/streams.py` pour l'ordre des six scores et le code de calibration PA-ACP V4 repris dans le rejeu V5.
- Le pic physique est `observed_kwh >= tau90` ou `tau95`. `fit_train_thresholds` calcule ces seuils par quantile linéaire sur `observed[:train_end]` seulement.
- Le coût simulé principal utilise `(FP + 5 × FN) / N` avec `N` heures effectivement observées. `precision` est indéfinie quand aucune alerte n'est émise.
- PA-ACP utilise `alpha=0.10`, `gamma=0.01`, un support de groupe minimum de 100 et une banque commune de 720 résidus maximum. Le groupe est défini par `prediction >= quantile_C1_0.80`. Le rayon emploie le rang `ceil((n+1)(1-alpha))`.
- La politique journalière utilise une fenêtre de 720 heures et recalcule son cutoff à minuit UTC sur les couples dont le feedback est arrivé. Un jour sans pic observé conserve le cutoff précédent. Le binaire démarre à `0.5`, les scores énergétiques centrés à `0`. Le cutoff fixe peut être `None`, qui signifie aucune alerte.

## Interfaces et état

`initialize_from_c1(meter_id, model_id, model_version, policy_version, point, observed)` exige des couples C1 déjà observés. `PaAcpState.emit(forecast_id, target_hour, point_kwh, meter_id, model_id, model_version, policy_version)` retourne `IntervalEmission` avec bornes fixes, globales et PA, groupe et indicateur de fallback. `PaAcpState.receive(forecast_id, observed_kwh, available_hour, meter_id, model_id, model_version, policy_version)` accepte une observation au plus tôt à `target_hour + 1`. L'état se sérialise par `snapshot()` et se recharge par `restore()`.

`DailyPolicy.emit(forecast_id, target_hour, score, meter, model, version, policy)` retourne une décision immuable. `DailyPolicy.receive(target_hour, score, actual_kwh, available_hour)` fournit un couple observé pour les minuits ultérieurs. Les heures sont des indices entiers d'une **grille horaire UTC identique** pour émission, cible et disponibilité. L'appelant doit établir cette grille à partir des timestamps UTC, vérifier la provenance du feedback et enregistrer l'état et la décision dans une transaction durable. Les mises à jour concurrentes d'un même état doivent être sérialisées. Le rejeu d'un `forecast_id` retourne l'émission initiale.

`activate_binary_daily` exige un modèle `model.txt` V5 binaire, les empreintes de modèle, schéma et prétraitement, la version de politique, le nombre de caractéristiques et LightGBM 4.6.0. Elle refuse les fichiers absents ou invalides. Les anciens `LightGBM.joblib` de régression UCI ne satisfont pas cette précondition. Le module ne fabrique ni poids ni probabilité.

## Raccordement restant

Houda doit valider le modèle binaire, son manifeste, le prétraitement causal et des vecteurs de référence avant d'exposer son score dans Forecast. Threshold doit recevoir l'identifiant du modèle, la version, l'heure d'émission, la cible UTC, le score et la version de politique. Les résidus et labels ne sont reçus qu'après l'observation Meter correspondante. Une couche de stockage devra garantir l'atomicité du feedback, la reprise d'état et l'unicité des décisions. Les expériences historiques du notebook et de l'article ne constituent pas des politiques actives de l'application.

Les tests `python -m pytest -q tests/test_risk_science.py` n'utilisent que des fixtures synthétiques.
