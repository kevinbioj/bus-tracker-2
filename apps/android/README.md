# Bus Tracker pour Android

Pendant de l'[app iOS](../ios) : mêmes écrans, même comportement, mais l'apparence d'Android ([Material 3](https://m3.material.io)). Prototype natif (Kotlin, Jetpack Compose, MapLibre), branché sur l'API et le WebSocket de production. Android 10 au minimum.

```sh
brew install openjdk@21                   # et le SDK Android, dans ~/Library/Android/sdk ou $ANDROID_HOME
./build.sh                                # compile, installe et lance sur l'appareil branché ou l'émulateur
./build.sh "bustracker://?network-id=1"   # même chose, en ouvrant un lien
./gradlew :app:testDebugUnitTest          # messages du protocole, tracés, styles de carte, règles d'affichage
```

Les liens sont ceux de l'app iOS : `?marker-id=`, `?line-id=`, `?network-id=`, `?stop=`, `?nearby=1`, `#lng,lat,zoom`, `data/networks/1`, `data/lines/8`, `data/vehicles/10056`.

## Distribuer

`./gradlew :app:assembleRelease` signe avec la clé décrite par `~/.android/bus-tracker/release.properties` (`storeFile`, `storePassword`, `keyAlias`), ou à défaut avec la clé de développement. Seul un APK signé avec la première est à distribuer, et `versionCode` doit augmenter à chaque diffusion. Cette clé est irremplaçable : sans elle, plus aucune mise à jour ne s'installe par-dessus l'app existante.

## Langues

Les mêmes que l'[app iOS](../ios/README.md#langues), avec les mêmes textes : `res/values` (français), `values-en` et `values-de`. À partir d'Android 13, la langue de l'app se choisit aussi dans les réglages du système.

`string()` et `plural()` (`support/Strings.kt`) se lisent partout, y compris hors de Compose : l'activité est recréée quand la langue change. Dates et nombres suivent `interfaceLocale`. `TranslationsTest` vérifie qu'aucun texte ne manque dans une langue.

## Mesure d'usage

