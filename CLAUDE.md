# Bus Tracker

Suivi en temps réel des véhicules de transport en commun (surtout en France) à partir de données ouvertes : <https://bus-tracker.fr>.

## Architecture

```
flux GTFS / GTFS-RT / API ──> providers (Rust) ──Redis──> serveur (Bun, Hono) ──WebSocket + REST──> client (React)
                                                              └── PostgreSQL (référentiel + historique)
```

- `providers/gtfs` : provider principal, une configuration par ville ou région. `flowly`, `hawk`, `idelis`, `rtm` : petits providers pour des API propriétaires.
- `apps/server` : un worker (`vehicle-handling/`) valide les courses reçues, importe réseaux, lignes et véhicules en base et enregistre l'activité. Le thread principal garde les courses **en mémoire** (`core/store/journey-store.ts`) et sert l'API, le WebSocket (`controllers/realtime.ts`), le MCP (`mcp/`) et le sitemap.
- `apps/client` : React 19 + React Compiler, TanStack Router (routes par fichiers) et Query, MapLibre, Tailwind 4, Base UI, PWA. Alias `~` = `src`.
- `libraries/contracts` : schémas partagés, canaux et clés Redis, grammaire des références. **Les providers Rust réimplémentent ces formats à la main** : tout changement de contrat se répercute dans chaque provider concerné (`util/refs.rs` ou `refs.rs`, `journeys/published.rs`…).

Redis sert de pub/sub (`journeys`, `journeys:withdrawn`, `data-sources`), de stockage à expiration (tracés, stations, info trafic) et de RPC serveur → provider (`stop-departures:*`, `journey-calls:*`). Stations, tracés et alertes ne sont jamais en base.

## Vocabulaire

| Terme                      | Dans le code                                           | Sens                                                                                                                                      |
| -------------------------- | ------------------------------------------------------ | ----------------------------------------------------------------------------------------------------------------------------------------- |
| Réseau                     | `network`, `networkRef` (`ASTUCE`, `TCL`, `NAOLIB`)    | Réseau de transport affiché. Créé en base dès sa première course                                                                          |
| Exploitant / opérateur     | `operator`, `operatorRef`                              | Entreprise au sein d'un réseau (à Rouen : `TCAR`, `TAE`, `TNI`)                                                                           |
| Provider                   | `providers/*`, `providerId`                            | Processus qui collecte et publie                                                                                                          |
| Configuration              | `providers/gtfs/src/config/*.rs`                       | Ensemble de sources lancé par un même processus                                                                                           |
| Source                     | `SourceOptions`, `sourceId`                            | Un GTFS et ses flux temps réel. Une source peut alimenter plusieurs réseaux, et inversement                                               |
| Ligne                      | `line` (GTFS : `route`)                                | Une ligne peut porter plusieurs `references`                                                                                              |
| Course                     | `VehicleJourney`, `Journey` (GTFS : `trip` à une date) | Objet publié, représenté par un marqueur                                                                                                  |
| Course ajoutée             | `isAdded`                                              | Course absente du GTFS théorique, connue par le seul temps réel                                                                           |
| Desserte / passage         | `call`                                                 | Passage d'une course à un arrêt : `aimedTime` théorique, `expectedTime` temps réel                                                        |
| Station / quai             | `StopArea` / `StopPoint`                               | Regroupement d'arrêts / arrêt physique                                                                                                    |
| Tableau                    | `stop-board`, `stop-departures`                        | Prochains départs ou arrivées d'une station                                                                                               |
| Tracé                      | `path`, `shape`                                        | `RoutePath` (course), `LinePath` (ligne), `CancelledPath` (portion abandonnée par une déviation)                                          |
| Position                   | `GPS`, `ESTIMATED`, `SCHEDULED`                        | Relevée / déduite du temps réel / déduite du théorique. Providers : seulement `GPS` ou `COMPUTED`                                         |
| Voiture, roulement         | `voitureNumber`, `block`                               | Service d'un véhicule sur la journée (`06-12`). **Ce n'est pas le numéro de parc**                                                        |
| Numéro de parc             | `vehicle.number`, `vehicleRef`                         | Identité physique du véhicule                                                                                                             |
| Code mission               | `missionCode`                                          | Affiché à la place du numéro de véhicule (Transilien)                                                                                     |
| Girouette                  | `girouette`                                            | Afficheur de destination du véhicule, reproduit dans la fiche (bitmaps, polices dédiées)                                                  |
| Activité                   | `line_activity`, `journey_activity`                    | Historique : quel véhicule a roulé sur quelle ligne ou course. Selon `activityLevel` du réseau : `LINE`, `JOURNEY`, `JOURNEY_CALLS`       |
| Tarifs                     | `JourneyFares`, `fares`                                | Prix du ticket à l'unité d'une course, par zones de montée et de descente, tirés du GTFS (Fares V2, sinon V1) et joints à `journey-calls` |
| Info trafic                | `ServiceAlert`                                         | Alertes GTFS-RT                                                                                                                           |
| Équipement                 | `StopEquipment`, `equipments`                          | Ascenseur, escalator ou tapis roulant d'une station et son état, lus par le provider dans une API propre au producteur (SNCF, IDFM)       |
| État des sources           | `health` (`staticFeed`, `realtimeFeeds[]`)             | Santé de chaque flux, publiée par le provider GTFS ; le serveur en déduit `OK`, `DEGRADED` ou `DOWN` par source et par réseau             |
| Éditeur                    | `editor` (`ADMIN`, `EDITOR`)                           | Contributeur connecté par jeton, limité à ses `manageableNetworks`                                                                        |
| Signalement                | `vehicle_report`                                       | Retour visiteur sur la climatisation, appliqué dès 2 avis concordants                                                                     |
| Actualité / note de réseau | `announcement` / `network_note`                        | Message global / explication propre à un réseau                                                                                           |
| TU, VP                     | `TripUpdate`, `VehiclePosition`                        | Entités GTFS-RT : horaires / positions                                                                                                    |

