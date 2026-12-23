# Bus Tracker pour iOS

Prototype d'application native (SwiftUI, MapKit), branché sur l'API et le WebSocket de production. iOS 26.1 au minimum, aucune dépendance.

```sh
./build.sh                                # compile, installe et lance sur l'iPhone branché
./build.sh "bustracker://?network-id=1"   # même chose, en ouvrant un lien
```

Les liens reprennent les adresses du site : `?marker-id=`, `?line-id=`, `?network-id=`, `#lng,lat,zoom`, `data/networks/1`, `data/lines/8`, `data/vehicles/10056`. S'y ajoutent `?stop=` et `?nearby=1`.

Un dossier par domaine, modèles et écrans ensemble : `Journeys/`, `Stops/`, `Fleet/` (réseaux, lignes, véhicules et leur historique), `Filter/`, `Search/`, `Settings/` (réglages et actualités), `Alerts/`. Autour :

- `App/` : `AppModel` porte la navigation et le filtre. `MapContent.swift` en déduit ce que le serveur doit envoyer et ce que la carte doit montrer : modifier l'état suffit, rien n'est à rafraîchir à la main.
- `Realtime/` : connexion, messages, et `LiveData`, dernier état reçu.
- `Catalog/` : référentiel des réseaux et des lignes.
- `Map/` : `MapController` tient la carte hors de SwiftUI et confie les véhicules, les arrêts et les tracés à une couche chacun.
- `Shared/` : ce que plusieurs domaines partagent.

Les formats de `libraries/contracts` et la girouette (`girouette.tsx`) sont réécrits en Swift : un changement de contrat se répercute aussi dans `Realtime/`, `Shared/PathCodec.swift` et le modèle du domaine concerné.
