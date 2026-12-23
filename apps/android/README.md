# Bus Tracker pour Android

Pendant de l'[app iOS](../ios) : même apparence, mêmes écrans, même comportement. Prototype natif (Kotlin, Jetpack Compose, MapLibre), branché sur l'API et le WebSocket de production. Android 12 au minimum.

```sh
brew install openjdk@21                   # et le SDK Android, dans ~/Library/Android/sdk ou $ANDROID_HOME
./build.sh                                # compile, installe et lance sur l'appareil branché ou l'émulateur
./build.sh "bustracker://?network-id=1"   # même chose, en ouvrant un lien
./gradlew :app:testDebugUnitTest          # messages du protocole, tracés, styles de carte, règles d'affichage
```

Les liens sont ceux de l'app iOS : `?marker-id=`, `?line-id=`, `?network-id=`, `?stop=`, `?nearby=1`, `#lng,lat,zoom`, `data/networks/1`, `data/lines/8`, `data/vehicles/10056`.

## Organisation

Chaque paquet ne dépend que de ceux qui le précèdent.

- `support/` : dates, textes, couleurs, géométrie.
- `data/` : contrats de l'API, requêtes, connexion temps réel, réglages, position.
- `map/` : la carte, hors de Compose. Un fichier par couche (source, style, images, calcul) ; `MapCamera` est seule à la déplacer.
- `ui/` : ce que SwiftUI fournit sur iOS et qu'il a fallu refaire (surfaces vitrées, feuille à trois hauteurs, piles d'écrans, listes groupées). Ne connaît rien des transports.
- `app/` : l'état. `Navigator` sait où l'on est, `LiveData` garde ce que le temps réel apporte, `AppModel` réunit le tout et porte les actions.
- `views/` : les écrans, aux noms de ceux d'`apps/ios/BusTracker/Views`, et ce qu'ils partagent (`Components`, `Rows`, `TabBar`, `Environment`).

Rien n'est à « rafraîchir ». La carte lit `MapContent` et les abonnements lisent `Subscriptions` : tous deux découlent de l'état observable et suivent ses changements. Un réglage qui touche la carte n'a donc qu'à être lu dans `DisplayedContent`.

## Ce qui diffère d'iOS

- **Fond de carte** : Plans n'existe pas sur Android. `MapStyle` reprend le style du site, lu dans `apps/client/public/map-styles`, avec les teintes de Plans.
- **Satellite et recherche de lieux** : services ouverts de l'IGN, sans clé. Les photos détaillées et les adresses s'arrêtent donc aux frontières françaises.
- **Pictogrammes et police** : ceux d'Apple sont réservés à ses plateformes ; Material et la police du système les remplacent.

## Contrats réécrits à la main

Un changement dans `libraries/contracts` se répercute dans `data/Models.kt`, `data/Realtime.kt` (messages du serveur), `app/Subscriptions.kt` (messages du client), `data/Paths.kt` et `support/PathCodec.kt` (tracés). La girouette (`girouette.tsx`) l'est aussi, dans `views/GirouetteView.kt` ; ses polices viennent de `apps/client/src/fonts/girouette`.
