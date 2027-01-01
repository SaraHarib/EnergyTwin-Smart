# EnergyTwin mobile

Application Flutter pour Android et Windows avec authentification OpenID Connect (Keycloak + Authorization Code + PKCE `S256`), stockage sécurisé des jetons (`flutter_secure_storage`) et isolation locale du journal par utilisateur.

Depuis ce dossier, exécuter `flutter pub get`, puis :

- **Windows Desktop** :
  ```powershell
  flutter run -d windows --dart-define=GATEWAY_URL=http://localhost:8091 --dart-define=KEYCLOAK_URL=http://localhost:8085
  ```
  (omettre `GATEWAY_URL` si le Gateway tourne sur `8090`). La connexion ouvre le navigateur système avec redirection loopback `http://localhost:43823/callback`.
- **Émulateur Android** :
  ```powershell
  flutter run -d <identifiant-android> --dart-define=GATEWAY_URL=http://10.0.2.2:8091 --dart-define=KEYCLOAK_URL=http://10.0.2.2:8085
  ```
- **Téléphone Android physique (Galaxy A53 en USB avec ADB reverse)** :
  ```powershell
  adb -s <serial> reverse tcp:8091 tcp:8091
  adb -s <serial> reverse tcp:8085 tcp:8085
  flutter run -d <serial> --dart-define=GATEWAY_URL=http://localhost:8091 --dart-define=KEYCLOAK_URL=http://localhost:8085
  ```
  Grâce à `adb reverse`, le téléphone accède au Gateway (`http://localhost:8091`) et à Keycloak (`http://localhost:8085`) sans exposer les ports sur le réseau local, tout en conservant le même émetteur OIDC (`iss = http://localhost:8085/realms/energytwin`) que le web. La redirection Android utilise le schéma personnalisé `ma.energytwin.mobile://callback`.
- **Téléphone Android physique hors réseau local (4G / déploiement HTTPS)** :
  ```powershell
  flutter run -d <serial> --dart-define=GATEWAY_URL=https://<votre-gateway-https> --dart-define=KEYCLOAK_URL=https://<votre-keycloak-https>
  ```

La commande `flutter devices` liste les cibles connectées. Les requêtes HTTP en clair sous Android sont autorisées uniquement en mode `debug` pour les adresses locales (`localhost`, `10.0.2.2`, `127.0.0.1`).

### Authentification et séparation des données locales

- Au lancement, l’utilisateur se connecte via Keycloak (Authorization Code + PKCE `S256`). Les jetons (`access_token`, `refresh_token`, `id_token`) sont conservés dans le stockage sécurisé du système (`Android Keystore` / `Windows Credential Manager`).
- Le journal local des demandes en attente et de la dernière estimation est isolé dans un fichier propre à chaque couple `(GATEWAY_URL, sub)` (`estimate-u-<sha256>.json`).
- À la déconnexion ou au changement de compte, les minuteurs de suivi sont immédiatement arrêtés, les jetons locaux supprimés (et révoqués auprès de Keycloak si en ligne), et l’utilisateur suivant ne voit jamais le journal, les demandes en attente ou la dernière estimation du compte précédent.
- En cas d’expiration de session (`401` après échec de renouvellement), l’utilisateur est ramené à l’écran de connexion sans marquer définitivement une demande en attente comme `REFUSED`.
- Le flux asynchrone complet est préservé : `POST /api/v1/forecasts/requests`, clé `Idempotency-Key`, reprise hors ligne avec backoff exponentiel de 2 à 30 secondes et suivi par `request_id`.

Validation dans ce dossier : `flutter pub get`, `flutter analyze` et `flutter test`.

### Android security

- Release and profile builds require HTTPS.
- Local HTTP is restricted to debug builds.
- Android application backups are disabled.
- Local application files are excluded from backup and device transfer.
- Android release code optimization and obfuscation are enabled.
