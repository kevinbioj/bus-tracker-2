package fr.kevinbioj.bustracker.data

import fr.kevinbioj.bustracker.support.APIDate
import fr.kevinbioj.bustracker.support.Coordinate
import fr.kevinbioj.bustracker.support.matches
import fr.kevinbioj.bustracker.support.naturalOrder
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonPrimitive

// Formats de l'API : `apps/client/src/api/*.ts` et `libraries/contracts`. Les énumérations restent des
// chaînes, pour qu'une valeur ajoutée côté serveur n'empêche pas de décoder le reste de la réponse.

@Serializable(with = VehicleType.Serializer::class)
enum class VehicleType(val label: String) {
	TRAMWAY("Tramway"),
	SUBWAY("Métro"),
	RAIL("Train"),
	TROLLEY("Trolleybus"),
	FUNICULAR("Funiculaire"),
	GONDOLA("Télécabine"),
	BUS("Bus"),
	FERRY("Ferry"),
	COACH("Car"),
	UNKNOWN("Autre");

	object Serializer : KSerializer<VehicleType> {
		override val descriptor = PrimitiveSerialDescriptor("VehicleType", PrimitiveKind.STRING)
		override fun deserialize(decoder: Decoder): VehicleType {
			val value = decoder.decodeString()
			return entries.firstOrNull { it.name == value } ?: UNKNOWN
		}
		override fun serialize(encoder: Encoder, value: VehicleType) = encoder.encodeString(value.name)
	}
}

@Serializable
data class Region(val id: Int, val name: String, val sortOrder: Int)

@Serializable
data class Network(
	val id: Int,
	val name: String,
	val authority: String? = null,
	val countryCode: String? = null,
	val timezone: String? = null,
	val logoHref: String? = null,
	val darkModeLogoHref: String? = null,
	val color: String? = null,
	val hasVehiclesFeature: Boolean,
	val activityLevel: String? = null,
	val regionId: Int? = null,
	val embedMapCenter: List<Double>? = null,
	val operators: List<Operator>? = null,
	val lines: List<Line>? = null,
) {
	val timeZone: ZoneId
		get() = timezone?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: ZoneId.systemDefault()

	val country: String get() = countryCode ?: "FR"

	/** Un historique par course, et non seulement par ligne. */
	val recordsJourneys: Boolean get() = (activityLevel ?: "LINE") != "LINE"
	val recordsCalls: Boolean get() = activityLevel == "JOURNEY_CALLS"

	fun matches(query: String): Boolean = "$name ${authority.orEmpty()}".matches(query)
}

val Network?.zoneOrDefault: ZoneId get() = this?.timeZone ?: ZoneId.systemDefault()

@Serializable
data class Operator(val id: Int, val name: String)

@Serializable
data class Line(
	val id: Int,
	/** Absent des lignes que l'API livre avec leur réseau ; `Catalog` le leur rend. */
	val networkId: Int? = null,
	val number: String,
	val girouetteNumber: String? = null,
	val cartridgeHref: String? = null,
	val color: String? = null,
	val textColor: String? = null,
	val type: VehicleType? = null,
	val sortOrder: Int? = null,
	val archivedAt: String? = null,
	val onlineMarkerCount: Int = 0,
	val onlineVehicleCount: Int = 0,
	val activeMonths: List<String>? = null,
	val latestServiceDate: String? = null,
) {
	val isActive: Boolean
		get() {
			if (archivedAt == null) return true
			return APIDate.parse(archivedAt)?.isAfter(Instant.now()) ?: false
		}

	/** Une ligne dont l'archivage est à venir circule encore. */
	val archiveDate: Instant? get() = if (isActive) null else archivedAt?.let(APIDate::parse)

	val shortNumber: String get() = girouetteNumber ?: number

	/** Un numéro de girouette signale un nom propre (« Métro ») : « Ligne Métro » n'aurait pas de sens. */
	val label: String get() = if (girouetteNumber != null) number else "Ligne $number"

	companion object {
		const val DEFAULT_COLOR = "18181B"
		const val DEFAULT_TEXT_COLOR = "FFFFFF"

		/** Ordre voulu par le réseau, puis ordre naturel des numéros. */
		val order: Comparator<Line> = compareBy<Line> { it.sortOrder ?: Int.MAX_VALUE }.thenBy(naturalOrder) { it.number }

		/** Les dernières archivées d'abord ; celles d'un même jour, dans l'ordre du réseau. */
		fun archiveOrder(zone: ZoneId): Comparator<Line> =
			compareByDescending<Line> { it.archiveDate?.atZone(zone)?.toLocalDate() ?: LocalDate.MIN }.then(order)
	}
}

