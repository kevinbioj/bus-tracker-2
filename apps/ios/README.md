# Bus Tracker pour iOS

Prototype d'application native (SwiftUI, MapKit), branché sur l'API et le WebSocket de production. iOS 26.1 au minimum. Une seule dépendance : PostHog.

Elle tourne aussi sur les Mac à puce Apple, dans une fenêtre redimensionnable (« Designed for iPad »). C'est la raison de `TARGETED_DEVICE_FAMILY = 1,2` : macOS fige la fenêtre d'une app réservée à l'iPhone. À partir de 740 points de large, la fiche s'ancre à gauche de la carte (`AppModel.isDocked`) au lieu de s'ouvrir en feuille. Toute feuille passe par `appSheet` (`App/AppSheet.swift`), qui règle ce que macOS y fait de travers.

L'iPhone Duo passe d'une disposition à l'autre selon qu'il est fermé ou ouvert en paysage. Le système y range l'heure et la barre d'onglets sur le côté droit (`hasVerticalBar`) : la zone sûre n'est donc pas la même à gauche et à droite, et une marge doit s'y ajouter, jamais la remplacer.

```sh
./build.sh                                # compile, installe et lance sur l'iPhone branché
./build.sh "bustracker://?network-id=1"   # même chose, en ouvrant un lien
```

Les liens reprennent les adresses du site : `?marker-id=`, `?line-id=`, `?network-id=`, `#lng,lat,zoom`, `data/networks/1`, `data/lines/8`, `data/vehicles/10056`. S'y ajoutent `?stop=` et `?nearby=1`.

Un dossier par domaine, modèles et écrans ensemble, avec ce que le domaine ajoute à `AppModel` : `Journeys/`, `Stops/`, `Fleet/` (réseaux, lignes, véhicules et leur historique), `Filter/`, `Search/`, `Settings/` (réglages, actualités et présentation du premier lancement), `Alerts/`. Autour :

- `App/` : `AppModel` porte la navigation et le filtre. Ce qui en découle passe par `AppModel.keep`, qui réagit à chaque changement : modifier l'état suffit, rien n'est à rafraîchir à la main. `MapContent.swift` en déduit ce que le serveur doit envoyer et ce que la carte doit montrer ; `JourneySchedule.swift` l'horaire théorique à charger, `FollowActivity.swift` l'activité en direct et `WidgetUpdate.swift` les réglages des widgets.
- `Realtime/` : connexion, messages, et `LiveData`, dernier état reçu.
- `Catalog/` : référentiel des réseaux et des lignes, notes de réseau et favoris.
- `Map/` : `MapController` tient la carte hors de SwiftUI et confie les véhicules, les arrêts, la desserte, le tracé de la course et ceux des lignes à une couche chacun. Chaque couche déclare les dessins de ses marqueurs ; `Shared/MarkerImage.swift`, dont les widgets se servent aussi, les garde en cache.
- `Shared/` : ce que plusieurs domaines partagent, sans dépendre d'aucun.

## Apple Watch

`BusTrackerWatch/` est l'app de la montre : les prochains passages à proximité (`/stops/nearby`) et, en touchant un départ, sa desserte à partir de l'arrêt (`/vehicle-journeys/:id`). Celle d'un départ que personne ne suit vient de l'horaire théorique (`/stops/:ref/journey-calls`) : elle avance à l'horloge, décalée du retard annoncé à l'arrêt. watchOS 26.1 au minimum. Elle est embarquée dans l'app iOS mais fonctionne sans l'iPhone, avec sa propre autorisation de localisation.

- watchOS réserve les WebSockets à quelques usages : la montre interroge l'API REST toutes les 15 secondes, ou dès 100 mètres parcourus, et seulement tant que l'app est active.
- Les fichiers de `BusTracker/` dont elle se sert sont cochés dans la cible `BusTrackerWatch` : ils ne doivent dépendre ni d'`AppModel`, ni de WebKit, ni de ce qu'UIKit n'a pas sur watchOS.
- Les pictogrammes de ligne sont des SVG, que seul WebKit convertit : la montre affiche le numéro sur la couleur de la ligne.
- Les réglages de l'iPhone ne lui sont pas transmis, et elle n'envoie rien à PostHog.

`Config/BusTrackerWatch.xcconfig` reprend équipe et version de l'app iOS. Le simulateur demande le runtime watchOS (`xcodebuild -downloadPlatform watchOS`).

## Widgets

`BusTrackerWidget/` est l'extension WidgetKit, pour l'écran d'accueil seulement :

