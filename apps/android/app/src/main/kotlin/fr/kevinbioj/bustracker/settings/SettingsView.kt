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
		"Carte",
		rows = arrayOf(
			{ PickerRow("Fond de carte", listOf(MapBackground.STANDARD to "Plan", MapBackground.SATELLITE to "Satellite"), settings.mapBackground) { settings.mapBackground = it } },
			{ PickerRow("Couleurs de la carte", listOf(MapTheme.AUTO to "Auto", MapTheme.LIGHT to "Clair", MapTheme.DARK to "Sombre"), settings.mapTheme) { settings.mapTheme = it } },
		),
	)
	section("Véhicules à afficher", items = PositionKind.entries, key = null) { kind ->
		val kinds = settings.positionKinds
		ToggleRow(kind.title, kind in kinds, isEnabled = kinds != setOf(kind), symbol = Symbols.antenna, tint = tint(kind)) {
			settings.positionKinds = if (it) kinds + kind else kinds - kind
		}
	}
	val pathDisplays = listOf(
		PathDisplay.DISABLED to "Non", PathDisplay.JOURNEYS to "Courses uniquement", PathDisplay.JOURNEYS_AND_LINES to "Courses et lignes",
	)
	section(
		"Véhicules",
		rows = arrayOf(
			{ ToggleRow("Numéro de véhicule", settings.showVehicleNumber) { settings.showVehicleNumber = it } },
			{ PickerRow("Tracés", pathDisplays, settings.pathDisplay) { settings.pathDisplay = it } },
			if (settings.pathDisplay != PathDisplay.DISABLED) {
				{ ToggleRow("Desserte du véhicule", settings.showJourneyStops) { settings.showJourneyStops = it } }
			} else {
				null
			},
		),
	)
	section(
		"Arrêts",
		rows = arrayOf(
			{ ToggleRow("Afficher les arrêts", settings.showStops) { settings.showStops = it } },
			if (settings.showStops) ({ ToggleRow("Lignes desservies", settings.showStopLines) { settings.showStopLines = it } }) else null,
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
	Screen("Affichage") { mapSettings(settings) }
}

@Composable
fun SettingsView() {
	val model = LocalModel.current
	val settings = model.settings
	val navigate = LocalNavigate.current
	val formats = listOf(TimeFormat.AUTO to "Auto", TimeFormat.RELATIVE to "Heure relative", TimeFormat.ABSOLUTE to "Heure absolue")
	Screen("Réglages", isLarge = true, isGrouped = true) {
		section(
			rows = arrayOf(
				{ LinkRow("Actualités", Symbols.megaphone, badge = model.unreadCount) { navigate(Route.Announcements) } },
				{ LinkRow("À propos", Symbols.info) { navigate(Route.About) } },
			),
		)
		section(
			"Général",
			rows = arrayOf(
				{
					ToggleRow("Géolocalisation automatique", settings.geolocateOnStart, supporting = "Me localiser à l'ouverture de l'application") {
						settings.geolocateOnStart = it
					}
				},
				{ LinkRow("Pays à afficher", value = settings.countries.sorted().joinToString(" ", transform = ::flag)) { navigate(Route.Countries) } },
			),
		)
		mapSettings(settings)
		section(
			"Horaires et fiches",
			rows = arrayOf(
				{ PickerRow("Format des horaires", formats, settings.timeFormat) { settings.timeFormat = it } },
				{ PickerRow("Heure de relevé", formats, settings.recordedTimeFormat) { settings.recordedTimeFormat = it } },
				{ ToggleRow("Numéro de voiture", settings.showVoitureNumber) { settings.showVoitureNumber = it } },
				{ ToggleRow("Code arrêt", settings.showStopCode) { settings.showStopCode = it } },
			),
		)
		section(
			"Accessibilité",
			rows = arrayOf(
				{ ToggleRow("Accessibilité des arrêts et des courses", settings.showWheelchair) { settings.showWheelchair = it } },
				{ ToggleRow("Prise en charge des vélos", settings.showBikes) { settings.showBikes = it } },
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
		.map { it to Locale.Builder().setRegion(it).build().getDisplayCountry(Locale.FRANCE) }.sortedBy { it.second }
	Screen("Pays à afficher", isGrouped = true) {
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
	Screen("À propos", isGrouped = true) {
		item {
			Column(
				Modifier.fillMaxWidth().padding(horizontal = 36.dp, vertical = 16.dp),
				Arrangement.spacedBy(8.dp),
				Alignment.CenterHorizontally,
			) {
				Image(painterResource(R.drawable.logo), null, Modifier.size(96.dp).clip(RoundedCornerShape(22.dp)))
				Text("Bus Tracker", style = Type.titleLarge)
				Text(
					"Localisez vos trains, bus, tramways, métros et bateaux dans toute la France.",
					color = scheme.onSurfaceVariant, style = Type.bodyLarge, textAlign = TextAlign.Center,
				)
			}
		}
		val contacts = listOf(
			"Rejoindre le Discord" to API.DISCORD,
			"Envoyer un e-mail" to "mailto:contact@bus-tracker.fr?subject=$subject",
		)
		section("Vos retours", "Un bug, une donnée erronée, une idée ? Dites-le-nous.", contacts, key = null) { (title, url) ->
			ListRow(onClick = { context.browse(url) }) {
				Text(title, color = scheme.primary, style = Type.bodyLarge)
			}
		}
		section(
			rows = arrayOf({
				ListRow(onClick = { model.isOnboarding = true }) {
					Text("Revoir la présentation", color = scheme.primary, style = Type.bodyLarge)
				}
			}),
		)
		val links = listOf("bus-tracker.fr" to "", "Attributions des sources" to "attributions", "Mentions légales" to "legal")
		section("Liens", items = links, key = null) { (title, path) ->
			ListRow(onClick = { context.browse(API.page(path)) }) {
				Text(title, color = scheme.primary, style = Type.bodyLarge)
			}
		}
		section(
			rows = arrayOf({
				ListRow {
					Text("Version", Modifier.weight(1f), style = Type.bodyLarge)
					Text(version, color = scheme.onSurfaceVariant, style = Type.bodyMedium)
				}
			}),
		)
	}
}