@Serializable
data class VehicleMarker(
	val id: String,
	val lineNumber: String? = null,
	val vehicleNumber: String? = null,
	val color: String? = null,
	val fillColor: String? = null,
	val position: Position,
) {
	@Serializable
	data class Position(
		val latitude: Double,
		val longitude: Double,
		val bearing: Double? = null,
		val type: String,
	)
}

@Serializable
data class MarkersResponse(val items: List<VehicleMarker>)

enum class PositionKind { GPS, ESTIMATED, SCHEDULED }

/** Desserte d'un arrêt, prévue ou observée. */
interface StopEvent {
	val callStatus: String
	val isSkipped: Boolean get() = callStatus == "SKIPPED"
	val isExtra: Boolean get() = callStatus == "UNSCHEDULED"
}

@Serializable
data class Call(
	val aimedTime: String,
	val expectedTime: String? = null,
	val aimedArrivalTime: String? = null,
	val expectedArrivalTime: String? = null,
	val stopRef: String,
	val stopName: String,
	val stopOrder: Int,
	val latitude: Double? = null,
	val longitude: Double? = null,
	val platformName: String? = null,
	val distanceTraveled: Double? = null,
	override val callStatus: String,
	val flags: List<String>? = null,
) : StopEvent {
	val coordinate: Coordinate?
		get() = if (latitude != null && longitude != null) Coordinate(latitude, longitude) else null
}

@Serializable
data class Journey(
	val id: String,
	val lineId: Int? = null,
	val networkId: Int,
	val destination: String? = null,
	val calls: List<Call>? = null,
	val position: Position,
	val occupancy: String? = null,
	val pathRef: String? = null,
	val isAdded: Boolean = false,
	val vehicle: Vehicle? = null,
	val missionCode: String? = null,
	val voitureNumber: String? = null,
	val wheelchairAccessible: Boolean? = null,
	val bikesAllowed: Boolean? = null,
	@Serializable(with = LossyGirouette::class) val girouette: Girouette? = null,
) {
	@Serializable
	data class Position(
		val latitude: Double,
		val longitude: Double,
		val type: String,
		val distanceTraveled: Double? = null,
		val recordedAt: String,
	)

	@Serializable
	data class Vehicle(
		val id: Int? = null,
		val number: String,
		val type: VehicleType? = null,
		val designation: String? = null,
		val airConditioning: String? = null,
	)

	val headsign: String get() = destination ?: calls?.lastOrNull()?.stopName ?: "Destination inconnue"
	val coordinate: Coordinate get() = Coordinate(position.latitude, position.longitude)

	/** Même règle que `getVehicleJourneyPositionType` dans `libraries/contracts`. */
	val positionKind: PositionKind
		get() = when {
			position.type == "GPS" -> PositionKind.GPS
			isAdded -> PositionKind.ESTIMATED
			calls?.any { !it.isExtra && it.expectedTime != null } == true -> PositionKind.ESTIMATED
			else -> PositionKind.SCHEDULED
		}
}

@Serializable
data class StopPoint(
	val ref: String,
	val name: String? = null,
	val latitude: Double,
	val longitude: Double,
	val platformCode: String? = null,
	val code: String? = null,
	val mode: VehicleType? = null,
	val wheelchairBoarding: Boolean? = null,
	val lines: List<LineRef>? = null,
) {
	@Serializable
	data class LineRef(val id: Int, val networkId: Int)
}

@Serializable
data class StopMarker(
	val ref: String,
	val name: String,
	val latitude: Double,
	val longitude: Double,
	val mode: VehicleType,
	val stopPoints: List<StopPoint>? = null,
)

