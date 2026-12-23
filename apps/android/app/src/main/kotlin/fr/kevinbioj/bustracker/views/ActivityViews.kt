package fr.kevinbioj.bustracker.views

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.app.Route
import fr.kevinbioj.bustracker.app.filter
import fr.kevinbioj.bustracker.data.API
import fr.kevinbioj.bustracker.data.JourneyActivity
import fr.kevinbioj.bustracker.data.Line
import fr.kevinbioj.bustracker.data.LineActivity
import fr.kevinbioj.bustracker.data.LineAssignments
import fr.kevinbioj.bustracker.data.Vehicle
import fr.kevinbioj.bustracker.data.VehicleDay
import fr.kevinbioj.bustracker.data.VehicleTimeline
import fr.kevinbioj.bustracker.data.vehicleTitle
import fr.kevinbioj.bustracker.data.zoneOrDefault
import fr.kevinbioj.bustracker.map.mapPreview
import fr.kevinbioj.bustracker.support.APIDate
import fr.kevinbioj.bustracker.support.Coordinate
import fr.kevinbioj.bustracker.support.capitalizedFirst
import fr.kevinbioj.bustracker.ui.ActionButton
import fr.kevinbioj.bustracker.ui.ActiveEffect
import fr.kevinbioj.bustracker.ui.Branding
import fr.kevinbioj.bustracker.ui.ListRow
import fr.kevinbioj.bustracker.ui.Loading
import fr.kevinbioj.bustracker.ui.Menu
import fr.kevinbioj.bustracker.ui.MenuItem
import fr.kevinbioj.bustracker.ui.PlainSeparator
import fr.kevinbioj.bustracker.ui.Screen
import fr.kevinbioj.bustracker.ui.ShareButton
import fr.kevinbioj.bustracker.ui.Symbol
import fr.kevinbioj.bustracker.ui.Symbols
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.bold
import fr.kevinbioj.bustracker.ui.browse
import fr.kevinbioj.bustracker.ui.digits
import fr.kevinbioj.bustracker.ui.glass
import fr.kevinbioj.bustracker.ui.message
import fr.kevinbioj.bustracker.ui.palette
import fr.kevinbioj.bustracker.ui.semibold
import fr.kevinbioj.bustracker.ui.tappable
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@Composable
fun VehicleView(id: Int) {
	val model = LocalModel.current
	var vehicle by remember { mutableStateOf<Vehicle?>(null) }
	var month by remember { mutableStateOf<String?>(null) }
	var timeline by remember { mutableStateOf<VehicleTimeline?>(null) }
	var date by remember { mutableStateOf<String?>(null) }
	var day by remember { mutableStateOf<VehicleDay?>(null) }
	val network = model.catalog.network(vehicle?.networkId)
	val zone = network.zoneOrDefault

	suspend fun loadVehicle() {
		val loaded = API.tryGet<Vehicle>("vehicles", "$id") ?: return
		model.catalog.loadNetwork(loaded.networkId)
		vehicle = loaded
	}

	suspend fun loadPeriod(vehicle: Vehicle) {
		if (model.catalog.network(vehicle.networkId)?.recordsJourneys == true) {
			API.tryGet<VehicleDay>("vehicles", "$id", "day", query = listOfNotNull(date?.let { "date" to it }))?.let { day = it }
			model.catalog.ensureLines(day?.journeys.orEmpty().map { it.lineId } + day?.lineActivities.orEmpty().map { it.lineId })
		} else {
			val shown = month ?: vehicle.activeMonths?.lastOrNull() ?: return
			API.tryGet<VehicleTimeline>("vehicles", "$id", "activities", query = listOf("month" to shown))?.let { timeline = it }
			model.catalog.ensureLines(timeline?.timeline.orEmpty().flatMap { it.activities }.map { it.lineId })
		}
	}
	ActiveEffect(id) { poll(20) { loadVehicle() } }
	// À chaque nouvel état du véhicule, et dès qu'on change de période.
	ActiveEffect(vehicle, month, date) { vehicle?.let { poll(20) { loadPeriod(it) } } }

	val current = vehicle
	Screen(
		title = current?.let { vehicleTitle(it.number, it.type, model.catalog.line(it.activity.lineId)) }.orEmpty(),
		subtitle = network?.name,
		leading = { ShareButton(API.page("data/vehicles/$id")) },
		overlay = if (current == null) ({ Loading() }) else null,
		onRefresh = {
			loadVehicle()
			vehicle?.let { loadPeriod(it) }
		},
	) {
		if (current == null) return@Screen
		item(key = "header") { VehicleHeader(current) }
		val position = current.activity.position
		val markerId = current.activity.markerId
		if (position != null && markerId != null) {
			item(key = "live") { LivePreview(position, model.catalog.line(current.activity.lineId)) { model.showOnMap(Route.Journey(markerId)) } }
		}
		if (current.activeMonths.isNullOrEmpty()) {
			message("Ce véhicule n'a aucune activité enregistrée.")
		} else if (network?.recordsJourneys == true) {
			stickyHeader(key = "period") {
				DayStrip(current.activeMonths, day?.activeDays.orEmpty(), date ?: day?.date.orEmpty()) { date = it }
			}
			val loaded = day ?: return@Screen
			itemsIndexed(loaded.journeys, key = { _, journey -> journey.id }) { _, journey ->
				JourneyActivityCard(journey, zone, hasDetails = network.recordsCalls && journey.hasCalls)
			}
			if (loaded.journeys.isEmpty()) {
				items(loaded.lineActivities.size) { LineActivityCard(loaded.lineActivities[it], zone, Modifier.fillMaxWidth()) }
				if (loaded.lineActivities.isEmpty()) message("Aucune activité n'a été enregistrée ce jour.")
			}
		} else {
			stickyHeader(key = "period") {
				Box(Modifier.fillMaxWidth().background(palette.background)) {
					MonthPicker(current.activeMonths, month ?: current.activeMonths.last()) { month = it }
				}
			}
			// Le jour en marge plutôt qu'en titre : un mois tient en deux écrans.
			for (entry in timeline?.timeline.orEmpty()) {
				itemsIndexed(entry.activities) { index, activity ->
					Row(
						Modifier.padding(start = 16.dp, bottom = if (index == entry.activities.lastIndex) 3.dp else 0.dp),
						verticalAlignment = Alignment.CenterVertically,
					) {
						Column(Modifier.width(34.dp).alpha(if (index == 0) 1f else 0f), horizontalAlignment = Alignment.CenterHorizontally) {
							Text(APIDate.longLabel(entry.date, "EEE"), color = palette.secondary, style = Type.caption2)
							Text(APIDate.longLabel(entry.date, "d"), style = Type.headline.digits)
						}
						LineActivityCard(activity, zone, Modifier.weight(1f))
					}
				}
			}
		}
	}
}

