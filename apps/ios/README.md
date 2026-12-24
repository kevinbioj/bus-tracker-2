# Bus Tracker pour iOS

Prototype d'application native (SwiftUI, MapKit), branché sur l'API et le WebSocket de production. iOS 26.1 au minimum. Une seule dépendance : PostHog.

```sh
./build.sh                                # compile, installe et lance sur l'iPhone branché
./build.sh "bustracker://?network-id=1"   # même chose, en ouvrant un lien
```

Les liens reprennent les adresses du site : `?marker-id=`, `?line-id=`, `?network-id=`, `#lng,lat,zoom`, `data/networks/1`, `data/lines/8`, `data/vehicles/10056`. S'y ajoutent `?stop=` et `?nearby=1`.

Un dossier par domaine, modèles et écrans ensemble, avec ce que le domaine ajoute à `AppModel` : `Journeys/`, `Stops/`, `Fleet/` (réseaux, lignes, véhicules et leur historique), `Filter/`, `Search/`, `Settings/` (réglages et actualités), `Alerts/`. Autour :

- `App/` : `AppModel` porte la navigation et le filtre. `MapContent.swift` en déduit ce que le serveur doit envoyer et ce que la carte doit montrer : modifier l'état suffit, rien n'est à rafraîchir à la main.
- `Realtime/` : connexion, messages, et `LiveData`, dernier état reçu.
- `Catalog/` : référentiel des réseaux et des lignes, et favoris.
- `Map/` : `MapController` tient la carte hors de SwiftUI et confie les véhicules, les arrêts, la desserte, le tracé de la course et ceux des lignes à une couche chacun. Chaque couche déclare les dessins de ses marqueurs ; `MarkerImage` les garde en cache.
- `Shared/` : ce que plusieurs domaines partagent, sans dépendre d'aucun.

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

## Police et contrats

La police est Achemine, comme sur la version web : `Resources/Fonts/` contient les `.woff2` de `apps/client/src/fonts` convertis en TTF. Tout texte passe par `.font(.achemine(…))` (`Shared/Achemine.swift`) ; seuls les codes (mission, voiture, arrêt) restent en chasse fixe.

Les formats de `libraries/contracts` et la girouette (`girouette.tsx`) sont réécrits en Swift : un changement de contrat se répercute aussi dans `Realtime/`, `Shared/PathCodec.swift` et le modèle du domaine concerné.