- « Prochains départs » : ceux d'une station, dans l'ordre de passage. On peut n'en garder que certaines lignes, chacune dans une direction.
- « Ligne à un arrêt » : les deux prochains passages d'une ligne vers chacune de ses destinations. Celles d'une même direction se suivent.

Tout se choisit en modifiant le widget. Le toucher ouvre la station dans l'app (`?stop=`, `Shared/AppLink.swift`).

- Une direction réunit les départs d'une ligne de même sens (`direction`, tiré du GTFS), le 0 avant le 1, puis les destinations par ordre alphabétique. Là où ce sens manque ou vaut partout 0, le quai le remplace (`DirectionGroups.swift`). Les directions proposées sont relevées sur les départs des deux prochaines heures. Une ligne qui n'en a pas est proposée pour toutes ses directions. Les destinations qui ne diffèrent que par la lettre d'un quai n'en font qu'une (« Boulingrin A » et « Boulingrin B », `Terminus.swift`).
- Les arrêts proposés, favoris ou trouvés par leur nom, vont du plus proche au plus lointain, avec leur distance (`NSWidgetWantsLocation`). iOS demande une autorisation propre aux widgets, en plus de celle de l'app. Sans elle, les favoris suivent l'ordre alphabétique et la recherche celui de l'API. La recherche écarte les arrêts sans ligne connue. Leurs lignes figurent en texte : iOS n'accepte qu'une image par élément, et coupe leur description à deux rangées.
- Une extension ne reste pas en vie : le widget reçoit d'avance une vue par minute, pour une heure. Il demande de nouveaux départs toutes les 15 minutes, quand iOS le veut bien, ou tout de suite par son bouton et quand on quitte l'app. L'âge du relevé figure à côté du bouton, sauf en petit. Passé une minute, le bouton se colore.
- Sans réseau, il garde les derniers départs reçus (`API.fetchOrRecall`). L'app tient à jour de la même façon les arrêts et réseaux que ses réglages proposent (`Stops/WidgetSuggestions.swift`). Passé 15 minutes, plus aucune heure n'y est dite en temps réel.
- iOS arrête une extension de widget au-delà d'une trentaine de Mo : attention à ce que chaque vue compose, il y en a soixante.
- L'app et ses widgets ne partagent que le groupe `group.fr.kevinbioj.bustracker` (`Shared/AppGroup.swift`) : favoris, pays et format des horaires (`WidgetSettings`), et pictogrammes de ligne (`SharedImages`). Une extension n'a pas droit à WebKit pour convertir les SVG : elle note ceux qui lui manquent, l'app les convertit à sa prochaine ouverture, avec ceux des arrêts favoris. D'ici là, le numéro s'affiche sur la couleur de la ligne.
- Les fichiers de `BusTracker/` dont elle se sert sont cochés dans la cible `BusTrackerWidget`, aux mêmes conditions que pour la montre.

## Activité en direct

Suivre un véhicule affiche son activité sur l'écran verrouillé et dans l'île dynamique : ligne, destination, numéro de parc, numéro de voiture, retard, heure du relevé, et un thermomètre des trois prochains arrêts et du terminus, avec le nombre d'arrêts sautés entre les deux. Quand il reste moins de trois arrêts, les derniers desservis le complètent, à l'heure de leur passage, ou à l'heure théorique si la course n'a pas de temps réel. L'une ne va pas sans l'autre : arrêter le suivi ou fermer la fiche la retire, et l'app relancée reprend le suivi de l'activité encore affichée.

