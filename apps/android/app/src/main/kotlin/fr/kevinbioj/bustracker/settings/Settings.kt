package fr.kevinbioj.bustracker.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import fr.kevinbioj.bustracker.catalog.Line
import fr.kevinbioj.bustracker.catalog.Network
import fr.kevinbioj.bustracker.journeys.PositionKind
import fr.kevinbioj.bustracker.support.Coordinate
import fr.kevinbioj.bustracker.support.TimeFormat
import fr.kevinbioj.bustracker.support.Viewpoint
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

enum class MapTheme { AUTO, LIGHT, DARK }

enum class MapBackground { STANDARD, SATELLITE }

enum class PathDisplay { DISABLED, JOURNEYS, JOURNEYS_AND_LINES }

/** Préférences, avec les clés et les valeurs par défaut de l'app iOS. */
class Settings(context: Context) {
	private val preferences: SharedPreferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

	/** Préférence observable par Compose, enregistrée à chaque écriture. */
	private inner class Stored<T>(
		initial: T,
		private val save: SharedPreferences.Editor.(T) -> Unit,
	) : ReadWriteProperty<Any?, T> {
		private val state = mutableStateOf(initial)
		override fun getValue(thisRef: Any?, property: KProperty<*>): T = state.value
		override fun setValue(thisRef: Any?, property: KProperty<*>, value: T) {
			state.value = value
			preferences.edit { save(value) }
		}
	}

	private fun flag(key: String, fallback: Boolean) =
		Stored(preferences.getBoolean(key, fallback)) { putBoolean(key, it) }

	private inline fun <reified T : Enum<T>> choice(key: String, fallback: T): Stored<T> {
		val saved = preferences.getString(key, null)
		return Stored(enumValues<T>().firstOrNull { it.name == saved } ?: fallback) { putString(key, it.name) }
	}

	/** Ce réglage était un booléen, faux par défaut : seul un choix de l'heure absolue est à reprendre. */
	private fun timeFormat(key: String, formerKey: String) =
		choice(key, if (preferences.getBoolean(formerKey, false)) TimeFormat.ABSOLUTE else TimeFormat.AUTO)

	private fun <T> set(key: String, fallback: Set<T>, parse: (String) -> T?) =
		Stored(preferences.getStringSet(key, null)?.mapNotNull(parse)?.toSet() ?: fallback) { value ->
			putStringSet(key, value.map { it.toString() }.toSet())
		}

	var mapTheme by choice("map-theme", MapTheme.AUTO)
	var mapBackground by choice("map-background", MapBackground.STANDARD)
	var geolocateOnStart by flag("geolocate-on-start", true)
	var positionKinds by set("displayed-position-types", PositionKind.entries.toSet()) { name ->
		PositionKind.entries.firstOrNull { it.name == name }
	}
	var showVehicleNumber by flag("preview-vehicle-number", false)
	var pathDisplay by choice("path-display-mode", PathDisplay.JOURNEYS_AND_LINES)
	var showJourneyStops by flag("show-journey-stops", true)
	var showStops by flag("show-stops", true)
	var showStopLines by flag("show-stop-lines", true)
	var showStopCode by flag("show-stop-code", false)
	var timeFormat by timeFormat("time-format", formerKey = "absolute-times")
	var recordedTimeFormat by timeFormat("recorded-time-format", formerKey = "absolute-recorded-time")
	var showVoitureNumber by flag("show-voiture-number", false)
	var showWheelchair by flag("show-wheelchair", false)
	var showBikes by flag("show-bikes", false)
	var onlyNetworksWithHistory by flag("only-networks-with-history", true)
	var countries by set("displayed-countries", setOf("FR")) { it }
	var favoriteNetworks by set("favorite-networks", emptySet()) { it.toIntOrNull() }
	var favoriteLines by set("favorite-lines", emptySet()) { it.toIntOrNull() }

	/** Références de stations. */
	var favoriteStops by set("favorite-stops", emptySet()) { it }
	var readAnnouncements by set("read-announcements", emptySet()) { it.toIntOrNull() }

	fun isFavorite(network: Network) = network.id in favoriteNetworks

	fun isFavorite(line: Line) = line.id in favoriteLines

	fun toggleFavorite(network: Network) {
		favoriteNetworks = favoriteNetworks.toggling(network.id)
	}

	fun toggleFavorite(line: Line) {
		favoriteLines = favoriteLines.toggling(line.id)
	}

	fun isFavoriteStop(ref: String) = ref in favoriteStops

	fun toggleFavoriteStop(ref: String) {
		favoriteStops = favoriteStops.toggling(ref)
	}

	private fun <T> Set<T>.toggling(id: T) = if (id in this) this - id else this + id

	/** Dernière vue de la carte ; au premier lancement, la France entière. */
	var viewport: Viewpoint
		get() = preferences.getString("current-location", null)?.split(",")?.mapNotNull(String::toDoubleOrNull)
			?.takeIf { it.size == 3 }?.let { (latitude, longitude, zoom) -> Viewpoint(Coordinate(latitude, longitude), zoom) }
			?: Viewpoint(Coordinate(47.01826, 3.00332), 4.6)
		set(value) = preferences.edit { putString("current-location", "${value.center.latitude},${value.center.longitude},${value.zoom}") }
}