@Serializable
data class Departure(
	val stopName: String,
	val platformName: String? = null,
	val lineId: Int? = null,
	val lineNetworkId: Int? = null,
	val destination: String? = null,
	val originName: String? = null,
	val missionCode: String? = null,
	val journeyNumber: String? = null,
	val wheelchairAccessible: Boolean? = null,
	val aimedTime: String,
	val expectedTime: String? = null,
	override val callStatus: String,
	val canceled: Boolean = false,
	val potentiallyCanceled: Boolean = false,
	val temporary: Boolean = false,
	val relocated: Boolean = false,
	val onDemand: String? = null,
	val realtime: Boolean = false,
	val tracked: Boolean,
	val journeyId: String? = null,
	val vehicleNumber: String? = null,
	val voitureNumber: String? = null,
	// Départs à proximité seulement.
	val stopAreaName: String? = null,
	val distance: Double? = null,
) : StopEvent

@Serializable
data class StopBoard(val stop: Stop, val stopPointRef: String? = null, val departures: List<Departure>) {
	@Serializable
	data class Stop(
		val ref: String,
		val name: String,
		val latitude: Double,
		val longitude: Double,
		val mode: VehicleType,
		val networkIds: List<Int>,
		val arrivals: Boolean,
		val stopPoints: List<StopPoint>,
	)

	val stopPoint: StopPoint? get() = stop.stopPoints.firstOrNull { it.ref == stopPointRef }
	val coordinate: Coordinate
		get() = stopPoint?.let { Coordinate(it.latitude, it.longitude) } ?: Coordinate(stop.latitude, stop.longitude)
}

@Serializable
data class NearbyDepartures(val departures: List<Departure>)

@Serializable
data class ServiceAlert(
	val id: String,
	val effect: String? = null,
	val activePeriods: List<Period>? = null,
	val communicationPeriods: List<Period>? = null,
	val impactPeriods: List<Period>? = null,
	val header: List<Translation>,
	val description: List<Translation>? = null,
	val url: List<Translation>? = null,
) {
	@Serializable
	data class Period(val start: String? = null, val end: String? = null)

	@Serializable
	data class Translation(val text: String, val language: String? = null)
}

@Serializable
data class Announcement(
	val id: Int,
	val title: String,
	val content: String? = null,
	val type: String,
	val publishedAt: String? = null,
	val updatedAt: String,
)

@Serializable
data class Vehicle(
	val id: Int,
	val networkId: Int,
	val operator: Operator? = null,
	val operatorId: Int? = null,
	val number: String,
	val type: VehicleType,
	val designation: String? = null,
	val tcId: Int? = null,
	val archivedAt: String? = null,
	val activity: Activity,
	val activeMonths: List<String>? = null,
) {
	@Serializable
	data class Activity(
		val status: String,
		val since: String? = null,
		val lineId: Int? = null,
		val markerId: String? = null,
		val position: Position? = null,
	) {
		@Serializable
		data class Position(val latitude: Double, val longitude: Double)
	}

	val isOnline: Boolean get() = activity.status == "online"
}

/** La SNCF ne type pas ses véhicules : c'est alors la ligne qui dit qu'il s'agit d'un train. */
fun vehicleTitle(number: String, type: VehicleType?, line: Line?): String =
	if (type == VehicleType.RAIL || line?.type == VehicleType.RAIL) "Train $number" else "Véhicule n°$number"

@Serializable
data class VehicleTimeline(val timeline: List<Day>) {
	@Serializable
	data class Day(val date: String, val activities: List<LineActivity>)
}

@Serializable
data class LineActivity(val lineId: Int, val startedAt: String, val updatedAt: String)

@Serializable
data class JourneyActivity(
	val id: Int,
	val lineId: Int,
	val direction: String? = null,
	val voitureNumber: String? = null,
	val origin: Endpoint,
	val terminus: Endpoint,
	val startedAt: String,
	val updatedAt: String,
	val ongoing: Boolean,
	val hasCalls: Boolean = false,
	val calls: List<ObservedCall>? = null,
) {
	@Serializable
	data class Endpoint(val name: String? = null, val aimedTime: String? = null)

	@Serializable
	data class ObservedCall(
		val order: Int,
		val stopName: String,
		override val callStatus: String,
		val aimedTime: String,
		val realTime: String? = null,
	) : StopEvent
}