Références : `RESEAU:Line:id`, `RESEAU:StopPoint:id`, `RESEAU:StopArea:id`, `RESEAU:ServiceJourney:id`, `RESEAU:EXPLOITANT:Vehicle:numéro`. Un `:` dans une valeur devient `x` (`IDFM:1051` → `IDFMx1051`).

## Provider GTFS

« Ajouter un réseau » consiste presque toujours à ajouter une source dans `config/<région>.rs`, **y compris dans le `vec!` final de la `Configuration`**. Partir des fabriques de `config/shared.rs` (`source`, `cityway`, `opendatasoft`, `zenbus`, `pysae`) et de `config/feeds.rs` (transport.data.gouv.fr, flux `gtfs.bus-tracker.fr`).

- `mode` :
  - `All` : publie tout, courses ajoutées comprises.
  - `NoTu` : une course avec du temps réel n'est publiée que si un véhicule la suit ; les TU ne servent qu'à enrichir les horaires. Pas de courses ajoutées.
  - `VpOnly` : uniquement les véhicules localisés.
- `exclude_scheduled` : écarte les courses purement théoriques (`Always`, `Never` ou `When` selon la ligne).
- `stale_check` : façon de détecter un nouveau GTFS (en-têtes HTTP par défaut).
- Crochets `get_*` et `map_*` : corrigent réseau, exploitant, numéro de véhicule, destination et identifiants propres au producteur. Dans un `map_*` temps réel ou `is_valid_journey`, renvoyer `None` / `false` écarte l'élément.
- Zenbus identifie des **tablettes**, pas des véhicules : la table tablette → numéro de parc (ex. `nantes.rs`) se complète à la main.
- L'argument de lancement (`region-hdf`) diffère de l'`id` de la configuration (`hdf`), qui est le `providerId` publié. Liste : `CONFIGURATIONS` dans `config/mod.rs`.

## Commandes

```sh
docker compose up -d                       # PostgreSQL et Redis
pnpm --filter "./libraries/*" build        # les trois bibliothèques, avant le serveur et après tout changement de contrat
pnpm dev:server                            # port 8080, exige REPORT_HASH_SECRET ; applique les migrations
pnpm dev:client                            # port 3000 ; dev:client:prod utilise l'API de production
pnpm dev:gtfs region-hdf                   # sans argument valide, liste les configurations

pnpm check                                 # Biome (check:fix pour corriger)
pnpm -C apps/server test
cargo test --manifest-path providers/gtfs/Cargo.toml
cargo fmt --manifest-path providers/gtfs/Cargo.toml
pnpm -C apps/server migrations:generate    # après modification de schema.ts
```

La CI ne lance que Biome et SonarQube : ni tests, ni `cargo fmt`. Les exécuter localement.

## À savoir

- Un push sur `main` construit les images touchées ; s'il touche `apps/`, `libraries/`, `docker/`, `scripts/`, `package.json`, `pnpm-lock.yaml`, `pnpm-workspace.yaml`, `.dockerignore` ou `.github/workflows/deployment.yaml`, il **déploie en production**. **Les providers, eux, ne sont pas déployés par la CI** : Kevin le fait à la main sur le serveur (dépôt cloné, binaires compilés sur place, lancés par des services systemd). Une modification de provider ou de configuration n'est donc en production qu'après cette étape, et un changement de contrat doit rester compatible avec les providers encore en service.
- L'import des réseaux, lignes et véhicules et l'enregistrement de l'activité passent par des **fonctions SQL** définies dans `apps/server/drizzle/*.sql` : les modifier demande une nouvelle migration écrite à la main. La dernière migration qui redéfinit une fonction fait foi.
- `journey_activity` est partitionnée par mois, ce que `schema.ts` ne montre pas.
- Un réseau créé automatiquement a sa référence pour nom et `hasVehiclesFeature` à faux (pas de parc ni d'historique). Aucune route de l'API ne modifie nom, couleurs, région ou `activityLevel` : Kevin les renseigne à la main en base. Après l'ajout d'un réseau, rappeler cette étape.
- Activités en direct de l'app iOS : poussées par le serveur via APNs (`core/services/live-activity-service.ts`), seulement si `APNS_KEY`, `APNS_KEY_ID` et `APNS_TEAM_ID` sont renseignées. Leur état JSON est décodé par l'app : voir `apps/ios/README.md`.
- Fonctionnalités sous drapeau PostHog : `air-conditioning`, `journey-activities`. Sans clé PostHog, le client les active toutes et le serveur aucune.
- Textes de l'interface : `apps/client/messages/{fr,en,de}.json` (Paraglide), à compléter dans les trois langues. Le serveur les utilise aussi. Les apps mobiles ont les leurs, dans les trois langues également : `apps/ios/BusTracker/Resources/Localizable.xcstrings` et `apps/android/app/src/main/res/values{,-en,-de}/strings.xml`.
- Ne pas éditer les fichiers générés : `src/paraglide/`, `routeTree.gen.ts`.
- Dates : `Temporal` côté serveur, `dayjs` côté client, `jiff` en Rust.

## Conventions

- Code et commits en anglais, commentaires en français, réservés au « pourquoi ».
- Commits : `gtfs({config}): …` pour une configuration, avec son `id` (`gtfs(hdf): add Laon`) ; les formes `region-hdf(tohm): …` de l'historique sont abandonnées. `gtfs: …` pour le moteur, phrase courte sans préfixe pour l'application.