private fun monthLabel(month: String) = APIDate.longLabel(month, "MMMM yyyy").capitalizedFirst()

@Composable
private fun VehicleHeader(vehicle: Vehicle) {
	val context = LocalContext.current
	Row(
		Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
		Arrangement.spacedBy(12.dp),
		Alignment.CenterVertically,
	) {
		Box(Modifier.size(48.dp).background(palette.fill, RoundedCornerShape(12.dp)), Alignment.Center) { Symbol(vehicle.type.symbol, 28.dp) }
		Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
			Text(vehicle.designation ?: vehicle.type.label, style = Type.headline)
			vehicle.operator?.let { Text("Opéré par ${it.name}", color = palette.secondary, style = Type.subheadline) }
			vehicle.archivedAt?.let(APIDate::parse)?.let {
				Text("Archivé le ${APIDate.format(it, "dd/MM/yyyy")}", color = palette.secondary, style = Type.subheadline)
			}
		}
		vehicle.tcId?.let { tcId ->
			Image(
				painterResource(R.drawable.tc_infos), "Voir sur TC-Infos",
				Modifier.size(40.dp).tappable { context.browse("https://tc-infos.fr/vehicule/$tcId") },
			)
		}
	}
}

/** Vignette de l'endroit où roule le véhicule ; la toucher l'ouvre sur la carte. */
@Composable
private fun LivePreview(position: Vehicle.Activity.Position, line: Line?, onClick: () -> Unit) {
	val context = LocalContext.current
	val density = LocalDensity.current
	val isDark = palette.isDark
	val shape = RoundedCornerShape(14.dp)
	var image by remember { mutableStateOf<Bitmap?>(null) }
	BoxWithConstraints(
		Modifier.padding(horizontal = 16.dp, vertical = 3.dp).fillMaxWidth().height(120.dp).clip(shape).background(palette.fill)
			.tappable(onClick = onClick),
	) {
		val width = constraints.maxWidth
		LaunchedEffect(position, isDark, width) {
			val center = Coordinate(position.latitude, position.longitude)
			image = mapPreview(context, center, width = (width / density.density).toInt(), height = 120, isDark)
		}
		image?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
		Box(
			Modifier.align(Alignment.Center).size(21.dp).background(line?.foreground ?: Color.White, CircleShape).padding(3.dp)
				.background(line?.background ?: Color.Black, CircleShape),
		)
		Row(
			Modifier.padding(8.dp).glass(CircleShape, backdrop = null).padding(horizontal = 10.dp, vertical = 6.dp),
			Arrangement.spacedBy(6.dp),
			Alignment.CenterVertically,
		) {
			Symbol(Symbols.live, 16.dp)
			Text("Voir en direct", style = Type.footnote.semibold)
		}
	}
}