`app/Analytics.kt` envoie à PostHog les événements décrits dans le [README iOS](../ios/README.md#mesure-dusage), sous les mêmes noms. La clé se place dans `local.properties`, hors du dépôt : `posthog.key=phc_…`. **Sans elle, l'app se compile mais ne mesure rien** ; en Debug non plus.

## Organisation

Un paquet par domaine, modèles, adresses de l'API et écrans ensemble, comme dans l'app iOS : `catalog/` (réseaux, lignes, notes de réseau et favoris), `journeys/`, `stops/`, `fleet/` (parc et historique), `alerts/`, `filter/`, `search/`, `settings/` (réglages, actualités et présentation du premier lancement). Autour :

- `support/` : ce qui n'affiche rien et ne sait rien des transports, ou presque. Requêtes (`API`), cache sur le disque (`DiskCache`), position de l'utilisateur (`LocationService`), dates (`Timestamp`), couleurs, textes, géométrie, et images dessinées hors de Compose pour la carte et les widgets (`Sketch`).
- `ui/` : le thème, et les composants de Material 3 tels que les écrans s'en servent. Seules la feuille de la carte, à trois hauteurs, et la pile d'écrans sont faites maison. Ne connaît rien des transports.
- `map/` : la carte, hors de Compose. Un fichier par couche (source, style, images, calcul) ; `MapCamera` est seule à la déplacer.
- `realtime/` : connexion, messages, et `LiveData`, dernier état reçu.
- `app/` : `AppModel` porte l'état et les actions qui touchent plusieurs domaines, `Navigator` sait où l'on est, `NearbySearch` accorde les départs à proximité et la carte. Un onglet empile des `TabRoute`, la feuille de la carte des `SheetRoute`. Les écrans lisent `AppModel`, qui n'en connaît aucun ; `RootView` est seul à tous les connaître.
- `BusTrackerApplication` crée une fois pour toutes ce que l'app et ses widgets partagent : réglages, référentiel et images.

Rien n'est à « rafraîchir ». Ce que la carte montre (`DisplayedContent`) et ce que le serveur envoie (`Subscriptions`) découlent de l'état observable et suivent ses changements. Un réglage qui touche la carte n'a donc qu'à être lu dans `DisplayedContent`.

## Widgets

Les deux de l'app iOS, « Prochains départs » et « Ligne à un arrêt », avec le même rendu, dans `widget/` :

- **Dessin** : Android refuse à un widget toute autre police que les siennes. `WidgetPainter` compose donc chaque rang en image (`WidgetDrawing.kt`, `WidgetPicture.kt`), en clair et en sombre, que `WidgetViews` pose dans une vue du système. Un changement de présentation sur iOS s'y reporte à la main.
- **Minutes** : `Widgets` programme une alarme par minute, qui ne réveille pas le téléphone. Android la retarde jusqu'à 75 % de son délai : `tickTrigger` la demande plus tôt pour que cette limite tombe sur la minute. En économie d'énergie, qui bloque ces alarmes, le widget affiche des heures et non des minutes.
- **Relevé** : toutes les 15 minutes, 30 sans départ, gardé dans `ResponseCache` pour redessiner sans réseau. Le bouton du widget passe par `WidgetRefreshJob` si le réseau lui est refusé.
- **Configuration** : `WidgetConfigurationActivity`, ouverte à l'ajout, puis par le crayon du lanceur à partir d'Android 12.
- **Aperçus du sélecteur** : générés par l'app à partir d'Android 15 (`publishPreviews`). Avant, ce sont les images `widget_*_preview.png`, à refaire si la présentation change.

## Ce qui diffère d'iOS

- **Fond de carte** : Plans n'existe pas sur Android. `MapStyle` reprend le style du site, lu dans `apps/client/public/map-styles`, avec les teintes de Plans.
- **Satellite et recherche de lieux** : services ouverts de l'IGN, sans clé. Les photos détaillées et les adresses s'arrêtent donc aux frontières françaises.
- **Apparence** : Material 3, et non une copie de l'app iOS. Un changement de présentation sur iOS se transpose avec le composant Android équivalent (barre de navigation, boutons flottants, `ModalBottomSheet`, menus…), sans reproduire celui d'Apple.
- **Couleurs** : `ui/Theme.kt` contient les rôles de Material (`scheme`), calculés à partir de la teinte de la marque et non du fond d'écran de l'appareil. `palette` n'y ajoute que l'état des horaires.
- **Pictogrammes** : ceux de Material, listés dans `ui/Symbols.kt`. Ceux des véhicules sont propres à l'app ; `support/Drawing.kt` contient ceux que la carte utilise aussi.

## Police

Achemine, comme la version web : `res/font/achemine_*.ttf` sont les `.woff2` de `apps/client/src/fonts` convertis en TTF, qu'Android exige. L'app iOS embarque les mêmes.

## Contrats réécrits à la main

Un changement dans `libraries/contracts` se répercute dans `realtime/` (`ServerMessage`, `ClientMessage`), dans le modèle du domaine concerné (`Journey.kt`, `VehicleMarker.kt`, `Stop.kt`…) et, pour les tracés, dans `journeys/JourneyPath.kt` et `journeys/PathCodec.kt`. Une valeur d'énumération inconnue retombe sur la valeur par défaut du champ : ces champs doivent donc en avoir une. La girouette (`girouette.tsx`) est réécrite dans `journeys/GirouetteView.kt` ; ses polices viennent de `apps/client/src/fonts/girouette`.

Les limites d'une réponse de `stops/…/departures` (`DEPARTURES_HORIZON_MS` et `DEPARTURES_LIMIT` dans `apps/server/src/core/services/stop-board-service.ts`) sont recopiées dans `widget/Board.kt`.

Sont aussi réécrits, d'après le site : `line-paths-bundle.ts` dans `map/LineBundle.kt`, `stop-icon.ts` et `line-badges.ts` dans `map/StopsLayer.kt`, `vehicle-girouette.tsx` dans `journeys/Girouette.kt`, `embeds.ts` dans `catalog/RichText.kt`. D'après `libraries/contracts` : `getCallOnDemand` et `getVehicleJourneyPositionType` dans `journeys/Journey.kt`.
