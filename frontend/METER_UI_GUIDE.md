# EnergyTwin Smart — Interface Meter (Phase 6)

## Routes

- `GET /meters` : espace de travail frontend, compteur + historique + graphique horaire + import CSV.
- `/api/meters/[...path]` : proxy Next.js limité au Meter Service via API Gateway ; aucun accès direct du navigateur à la base PostgreSQL, ni contournement CORS.

## Dépendances / configuration

Aucune dépendance npm ajoutée : React 19 / Next.js 16 / TypeScript et graphique SVG natif.
Le serveur Next.js utilise `http://api-gateway:8080` en mode production dans Docker Compose, et `http://127.0.0.1:8090` en mode `next dev` local. Pour un environnement différent, définir `METER_GATEWAY_URL` *dans l'environnement serveur Next.js*.

## Test (Windows)

```powershell
cd C:\EnergyTwinMicro\EnergyTwin-Smart\frontend
npm ci
npm run build
cd ..
docker compose --env-file .env up -d --build frontend
Invoke-WebRequest -UseBasicParsing http://localhost:3000/meters
Invoke-RestMethod http://localhost:3000/api/meters?page=0`&size=10
```

NB : en PowerShell, préférer `"http://localhost:3000/api/meters?page=0&size=10"` entre guillemets pour `&` dans l'URL.

Ouvrir `http://localhost:3000/meters`, créer un compteur, choisir un CSV au format documenté dans `meter-service/CSV_IMPORT_GUIDE.md`, vérifier preview sans écriture, confirmer, observer le graphique. La prévisualisation est obligatoire dans l'interface avant confirmation ; le backend conserve son mode `dryRun=true` par défaut.

## Limites

- Affiche 48 observations par page : le graphique représente uniquement les points de la page, non l'intégralité de l'historique ; pas d'interpolation des heures absentes.
- Le Meter Service ne dispose pas encore d'authentification et d'autorisation. Réserver l'interface au développement local protégé jusqu'à ajout d'un contrôle d'accès.
- Ne pas modifier `frontend/app/layout.tsx`, `frontend/app/page.tsx`, `compose.yml`, `Jenkinsfile`, `api-gateway/**` ou les zones attribuées à Houda et Othmane.
- Ne jamais commiter `infrastructure/webhook/` ni supprimer les volumes Docker.