/** Mois affiché, entre les flèches vers ses voisins ; le toucher les liste tous. */
@Composable
private fun MonthPicker(months: List<String>, selection: String, onSelect: (String) -> Unit) {
	val index = months.indexOf(selection)
	var isOpen by remember { mutableStateOf(false) }
	Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
		Step(Symbols.previous, "Mois précédent", months.getOrNull(index - 1), onSelect)
		Box {
			Text(
				monthLabel(selection), Modifier.tappable { isOpen = true }.padding(8.dp), palette.accent, style = Type.headline,
			)
			Menu(isOpen, { isOpen = false }) {
				Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
					for (month in months.asReversed()) {
						MenuItem(monthLabel(month), isChecked = month == selection) {
							isOpen = false
							onSelect(month)
						}
					}
				}
			}
		}
		Step(Symbols.next, "Mois suivant", months.getOrNull(index + 1).takeIf { index >= 0 }, onSelect)
	}
}

@Composable
private fun Step(symbol: ImageVector, title: String, target: String?, onSelect: (String) -> Unit) {
	Box(
		Modifier.size(40.dp, 36.dp).tappable(isEnabled = target != null, ticks = true) { target?.let(onSelect) }.semantics { contentDescription = title },
		Alignment.Center,
	) { Symbol(symbol, 30.dp, if (target != null) palette.accent else palette.tertiary) }
}

/** Jours du mois où il s'est passé quelque chose, à faire défiler du pouce. */
@Composable
private fun DayStrip(months: List<String>, activeDays: List<String>, selection: String, onSelect: (String) -> Unit) {
	val state = rememberLazyListState()
	val density = LocalDensity.current
	LaunchedEffect(activeDays) {
		// Au changement de mois, le premier n'est pas forcément un jour actif.
		if (activeDays.isNotEmpty() && selection !in activeDays) onSelect(activeDays.last())
	}
	Column(
		Modifier.fillMaxWidth().background(palette.background).padding(vertical = 6.dp),
		Arrangement.spacedBy(4.dp),
	) {
		MonthPicker(months, selection.take(7)) { month -> if (!selection.startsWith(month)) onSelect("$month-01") }
		BoxWithConstraints {
			val width = constraints.maxWidth
			LaunchedEffect(activeDays, selection) {
				val index = activeDays.indexOf(selection)
				if (index >= 0) state.animateScrollToItem(index, -(width - with(density) { 44.dp.roundToPx() }) / 2)
			}
			LazyRow(state = state, contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
				items(activeDays.size, { activeDays[it] }) { index ->
					val day = activeDays[index]
					val isSelected = day == selection
					val color = if (isSelected) Color.White else palette.label
					Column(
						Modifier.size(44.dp, 46.dp).clip(RoundedCornerShape(10.dp)).background(if (isSelected) Branding else palette.fill)
							.tappable { onSelect(day) },
						Arrangement.spacedBy(1.dp, Alignment.CenterVertically),
						Alignment.CenterHorizontally,
					) {
						Text(APIDate.longLabel(day, "EEE"), color = color, style = Type.caption2)
						Text(APIDate.longLabel(day, "d"), color = color, style = Type.headline.digits)
					}
				}
			}
		}
	}
}

