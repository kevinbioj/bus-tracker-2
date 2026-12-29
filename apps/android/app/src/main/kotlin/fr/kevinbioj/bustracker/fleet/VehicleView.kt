package fr.kevinbioj.bustracker.fleet

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.app.LocalModel
import fr.kevinbioj.bustracker.app.Route
import fr.kevinbioj.bustracker.catalog.ActivityLevel
import fr.kevinbioj.bustracker.catalog.Line
import fr.kevinbioj.bustracker.catalog.attributions
import fr.kevinbioj.bustracker.catalog.rememberAttributions
import fr.kevinbioj.bustracker.catalog.vehicleTitle
import fr.kevinbioj.bustracker.catalog.zoneOrDefault
import fr.kevinbioj.bustracker.map.mapPreview
import fr.kevinbioj.bustracker.support.API
import fr.kevinbioj.bustracker.support.Coordinate
import fr.kevinbioj.bustracker.support.LineColors
import fr.kevinbioj.bustracker.support.string
import fr.kevinbioj.bustracker.ui.ActiveEffect
import fr.kevinbioj.bustracker.ui.Loading
import fr.kevinbioj.bustracker.ui.Screen
import fr.kevinbioj.bustracker.ui.Symbol
import fr.kevinbioj.bustracker.ui.Symbols
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.browse
import fr.kevinbioj.bustracker.ui.message
import fr.kevinbioj.bustracker.ui.palette
import fr.kevinbioj.bustracker.ui.poll
import fr.kevinbioj.bustracker.ui.rememberPolled
import fr.kevinbioj.bustracker.ui.scheme
import fr.kevinbioj.bustracker.ui.semibold
import fr.kevinbioj.bustracker.ui.tappable
import java.time.ZoneId

/** Ce dont on montre l'historique, selon ce que le réseau enregistre. */
private sealed interface Period {
	data class Month(val month: String) : Period

	/** Sans [date], le dernier jour où le véhicule a circulé. */
	data class Day(val date: String?) : Period
}

@Composable
fun VehicleView(id: Int) {
	val model = LocalModel.current
	val catalog = model.catalog
	var chosenMonth by remember { mutableStateOf<String?>(null) }
	var chosenDate by remember { mutableStateOf<String?>(null) }

	val polledVehicle = rememberPolled(id) { API.fetch(FleetEndpoints.vehicle(id))?.also { catalog.loadNetwork(it.networkId) } }
	val vehicle = polledVehicle.value
	val network = catalog.network(vehicle?.networkId)
	val zone = network.zoneOrDefault
	val attributions = rememberAttributions(listOfNotNull(vehicle?.networkId))
	val lastMonth = vehicle?.activeMonths?.lastOrNull()
	val period = when {
		lastMonth == null -> null
		network == null || network.activityLevel == ActivityLevel.LINE -> Period.Month(chosenMonth ?: lastMonth)
		else -> Period.Day(chosenDate)
	}
	val timeline = rememberPolled(period) {
		(period as? Period.Month)?.let { API.fetch(FleetEndpoints.vehicleTimeline(id, it.month)) }
	}
	val day = rememberPolled(period) {
		(period as? Period.Day)?.let { API.fetch(FleetEndpoints.vehicleDay(id, it.date)) }
	}
	val lineIds = timeline.value?.lineIds.orEmpty() + day.value?.lineIds.orEmpty()
	ActiveEffect(lineIds) { poll(20) { catalog.ensureLines(lineIds) } }

	Screen(
		title = vehicle?.let { vehicleTitle(it.number, it.type, catalog.line(it.activity.lineId)) }.orEmpty(),
		subtitle = network?.name,
		overlay = if (vehicle == null) ({ Loading() }) else null,
		onRefresh = {
			polledVehicle.refresh()
			timeline.refresh()
			day.refresh()
		},
	) {
		if (vehicle == null) return@Screen
		item(key = "header") { VehicleHeader(vehicle, zone) }
		val position = vehicle.activity.position
		val markerId = vehicle.activity.markerId
		if (position != null && markerId != null) {
			item(key = "live") { LivePreview(position.coordinate, catalog.line(vehicle.activity.lineId)) { model.showOnMap(Route.Journey(markerId)) } }
		}
		when (period) {
			null -> message(string(R.string.this_vehicle_has_no_recorded_activity))
			is Period.Month -> {
				stickyHeader(key = "period") {
					Box(Modifier.fillMaxWidth().background(scheme.surface)) {
						MonthPicker(vehicle.activeMonths, period.month) { chosenMonth = it }
					}
				}
				monthActivities(timeline.value?.timeline.orEmpty(), zone)
			}
			is Period.Day -> {
				stickyHeader(key = "period") {
					DayStrip(vehicle.activeMonths, day.value?.activeDays.orEmpty(), period.date ?: day.value?.date) { chosenDate = it }
				}
				day.value?.let { dayActivities(it, zone, hasCalls = network?.activityLevel == ActivityLevel.JOURNEY_CALLS) }
			}
		}
		attributions(attributions)
	}
}

