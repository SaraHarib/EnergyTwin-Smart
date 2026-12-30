# EnergyTwin mobile

Application Flutter pour Android et Windows. Depuis ce dossier, exécuter `flutter pub get`, puis :

- Windows Desktop : `flutter run -d windows` (ou `flutter run -d windows --dart-define=GATEWAY_URL=http://localhost:8091` si le port `8090` est occupé localement).
- Émulateur Android : `flutter run -d <identifiant-android>` (utilise `http://10.0.2.2:8090` par défaut, ou ajouter `--dart-define=GATEWAY_URL=http://10.0.2.2:8091`).
- Téléphone Android physique (4G / réseau externe) : `flutter run -d <identifiant-android> --dart-define=GATEWAY_URL=https://<votre-gateway-https>`.

La commande `flutter devices` liste les cibles connectées. Les requêtes HTTP en clair sous Android sont autorisées uniquement pour les adresses locales de démonstration (`localhost`, `10.0.2.2`, `127.0.0.1`). Sur téléphone physique hors réseau local, utiliser un Gateway HTTPS sécurisé (ne jamais exposer PostgreSQL, RabbitMQ ou un Gateway HTTP local sur Internet).

Choisir un compteur depuis le tableau de bord (le nom et l’identifiant externe sont affichés pour distinguer les compteurs homonymes). Le tableau de bord présente la dernière consommation mesurée, la dernière estimation réussie et l’état de la demande en cours. « Estimer ma consommation » demande une estimation pour l’heure UTC courante. Les onglets Relevés, Historique et Alertes suivent le compteur sélectionné. Le suivi d’une demande reste attaché au compteur d’origine.

La demande en cours et la dernière estimation réussie sont conservées dans le dossier privé de l’application, par adresse de Gateway. Après une perte de connexion, les tentatives sont espacées de 2 à 30 secondes. Tant que l’identifiant est inconnu, l’application renvoie les mêmes octets JSON UTF-8 et la même clé `Idempotency-Key`. Une fois l’identifiant reçu, elle consulte la demande toutes les 3 secondes tant que celle-ci est en attente ou en cours. À la réouverture, le suivi reprend depuis le fichier local.

Validation dans ce dossier : `flutter pub get`, `flutter analyze` et `flutter test`.


### Android security

- Release and profile builds require HTTPS.
- Local HTTP is restricted to debug builds.
- Android application backups are disabled.
- Local application files are excluded from backup and device transfer.
- Android release code optimization and obfuscation are enabled.