@Composable
private fun LineActivityCard(activity: LineActivity, zone: ZoneId, modifier: Modifier) {
	val model = LocalModel.current
	val navigate = LocalNavigate.current
	val line = model.catalog.line(activity.lineId)
	val isOngoing = APIDate.parse(activity.updatedAt)?.let { Duration.between(it, Instant.now()).seconds < 600 } ?: false
	Box(modifier) {
		ColoredCard(line, minHeight = 38.dp, gap = 4.dp, radius = 9.dp, onClick = { navigate(Route.Line(activity.lineId)) }) {
			Box(Modifier.widthIn(min = 44.dp), Alignment.Center) { LineBadge(line, 28.dp, 70.dp) }
			Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
				if (isOngoing) {
					Text("depuis", style = Type.body)
				} else {
					Text(APIDate.time(activity.startedAt, zone), style = Type.body.bold.digits)
					Symbol(Symbols.arrow, 18.dp)
				}
				Text(APIDate.time(if (isOngoing) activity.startedAt else activity.updatedAt, zone), style = Type.body.bold.digits)
			}
		}
	}
}

@Composable
private fun JourneyActivityCard(journey: JourneyActivity, zone: ZoneId, hasDetails: Boolean) {
	val model = LocalModel.current
	val navigate = LocalNavigate.current
	val line = model.catalog.line(journey.lineId)
	ColoredCard(
		line, minHeight = 54.dp, gap = 4.dp, radius = 9.dp,
		onClick = { navigate(if (hasDetails) Route.JourneyActivity(journey.id) else Route.Line(journey.lineId)) },
	) {
		Column(Modifier.widthIn(min = 48.dp), Arrangement.spacedBy(1.dp), Alignment.CenterHorizontally) {
			LineBadge(line, 28.dp, 70.dp)
			journey.direction?.let { Text(if (it == "OUTBOUND") "Aller" else "Retour", style = Type.caption2) }
		}
		Column(Modifier.weight(1f).padding(vertical = 5.dp)) {
			for (endpoint in listOf(journey.origin, journey.terminus)) {
				Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
					Text(APIDate.time(endpoint.aimedTime, zone), style = Type.subheadline.bold.digits)
					Text(endpoint.name ?: "Arrêt inconnu", style = Type.subheadline, maxLines = 1, overflow = TextOverflow.Ellipsis)
				}
			}
			Row(Modifier.alpha(0.85f), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
				Symbol(Symbols.eye, 14.dp)
				val start = APIDate.time(journey.startedAt, zone)
				val seen = if (journey.ongoing) "Vu depuis $start" else "Vu de $start à ${APIDate.time(journey.updatedAt, zone)}"
				Text(seen + journey.voitureNumber?.let { " · voiture $it" }.orEmpty(), style = Type.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
			}
		}
	}
}

/** Passages observés d'une course : prévu contre réel. */
@Composable
fun JourneyActivityView(id: Int) {
	val model = LocalModel.current
	var journey by remember { mutableStateOf<JourneyActivity?>(null) }
	val line = model.catalog.line(journey?.lineId)
	val zone = model.catalog.network(line?.networkId).zoneOrDefault
	ActiveEffect(id) { poll(20) { API.tryGet<JourneyActivity>("journey-activities", "$id")?.let { journey = it } } }

	Screen(
		title = if (journey == null) "Course" else journey?.terminus?.name ?: "Course",
		subtitle = line?.label,
		overlay = if (journey == null) ({ Loading() }) else null,
	) {
		val loaded = journey ?: return@Screen
		stickyHeader {
			Row(Modifier.fillMaxWidth().background(palette.background).padding(horizontal = 16.dp, vertical = 8.dp)) {
				Text("Arrêt", Modifier.weight(1f), palette.secondary, style = Type.subheadline.semibold)
				Text("Prévu", color = palette.secondary, style = Type.subheadline.semibold)
				Text("Réel", Modifier.width(60.dp), palette.secondary, style = Type.subheadline.semibold, textAlign = TextAlign.End)
			}
		}
		val calls = loaded.calls.orEmpty()
		items(calls.size, { calls[it].order }) { index ->
			val call = calls[index]
			val isSkipped = call.isSkipped
			Column {
				ListRow(minHeight = 44.dp, horizontalPadding = 16.dp, spacing = 8.dp) {
					Text(
						call.stopName, Modifier.weight(1f), style = Type.subheadline,
						textDecoration = TextDecoration.LineThrough.takeIf { isSkipped },
					)
					Text(APIDate.time(call.aimedTime, zone), color = palette.secondary, style = Type.subheadline.digits)
					Text(
						if (isSkipped) "Supp." else APIDate.time(call.realTime, zone), Modifier.width(52.dp),
						if (isSkipped) palette.cancelled else if (call.realTime == null) palette.secondary else palette.onTime,
						style = Type.subheadline.bold.digits, textAlign = TextAlign.End,
					)
				}
				PlainSeparator()
			}
		}
	}
}

