package fr.kevinbioj.bustracker.settings

import android.net.Uri
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.BuildConfig
import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.app.LocalModel
import fr.kevinbioj.bustracker.app.LocalNavigate
import fr.kevinbioj.bustracker.app.Route
import fr.kevinbioj.bustracker.journeys.PositionKind
import fr.kevinbioj.bustracker.support.API
import fr.kevinbioj.bustracker.support.TimeFormat
import fr.kevinbioj.bustracker.support.interfaceLocale
import fr.kevinbioj.bustracker.support.string
import fr.kevinbioj.bustracker.ui.LinkRow
import fr.kevinbioj.bustracker.ui.ListRow
import fr.kevinbioj.bustracker.ui.PickerRow
import fr.kevinbioj.bustracker.ui.Screen
import fr.kevinbioj.bustracker.ui.Symbols
import fr.kevinbioj.bustracker.ui.ToggleRow
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.browse
import fr.kevinbioj.bustracker.ui.palette
import fr.kevinbioj.bustracker.ui.scheme
import fr.kevinbioj.bustracker.ui.section
import java.util.Locale

/** Réglages de la carte, dans l'onglet Réglages comme derrière le bouton « Affichage » de la carte. */
private fun LazyListScope.mapSettings(settings: Settings) {
	section(
		string(R.string.map),
		rows = arrayOf(
			{ PickerRow(string(R.string.map_type), listOf(MapBackground.STANDARD to string(R.string.map_type_standard), MapBackground.SATELLITE to string(R.string.satellite)), settings.mapBackground) { settings.mapBackground = it } },
			{ PickerRow(string(R.string.map_colors), listOf(MapTheme.AUTO to string(R.string.auto), MapTheme.LIGHT to string(R.string.light), MapTheme.DARK to string(R.string.dark)), settings.mapTheme) { settings.mapTheme = it } },
		),
	)
	section(string(R.string.vehicles_to_display), items = PositionKind.entries, key = null) { kind ->
		val kinds = settings.positionKinds
		ToggleRow(kind.title, kind in kinds, isEnabled = kinds != setOf(kind), symbol = Symbols.antenna, tint = tint(kind)) {
			settings.positionKinds = if (it) kinds + kind else kinds - kind
		}
	}
	val pathDisplays = listOf(
		PathDisplay.DISABLED to string(R.string.no), PathDisplay.JOURNEYS to string(R.string.trips_only), PathDisplay.JOURNEYS_AND_LINES to string(R.string.trips_and_lines),
	)
	section(
		string(R.string.vehicles),
		rows = arrayOf(
			{ ToggleRow(string(R.string.vehicle_number), settings.showVehicleNumber) { settings.showVehicleNumber = it } },
			{ PickerRow(string(R.string.paths), pathDisplays, settings.pathDisplay) { settings.pathDisplay = it } },
			if (settings.pathDisplay != PathDisplay.DISABLED) {
				{ ToggleRow(string(R.string.stops_served_by_the_vehicle), settings.showJourneyStops) { settings.showJourneyStops = it } }
			} else {
				null
			},
		),
	)
	section(
		string(R.string.stops),
		rows = arrayOf(
			{ ToggleRow(string(R.string.show_stops), settings.showStops) { settings.showStops = it } },
			if (settings.showStops) ({ ToggleRow(string(R.string.served_lines), settings.showStopLines) { settings.showStopLines = it } }) else null,
		),
	)
}


@Composable
private fun tint(kind: PositionKind): Color = when (kind) {
	PositionKind.GPS -> palette.onTime
	PositionKind.ESTIMATED -> palette.doubtful
	PositionKind.SCHEDULED -> palette.cancelled
}

@Composable
fun DisplayOptionsView() {
	val settings = LocalModel.current.settings
	Screen(string(R.string.display)) { mapSettings(settings) }
}