@Serializable
data class VehicleDay(
	val date: String,
	val activeDays: List<String>,
	val journeys: List<JourneyActivity>,
	val lineActivities: List<LineActivity>,
)

@Serializable
data class LineAssignments(val activeDays: List<String>, val vehicles: List<Assignment>) {
	@Serializable
	data class Assignment(
		val id: Int,
		val number: String,
		val designation: String? = null,
		val activities: List<Range>,
	) {
		@Serializable
		data class Range(val startedAt: String, val endedAt: String? = null)
	}
}

@Serializable
data class OnlineJourney(
	val id: String,
	val number: String? = null,
	val monitoredStop: String? = null,
	val destination: String? = null,
	val departureTime: String? = null,
)

@Serializable
data class NetworkNote(val id: Int, val title: String, val content: String? = null)

@Serializable
data class Girouette(
	val dimensions: Dimensions? = null,
	val ledColor: String? = null,
	val routeNumber: RouteNumber? = null,
	val pages: List<@Serializable(with = PageSerializer::class) Page>? = null,
) {
	@Serializable
	data class Dimensions(val height: Double = 17.0, val rnWidth: Double = 32.0, val destinationWidth: Double = 160.0)

	@Serializable
	data class Bitmap(val width: Int, val height: Int, val palette: List<String>, val rows: List<String>)

	@Serializable
	data class RouteNumber(
		val text: String,
		val bitmap: Bitmap? = null,
		val font: String? = null,
		val flash: Boolean = false,
		val scroll: Boolean = false,
		val spacing: Double? = null,
		val backgroundColor: String? = null,
		val outlineColor: String? = null,
		val textColor: String? = null,
		val halfPattern: String? = null,
	)

	@Serializable
	data class TextLine(
		val text: String,
		val font: String? = null,
		val flash: Boolean = false,
		val scroll: Boolean = false,
		val inverted: Boolean = false,
		val spacing: Double? = null,
	)

	sealed interface Page {
		data class Lines(val lines: List<TextLine>) : Page
		data class Image(val bitmap: Bitmap, val flash: Boolean) : Page
	}

	/** Une page s'écrit comme une ligne seule, une liste de lignes ou une image. */
	object PageSerializer : KSerializer<Page> {
		override val descriptor: SerialDescriptor = buildClassSerialDescriptor("GirouettePage")
		override fun deserialize(decoder: Decoder): Page {
			val input = decoder as JsonDecoder
			val element = input.decodeJsonElement()
			return when {
				element is JsonArray -> Page.Lines(element.map { input.json.decodeFromJsonElement(TextLine.serializer(), it) })
				element is JsonObject && element["bitmap"] is JsonObject -> Page.Image(
					bitmap = input.json.decodeFromJsonElement(Bitmap.serializer(), element.getValue("bitmap")),
					flash = element["flash"]?.jsonPrimitive?.booleanOrNull ?: false,
				)
				else -> Page.Lines(listOf(input.json.decodeFromJsonElement(TextLine.serializer(), element)))
			}
		}
		override fun serialize(encoder: Encoder, value: Page) = throw UnsupportedOperationException()
	}
}

/** Une girouette de forme inattendue ne doit pas invalider la course qui la porte. */
object LossyGirouette : KSerializer<Girouette?> {
	@OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
	override val descriptor: SerialDescriptor = kotlinx.serialization.descriptors.SerialDescriptor(
		"LossyGirouette",
		kotlinx.serialization.json.JsonElement.serializer().descriptor,
	)
	override fun deserialize(decoder: Decoder): Girouette? {
		val input = decoder as JsonDecoder
		val element = input.decodeJsonElement()
		return runCatching { input.json.decodeFromJsonElement(Girouette.serializer(), element) }.getOrNull()
	}
	override fun serialize(encoder: Encoder, value: Girouette?) = throw UnsupportedOperationException()
}