@Composable
fun LineView(id: Int) {
	val model = LocalModel.current
	val navigate = LocalNavigate.current
	var line by remember { mutableStateOf<Line?>(null) }
	var date by remember { mutableStateOf<String?>(null) }
	var assignments by remember { mutableStateOf<LineAssignments?>(null) }
	val network = model.catalog.network(line?.networkId)
	val zone = network.zoneOrDefault

	ActiveEffect(line?.networkId) { line?.networkId?.let { model.catalog.loadNetwork(it) } }
	ActiveEffect(id, date) {
		if (line == null) {
			// Pas le référentiel : seule cette réponse donne les mois et la date de service.
			val loaded = API.tryGet<Line>("lines", "$id") ?: return@ActiveEffect
			line = loaded
			if (date == null) date = loaded.latestServiceDate ?: LocalDate.now().toString()
		}
		val day = date ?: return@ActiveEffect
		poll(20) {
			API.tryGet<LineAssignments>("lines", "$id", "vehicle-assignments", query = listOf("date" to day))?.let { assignments = it }
		}
	}

	val current = line
	Screen(
		title = current?.label.orEmpty(),
		leading = { ShareButton(API.page("data/lines/$id")) },
		overlay = if (current == null) ({ Loading() }) else null,
	) {
		if (current == null) return@Screen
		item(key = "card") {
			ColoredCard(current, spacing = 14.dp) {
				LineBadge(current, 44.dp, 110.dp)
				Column {
					Text(current.label, style = Type.title3.bold)
					Text(network?.name.orEmpty(), style = Type.subheadline)
				}
			}
		}
		val filter = current.filter
		if (current.isActive && filter != null) {
			item(key = "map") {
				Box(Modifier.padding(horizontal = 16.dp, vertical = 5.dp)) {
					ActionButton("Voir sur la carte", Symbols.mapOutline, Modifier.fillMaxWidth()) { model.showOnMap(filter) }
				}
			}
		}
		stickyHeader(key = "days") {
			Box(Modifier.background(palette.background).padding(top = 16.dp)) {
				DayStrip(current.activeMonths.orEmpty(), assignments?.activeDays.orEmpty(), date.orEmpty()) { date = it }
			}
		}
		val vehicles = assignments?.vehicles ?: return@Screen
		if (vehicles.isEmpty()) message("Aucun véhicule n'a été observé sur cette ligne à cette date.")
		items(vehicles.size, { vehicles[it].id }) { index ->
			val assignment = vehicles[index]
			Column {
				ListRow({ navigate(Route.Vehicle(assignment.id)) }, hasChevron = true, minHeight = 62.dp, horizontalPadding = 16.dp) {
					Text(assignment.number, Modifier.widthIn(min = 58.dp), style = Type.headline.digits)
					Column(Modifier.weight(1f), Arrangement.spacedBy(1.dp)) {
						assignment.designation?.let { Text(it, style = Type.subheadline, maxLines = 1, overflow = TextOverflow.Ellipsis) }
						val ranges = assignment.activities.joinToString(", ") { range ->
							val start = APIDate.time(range.startedAt, zone)
							range.endedAt?.let { "$start → ${APIDate.time(it, zone)}" } ?: "depuis $start"
						}
						Text(ranges, color = palette.secondary, style = Type.caption.digits)
					}
				}
				PlainSeparator()
			}
		}
	}
}