@Composable
fun SettingsView() {
	val model = LocalModel.current
	val settings = model.settings
	val navigate = LocalNavigate.current
	val formats = listOf(TimeFormat.AUTO to string(R.string.auto), TimeFormat.RELATIVE to string(R.string.relative_time), TimeFormat.ABSOLUTE to string(R.string.absolute_time))
	Screen(string(R.string.settings), isLarge = true, isGrouped = true) {
		section(
			rows = arrayOf(
				{ LinkRow(string(R.string.news), Symbols.megaphone, badge = model.unreadCount) { navigate(Route.Announcements) } },
				{ LinkRow(string(R.string.about), Symbols.info) { navigate(Route.About) } },
			),
		)
		section(
			string(R.string.general),
			rows = arrayOf(
				{
					ToggleRow(string(R.string.automatic_geolocation), settings.geolocateOnStart, supporting = string(R.string.locate_me_when_the_app_opens)) {
						settings.geolocateOnStart = it
					}
				},
				{ LinkRow(string(R.string.countries_to_display), value = settings.countries.sorted().joinToString(" ", transform = ::flag)) { navigate(Route.Countries) } },
			),
		)
		mapSettings(settings)
		section(
			string(R.string.times_and_cards),
			rows = arrayOf(
				{ PickerRow(string(R.string.time_format), formats, settings.timeFormat) { settings.timeFormat = it } },
				{ PickerRow(string(R.string.recorded_time), formats, settings.recordedTimeFormat) { settings.recordedTimeFormat = it } },
				{ ToggleRow(string(R.string.run_number), settings.showVoitureNumber) { settings.showVoitureNumber = it } },
				{ ToggleRow(string(R.string.stop_code), settings.showStopCode) { settings.showStopCode = it } },
			),
		)
		section(
			string(R.string.accessibility),
			rows = arrayOf(
				{ ToggleRow(string(R.string.accessibility_of_stops_and_trips), settings.showWheelchair) { settings.showWheelchair = it } },
				{ ToggleRow(string(R.string.whether_bikes_are_allowed), settings.showBikes) { settings.showBikes = it } },
			),
		)
	}
}

/** Drapeau d'un code pays à deux lettres. */
private fun flag(code: String): String = code.map { String(Character.toChars(0x1F1E6 - 65 + it.code)) }.joinToString("")

@Composable
fun CountriesView() {
	val model = LocalModel.current
	val countries = model.settings.countries
	val names = model.catalog.networks.map { it.country }.distinct()
		.map { it to Locale.Builder().setRegion(it).build().getDisplayCountry(interfaceLocale) }.sortedBy { it.second }
	Screen(string(R.string.countries_to_display), isGrouped = true) {
		section(items = names, key = { it.first }) { (code, name) ->
			ToggleRow("${flag(code)}  $name", code in countries, isEnabled = countries != setOf(code)) {
				model.settings.countries = if (it) countries + code else countries - code
			}
		}
	}
}

@Composable
fun AboutView() {
	val model = LocalModel.current
	val context = LocalContext.current
	// Le numéro de build distingue deux versions de test d'une même version.
	val version = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"
	val subject = Uri.encode("Bus Tracker $version, Android ${Build.VERSION.RELEASE}")
	Screen(string(R.string.about), isGrouped = true) {
		item {
			Column(
				Modifier.fillMaxWidth().padding(horizontal = 36.dp, vertical = 16.dp),
				Arrangement.spacedBy(8.dp),
				Alignment.CenterHorizontally,
			) {
				Image(painterResource(R.drawable.logo), null, Modifier.size(96.dp).clip(RoundedCornerShape(22.dp)))
				Text("Bus Tracker", style = Type.titleLarge)
				Text(
					string(R.string.about_summary),
					color = scheme.onSurfaceVariant, style = Type.bodyLarge, textAlign = TextAlign.Center,
				)
			}
		}
		val contacts = listOf(
			string(R.string.join_the_discord) to API.DISCORD,
			string(R.string.send_an_email) to "mailto:contact@bus-tracker.fr?subject=$subject",
		)
		section(string(R.string.your_feedback), string(R.string.feedback_hint), contacts, key = null) { (title, url) ->
			ListRow(onClick = { context.browse(url) }) {
				Text(title, color = scheme.primary, style = Type.bodyLarge)
			}
		}
		section(
			rows = arrayOf({
				ListRow(onClick = { model.isOnboarding = true }) {
					Text(string(R.string.show_the_introduction_again), color = scheme.primary, style = Type.bodyLarge)
				}
			}),
		)
		val links = listOf("bus-tracker.fr" to "", string(R.string.data_source_attributions) to "attributions", string(R.string.legal_notice) to "legal")
		section(string(R.string.links), items = links, key = null) { (title, path) ->
			ListRow(onClick = { context.browse(API.page(path)) }) {
				Text(title, color = scheme.primary, style = Type.bodyLarge)
			}
		}
		section(
			rows = arrayOf({
				ListRow {
					Text(string(R.string.version), Modifier.weight(1f), style = Type.bodyLarge)
					Text(version, color = scheme.onSurfaceVariant, style = Type.bodyMedium)
				}
			}),
		)
	}
}