/** Le jour en marge plutôt qu'en titre : un mois tient en deux écrans. */
private fun LazyListScope.monthActivities(days: List<VehicleTimeline.Day>, zone: ZoneId) {
	for (day in days) {
		itemsIndexed(day.activities) { index, activity ->
			Row(
				Modifier.padding(start = 16.dp, bottom = if (index == day.activities.lastIndex) 3.dp else 0.dp),
				verticalAlignment = Alignment.CenterVertically,
			) {
				Box(Modifier.width(34.dp).alpha(if (index == 0) 1f else 0f), Alignment.Center) { DayLabel(day.date) }
				LineActivityCard(activity, zone)
			}
		}
	}
}

private fun LazyListScope.dayActivities(day: VehicleDay, zone: ZoneId, hasCalls: Boolean) {
	items(day.journeys, { it.id }) { JourneyActivityCard(it, zone, hasDetails = hasCalls && it.hasCalls) }
	if (day.journeys.isNotEmpty()) return
	items(day.lineActivities) { LineActivityCard(it, zone) }
	if (day.lineActivities.isEmpty()) message(string(R.string.no_activity_was_recorded_on_this_day))
}

@Composable
private fun VehicleHeader(vehicle: Vehicle, zone: ZoneId) {
	val context = LocalContext.current
	Row(
		Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
		Arrangement.spacedBy(12.dp),
		Alignment.CenterVertically,
	) {
		Box(Modifier.size(48.dp).background(scheme.surfaceContainerHigh, MaterialTheme.shapes.medium), Alignment.Center) { Symbol(vehicle.type.symbol, 28.dp) }
		Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
			Text(vehicle.designation ?: vehicle.type.label, style = Type.titleMedium)
			vehicle.operator?.let { Text(string(R.string.operated_by, it.name), color = scheme.onSurfaceVariant, style = Type.bodyMedium) }
			vehicle.archivedLabel(zone)?.let { Text(it, color = scheme.onSurfaceVariant, style = Type.bodyMedium) }
		}
		vehicle.tcId?.let { tcId ->
			Image(
				painterResource(R.drawable.tc_infos), string(R.string.view_on_tc_infos),
				Modifier.size(40.dp).tappable { context.browse("https://tc-infos.fr/vehicule/$tcId") },
			)
		}
	}
}

@Composable
private fun LivePreview(center: Coordinate, line: Line?, onClick: () -> Unit) {
	val colors = line?.colors ?: LineColors()
	val context = LocalContext.current
	val density = LocalDensity.current
	val isDark = palette.isDark
	val shape = MaterialTheme.shapes.large
	var image by remember { mutableStateOf<Bitmap?>(null) }
	BoxWithConstraints(
		Modifier.padding(horizontal = 16.dp, vertical = 3.dp).fillMaxWidth().height(120.dp).clip(shape).background(scheme.surfaceContainerHigh)
			.tappable(onClick = onClick),
	) {
		val width = constraints.maxWidth
		LaunchedEffect(center, isDark, width) {
			image = mapPreview(context, center, width = (width / density.density).toInt(), height = 120, isDark)
		}
		image?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
		Box(
			Modifier.align(Alignment.Center).size(21.dp).background(Color(colors.foreground), CircleShape).padding(3.dp)
				.background(Color(colors.background), CircleShape),
		)
		Row(
			Modifier.padding(8.dp).background(scheme.surfaceContainerHigh, MaterialTheme.shapes.small).padding(horizontal = 12.dp, vertical = 6.dp),
			Arrangement.spacedBy(6.dp),
			Alignment.CenterVertically,
		) {
			Symbol(Symbols.antenna, 16.dp)
			Text(string(R.string.view_live), style = Type.labelLarge.semibold)
		}
	}
}
