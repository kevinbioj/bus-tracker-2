package fr.kevinbioj.bustracker.views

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
import androidx.compose.runtime.LaunchedEffect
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
import fr.kevinbioj.bustracker.app.Route
import fr.kevinbioj.bustracker.data.API
import fr.kevinbioj.bustracker.data.MapBackground
import fr.kevinbioj.bustracker.data.MapTheme
import fr.kevinbioj.bustracker.data.PathDisplay
import fr.kevinbioj.bustracker.data.PositionKind
import fr.kevinbioj.bustracker.data.Settings
import fr.kevinbioj.bustracker.support.APIDate
import fr.kevinbioj.bustracker.support.plainText
import fr.kevinbioj.bustracker.ui.LinkRow
import fr.kevinbioj.bustracker.ui.ListRow
import fr.kevinbioj.bustracker.ui.PickerRow
import fr.kevinbioj.bustracker.ui.Screen
import fr.kevinbioj.bustracker.ui.SymbolInset
import fr.kevinbioj.bustracker.ui.Symbols
import fr.kevinbioj.bustracker.ui.ToggleRow
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.Unavailable
import fr.kevinbioj.bustracker.ui.browse
import fr.kevinbioj.bustracker.ui.palette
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
	section("Véhicules à afficher", items = PositionKind.entries, key = null, separatorInset = SymbolInset) { kind ->
		val kinds = settings.positionKinds
		ToggleRow(kind.title, kind in kinds, isEnabled = kinds != setOf(kind), symbol = Symbols.antenna, tint = kind.tint) {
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
			{ ToggleRow("Desserte du véhicule", settings.showJourneyStops) { settings.showJourneyStops = it } },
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

/** Couleurs vives du système, pour un simple pictogramme : celles des pastilles portent du texte blanc. */
private val PositionKind.tint: Color
	get() = when (this) {
		PositionKind.GPS -> Color(0xFF34C759)
		PositionKind.ESTIMATED -> Color(0xFFFF9500)
		PositionKind.SCHEDULED -> Color(0xFFFF3B30)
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
	val formats = listOf(false to "Heure relative", true to "Heure absolue")
	Screen("Réglages", isLarge = true, isGrouped = true) {
		section(
			separatorInset = SymbolInset,
			rows = arrayOf(
				{ LinkRow("Actualités", Symbols.megaphone, badge = model.unreadCount) { navigate(Route.Announcements) } },
				{ LinkRow("À propos", Symbols.info) { navigate(Route.About) } },
			),
		)
		section(
			"Général", "Me localiser à l'ouverture de l'application.",
			rows = arrayOf(
				{ ToggleRow("Géolocalisation automatique", settings.geolocateOnStart) { settings.geolocateOnStart = it } },
				{ LinkRow("Pays à afficher", value = settings.countries.sorted().joinToString(" ", transform = ::flag)) { navigate(Route.Countries) } },
			),
		)
		mapSettings(settings)
		section(
			"Horaires et fiches",
			rows = arrayOf(
				{ PickerRow("Format des horaires", formats, settings.absoluteTimes) { settings.absoluteTimes = it } },
				{ PickerRow("Heure de relevé", formats, settings.absoluteRecordedTime) { settings.absoluteRecordedTime = it } },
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
fun AnnouncementsView() {
	val model = LocalModel.current
	val announcements = model.catalog.announcements
	LaunchedEffect(announcements) { model.settings.readAnnouncements += announcements.map { it.id } }
	Screen(
		"Actualités",
		isGrouped = true,
		onRefresh = model.catalog::loadAnnouncements,
		overlay = if (announcements.isEmpty()) ({ Unavailable("Aucune actualité pour le moment", Symbols.megaphone) }) else null,
	) {
		section(items = announcements, key = { it.id }) { announcement ->
			Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp), Arrangement.spacedBy(6.dp)) {
				if (announcement.type == "OUTAGE") Chip("Incident", tone = Tone.RED) else Chip("Information", tone = Tone.SKY)
				Text(announcement.title, style = Type.headline)
				announcement.content?.let { content -> Text(content.plainText { model.catalog.line(it)?.number }, style = Type.callout) }
				APIDate.parse(announcement.publishedAt ?: announcement.updatedAt)?.let {
					Text("Publiée le ${APIDate.format(it, "d MMMM yyyy")}", color = palette.secondary, style = Type.caption)
				}
			}
		}
	}
}

@Composable
fun AboutView() {
	val context = LocalContext.current
	Screen("À propos", isGrouped = true) {
		item {
			Column(
				Modifier.fillMaxWidth().padding(horizontal = 36.dp, vertical = 16.dp),
				Arrangement.spacedBy(8.dp),
				Alignment.CenterHorizontally,
			) {
				Image(painterResource(R.drawable.logo), null, Modifier.size(96.dp).clip(RoundedCornerShape(22.dp)))
				Text("Bus Tracker", style = Type.title2)
				Text(
					"Localisez vos trains, bus, tramways, métros et bateaux dans toute la France.",
					color = palette.secondary, style = Type.callout, textAlign = TextAlign.Center,
				)
			}
		}
		val links = listOf("bus-tracker.fr" to "", "Attributions des sources" to "attributions", "Mentions légales" to "legal")
		section("Liens", items = links, key = null) { (title, path) ->
			ListRow(onClick = { context.browse(API.page(path)) }) {
				Text(title, color = palette.accent, style = Type.body)
			}
		}
		section(
			rows = arrayOf({
				ListRow {
					Text("Version", Modifier.weight(1f), style = Type.body)
					Text(BuildConfig.VERSION_NAME, color = palette.secondary, style = Type.body)
				}
			}),
		)
	}
}
