package fr.kevinbioj.bustracker.app

import fr.kevinbioj.bustracker.filter.MapFilter
import fr.kevinbioj.bustracker.journeys.PositionKind
import fr.kevinbioj.bustracker.journeys.restriction
import fr.kevinbioj.bustracker.map.StopDetail
import fr.kevinbioj.bustracker.realtime.ClientMessage
import fr.kevinbioj.bustracker.realtime.Subscription
import fr.kevinbioj.bustracker.support.Bounds

/** Un peu plus large que l'écran, pour que tout soit déjà là quand la carte glisse. */
private const val MARGIN = 0.1

fun AppModel.subscriptions(): List<Subscription<*>> = listOf(
	Subscription({
		map.camera.viewport?.let { markersMessage(it.bounds, filter, settings.countries, settings.positionKinds, navigator.activeJourneyId) }
	}),
	Subscription(
		{
			map.camera.viewport?.let {
				val detail = if (!showsStops) StopDetail.NONE else StopDetail.loaded(
					it.zoom, filter?.isByLine == true, tracesLines = content.tracedLineIds.isNotEmpty(), tracesJourney = content.servedStopIds.isNotEmpty(),
				)
				stopsMessage(it.bounds, filter, detail)
			}
		},
		onSent = { seq, message -> if (message.area == null) live.stops.clear(seq) },
	),
	Subscription({ ClientMessage.WatchJourney(navigator.activeJourneyId) }),
	Subscription({ ClientMessage.WatchStop(navigator.activeStopRef?.let(live::boardKey)) }),
	Subscription({ ClientMessage.WatchNearby(live.nearby?.center) }),
)

internal fun markersMessage(bounds: Bounds, filter: MapFilter?, countries: Set<String>, kinds: Set<PositionKind>, selectedId: String?) =
	ClientMessage.SubscribeMarkers(
		area(bounds.expanded(MARGIN, meters = 0.0), filter),
		positionTypes = kinds.restriction(),
		// Le filtre remplace les pays : un réseau étranger choisi doit s'afficher.
		countryCodes = if (filter == null) countries.sorted() else null,
		includeMarker = selectedId,
	)

internal fun stopsMessage(bounds: Bounds, filter: MapFilter?, detail: StopDetail): ClientMessage.SubscribeStops {
	if (detail == StopDetail.NONE) return ClientMessage.SubscribeStops(null)
	val withPoints = detail == StopDetail.POINTS
	// Une station se cherche par son barycentre : il peut sortir de l'écran quand ses quais y sont encore.
	return ClientMessage.SubscribeStops(area(bounds.expanded(MARGIN, meters = if (withPoints) 500.0 else 0.0), filter), withPoints)
}

private fun area(bounds: Bounds, filter: MapFilter?) =
	ClientMessage.Area(bounds, filter?.let { listOf(it.networkId) }, filter?.lineIds?.takeIf { it.isNotEmpty() })
