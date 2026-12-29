package fr.kevinbioj.bustracker.catalog

import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.support.LineColors
import fr.kevinbioj.bustracker.support.Timestamp
import fr.kevinbioj.bustracker.support.day
import fr.kevinbioj.bustracker.support.naturalOrder
import fr.kevinbioj.bustracker.support.string
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.serialization.Serializable

@Serializable
data class Line(
	val id: Int,
	/** Absent des lignes que l'API livre avec leur réseau ; `Catalog` le leur rend. */
	val networkId: Int? = null,
	val number: String,
	private val girouetteNumber: String? = null,
	val cartridgeHref: String? = null,
	val color: String? = null,
	val textColor: String? = null,
	val type: VehicleType? = null,
	private val sortOrder: Int? = null,
	private val archivedAt: Timestamp? = null,
	/** Courses affichées sur la carte, et véhicules identifiés parmi elles. */
	val onlineMarkerCount: Int = 0,
	val onlineVehicleCount: Int = 0,
	val activeMonths: List<String> = emptyList(),
	val latestServiceDate: String? = null,
) {
	val colors: LineColors get() = LineColors(color, textColor)

	/** Une ligne dont l'archivage est à venir circule encore. */
	val isActive: Boolean get() = archivedAt == null || archivedAt.instant > Instant.now()

	fun archivedLabel(zone: ZoneId): String? = archivedAt?.takeUnless { isActive }?.let { string(R.string.line_archived_on, it.instant.day(zone)) }

	val shortNumber: String get() = girouetteNumber ?: number

	/** Un numéro de girouette signale un nom propre (« Métro ») : « Ligne Métro » n'aurait pas de sens. */
	val label: String get() = if (girouetteNumber != null) number else string(R.string.line_label, number)

	companion object {
		val order: Comparator<Line> = compareBy<Line> { it.sortOrder ?: Int.MAX_VALUE }.thenBy(naturalOrder) { it.number }

		fun archiveOrder(zone: ZoneId): Comparator<Line> =
			compareByDescending<Line> { it.archivedAt?.instant?.atZone(zone)?.toLocalDate() ?: LocalDate.MIN }.then(order)
	}
}

/** Un véhicule que son réseau ne type pas, comme ceux de la SNCF, est du type de sa ligne. */
fun vehicleTitle(number: String, type: VehicleType?, line: Line?): String =
	when (val known = listOfNotNull(type, line?.type).firstOrNull { it != VehicleType.UNKNOWN }) {
		VehicleType.RAIL -> string(R.string.vehicle_title_train, number)
		null -> string(R.string.vehicle_title_untyped, number)
		else -> string(R.string.vehicle_title, known.label, number)
	}