- `BusTrackerWidget/` la dessine (`FollowActivityWidget.swift`, `Thermometer.swift`, `FollowTimes.swift` pour les heures et les décomptes). iOS coupe ce qui dépasse 160 points de haut. L'activité est toujours en blanc sur noir : l'écran verrouillé peut la poser sur une carte noire en mode clair, où `Color.primary` serait invisible.
- Les heures aux arrêts suivent le réglage « Format des horaires », celle du relevé « Heure de relevé », et les numéros de parc et de voiture n'apparaissent que si « Numéro de véhicule » et « Numéro de voiture » sont activés. Un train montre toujours le sien, qui est un numéro de train et non de parc, à défaut son code mission : l'app recopie ces réglages dans `WidgetSettings` dès qu'ils changent. iOS ne fait avancer seul que les décomptes et l'âge du relevé : le repère du véhicule, lui, ne bouge sur le tracé qu'à chaque mise à jour. L'île dynamique, trop étroite, se passe du numéro de voiture. Au-delà d'une heure, un décompte reste en minutes (« 65 min »). `.textVariant(.sizeDependent)` abrège « 12 minutes » en « 12 min » ; un décompte prend toute la largeur offerte, qu'un texte invisible lui réserve. `fixedSize` viderait l'activité entière.
- `Journeys/FollowActivity.swift` la met à jour tant que l'app est ouverte. iOS suspend ensuite l'app : c'est le serveur qui prend le relais par APNs (`live-activity-service.ts`), avec le jeton que l'app lui confie (`POST /live-activities`).
- `FollowAttributes.ContentState` et `live-activity-state.ts` écrivent le même JSON selon les mêmes règles : **les modifier ensemble**, en gardant les champs que lisent les versions déjà installées.
- À quai, l'heure du premier arrêt est celle du départ, rappelée dans l'en-tête, toutes deux selon « Format des horaires ». Un départ à moins d'une minute y devient « imminent », ce que seule une mise à jour peut écrire (`isImminent`). Le véhicule reste à quai, même passé cette heure, tant que les données ne sont pas passées à l'arrêt suivant. Faute de place, l'heure de départ s'efface de l'en-tête. Le retard ne figure qu'en petit, à droite de l'heure du premier arrêt.
- iOS anime une mise à jour en comparant les vues d'avant et d'après : chaque arrêt garde donc son identité, et le tracé est d'un seul tenant. Une vue créée ou retirée par une condition se fondrait au lieu de glisser.
- Sans nouvelles depuis 5 minutes, l'activité se dit interrompue et remplace ses décomptes par des heures.

Le serveur a besoin d'une clé APNs du compte développeur (« Sandbox & Production ») : `APNS_KEY` (le fichier `.p8` en base64, `base64 -i AuthKey_XXX.p8`), `APNS_KEY_ID` et `APNS_TEAM_ID`. **Sans elle, l'activité se fige dès que l'app passe en arrière-plan.**

## Mesure d'usage

`App/Analytics.swift` envoie à PostHog, dans le projet du site :

| Événement                | Quand                                                                                  | Propriétés                                                                                                                      |
| ------------------------ | -------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------- |
| `Application Opened`     | lancement (`from_background` faux) ou retour au premier plan (vrai), relevé par le SDK |                                                                                                                                 |
| `map_filtered`           | filtre par réseau ou par ligne                                                         | `filter_type` (`network`, `line`), `network_id`, `network_name`, `line_ids`, `line_numbers`                                     |
| `stop_departures_opened` | ouverture des prochains passages                                                       | `stop_ref`, `stop_name`, `platform_code`, `network_ids`                                                                         |
| `vehicle_followed`       | bouton « Suivre »                                                                      | `vehicle_number` et `vehicle_id` si le véhicule est connu, `journey_id`, `network_id`, `network_name`, `line_id`, `line_number` |

Tous portent `app_platform` (`ios` ou `android`), que le site ne renseigne pas ; le profil PostHog de l'utilisateur aussi. Les deux apps doivent garder les mêmes noms.

La clé se place dans `Config/PostHog.xcconfig`, hors du dépôt. **Sans ce fichier, l'app se compile mais ne mesure rien** ; en Debug non plus.

```
POSTHOG_KEY[config=Release] = phc_…
```

## Langues

Français, anglais et allemand, selon les réglages d'iOS, où l'on peut aussi choisir une langue pour l'app seule. Toute autre langue donne le français.

- `Resources/Localizable.xcstrings` sert à l'app, à la montre et aux widgets. La clé est le texte français : le modifier dans le code perd ses traductions tant que le catalogue ne suit pas.
- Un texte passé à SwiftUI est traduit de lui-même ; ailleurs, `String(localized:)`. Une phrase s'écrit entière, paramètres compris : l'ordre des mots change d'une langue à l'autre.
- Le vocabulaire est celui du site (`apps/client/messages`), et doit rester le même dans l'app Android.
- Dates et noms de pays suivent `Locale.interface`, et non la région de l'appareil.

## Police et contrats

La police est Achemine, comme sur la version web : `Resources/Fonts/` contient les `.woff2` de `apps/client/src/fonts` convertis en TTF. Tout texte passe par `.font(.achemine(…))` (`Shared/Achemine.swift`), et ce que SwiftUI laisse à UIKit par `App/SystemFonts.swift` ; seuls les codes de mission et de voiture restent en chasse fixe.

Les formats de `libraries/contracts` et la girouette (`girouette.tsx`) sont réécrits en Swift : un changement de contrat se répercute aussi dans `Realtime/`, `Shared/PathCodec.swift` et le modèle du domaine concerné.
