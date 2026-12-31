package fr.kevinbioj.bustracker.widget

import android.util.SizeF
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.catalog.LineBadge
import fr.kevinbioj.bustracker.catalog.LineLabelBadgeWidth
import fr.kevinbioj.bustracker.stops.StopResult
import fr.kevinbioj.bustracker.stops.distanceLabel
import fr.kevinbioj.bustracker.support.retry
import fr.kevinbioj.bustracker.support.string
import fr.kevinbioj.bustracker.ui.ActiveEffect
import fr.kevinbioj.bustracker.ui.ListRow
import fr.kevinbioj.bustracker.ui.Loading
import fr.kevinbioj.bustracker.ui.PrimaryButton
import fr.kevinbioj.bustracker.ui.RowLabel
import fr.kevinbioj.bustracker.ui.RowSymbol
import fr.kevinbioj.bustracker.ui.Screen
import fr.kevinbioj.bustracker.ui.Search
import fr.kevinbioj.bustracker.ui.StackHost
import fr.kevinbioj.bustracker.ui.Symbol
import fr.kevinbioj.bustracker.ui.Symbols
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.Unavailable
import fr.kevinbioj.bustracker.ui.message
import fr.kevinbioj.bustracker.ui.rememberNow
import fr.kevinbioj.bustracker.ui.scheme
import fr.kevinbioj.bustracker.ui.section
import fr.kevinbioj.bustracker.ui.semibold
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class SetupStep { STOP, OPTIONS }

@Composable
fun WidgetSetupView(setup: WidgetSetup, onSave: (WidgetConfiguration) -> Unit) {
	var path by remember { mutableStateOf(listOf(if (setup.isNew) SetupStep.STOP else SetupStep.OPTIONS)) }
	LaunchedEffect(Unit) {
		launch { retry(seconds = 5) { setup.loadNetworks() } }
		launch { retry(seconds = 5) { setup.loadStop() } }
	}
	LaunchedEffect(setup.location.isAuthorized) { setup.locate() }
	val showStops = { path = if (path.first() == SetupStep.STOP) listOf(SetupStep.STOP) else path + SetupStep.STOP }
	StackHost(path, onBack = { path = path.dropLast(1) }) { step ->
		when (step) {
			SetupStep.STOP -> StopPicker(setup) { stop ->
				setup.choose(stop)
				path = if (path.first() == SetupStep.STOP) listOf(SetupStep.STOP, SetupStep.OPTIONS) else listOf(SetupStep.OPTIONS)
			}
			SetupStep.OPTIONS -> OptionsScreen(setup, showStops, onSave)
		}
	}
}

@Composable
private fun StopPicker(setup: WidgetSetup, onChoose: (StopResult) -> Unit) {
	val scope = rememberCoroutineScope()
	var query by remember { mutableStateOf("") }
	var favorites by remember { mutableStateOf<List<StopResult>?>(null) }
	var nearby by remember { mutableStateOf(emptyList<StopResult>()) }
	var results by remember { mutableStateOf<List<StopResult>?>(null) }
	val position = setup.position
	ActiveEffect(position) { favorites = retry(seconds = 5) { setup.favorites() } }
	ActiveEffect(position) { nearby = setup.nearby() }
	ActiveEffect(query, position) {
		if (query.isBlank()) {
			results = null
		} else {
			delay(250)
			results = setup.search(query)
		}
	}
	val isSearching = query.isNotBlank()
	val hasSuggestions = !favorites.isNullOrEmpty() || nearby.isNotEmpty() || !setup.location.isAuthorized
	val row = @Composable { stop: StopResult -> StopRow(setup, stop) { onChoose(stop) } }
	Screen(
		title = string(R.string.choose_a_stop),
		isGrouped = true,
		search = Search(query, string(R.string.search_for_a_stop)) { query = it },
		overlay = if (!isSearching && !hasSuggestions && favorites != null) {
			{ Unavailable(string(R.string.search_for_a_stop), Symbols.search) }
		} else {
			null
		},
	) {
		if (isSearching) {
			section(items = results.orEmpty(), key = { it.ref }, row = row)
			when (results?.size) {
				null -> item { Loading() }
				0 -> message(string(R.string.no_stop_matches_this_search))
			}
			return@Screen
		}
		section(string(R.string.favorite_stops), items = favorites.orEmpty(), key = { it.ref }, row = row)
		section(string(R.string.nearby_stops), items = nearby, key = { it.ref }, row = row)
		if (!setup.location.isAuthorized) {
			section(
				string(R.string.nearby_stops),
				rows = arrayOf({
					ListRow({ scope.launch { if (setup.location.authorize()) setup.locate() } }) {
						RowSymbol(Symbols.locationFilled)
						RowLabel(string(R.string.around_me))
					}
				}),
			)
		}
	}
}

private const val MaximumNetworksLength = 36

private fun WidgetSetup.origin(stop: StopResult): String? {
	val names = stop.networks.mapNotNull { networks[it.id]?.name }
	val all = names.joinToString(", ")
	val shown = if (names.size > 1 && all.length > MaximumNetworksLength) "${names.first()} +${names.size - 1}" else all
	return listOfNotNull(shown.ifEmpty { null }, distanceTo(stop)?.let(::distanceLabel)).joinToString(" · ").ifEmpty { null }
}

@Composable
private fun StopRow(setup: WidgetSetup, stop: StopResult, trailing: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
	ListRow(onClick) {
		Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
			Text(stop.name, style = Type.bodyLarge.semibold)
			setup.origin(stop)?.let { Text(it, color = scheme.onSurfaceVariant, style = Type.bodySmall) }
			FlowRow(Modifier.padding(top = 6.dp), Arrangement.spacedBy(4.dp), Arrangement.spacedBy(4.dp)) {
				for (served in stop.networks.flatMap { it.lines }.distinctBy { it.line.id }) LineBadge(served.line, 22.dp, 72.dp)
			}
		}
		trailing?.invoke()
	}
}

@Composable
private fun OptionsScreen(setup: WidgetSetup, onChangeStop: () -> Unit, onSave: (WidgetConfiguration) -> Unit) {
	val stop = setup.stop
	var choices by remember { mutableStateOf<List<LineChoice>?>(null) }
	ActiveEffect(stop?.ref) { choices = stop?.let { setup.choices(it) } }
	val configuration = setup.configuration
	val showsNetworks = (stop?.networks?.size ?: 0) > 1
	Screen(
		title = string(if (setup.kind == WidgetKind.STOP) R.string.widget_stop else R.string.widget_line),
		isGrouped = true,
		header = { Preview(setup, configuration) },
		footer = {
			PrimaryButton(
				string(if (setup.isNew) R.string.add_the_widget else R.string.save),
				Modifier.padding(horizontal = 16.dp, vertical = 12.dp).fillMaxWidth(), isEnabled = configuration != null,
			) { configuration?.let(onSave) }
		},
	) {
		section(
			string(R.string.stop),
			rows = arrayOf({
				if (stop != null) {
					StopRow(setup, stop, { Symbol(Symbols.next, 24.dp, scheme.onSurfaceVariant) }, onChangeStop)
				} else {
					ListRow(onChangeStop) { RowLabel(string(R.string.choose_a_stop)) }
				}
			}),
		)
		val lines = choices
		if (lines == null) {
			item { Loading() }
		} else if (setup.kind == WidgetKind.STOP) {
			section(string(R.string.lines), string(R.string.widget_all_lines), lines, key = { it.direction?.id ?: it.line.id }) { choice ->
				DirectionRow(setup, choice, setup.networks[choice.networkId]?.name.takeIf { showsNetworks })
			}
		} else {
			section(string(R.string.choose_a_line), items = lines, key = { it.line.id }) { choice ->
				LineRow(setup, choice, setup.networks[choice.networkId]?.name.takeIf { showsNetworks })
			}
		}
	}
}

@Composable
private fun DirectionRow(setup: WidgetSetup, choice: LineChoice, network: String?) {
	val direction = choice.direction ?: return
	val isChosen = setup.isChosen(direction)
	ListRow({ setup.toggle(direction) }, ticks = true, role = Role.Checkbox) {
		Row(
			Modifier.weight(1f).semantics { toggleableState = ToggleableState(isChosen) }, Arrangement.spacedBy(12.dp),
			Alignment.CenterVertically,
		) { ChoiceLabel(choice, direction.label, network) }
		Checkbox(isChosen, onCheckedChange = null)
	}
}

@Composable
private fun LineRow(setup: WidgetSetup, choice: LineChoice, network: String?) {
	val isChosen = setup.line == choice.line.id
	ListRow({ setup.line = choice.line.id }, ticks = true, role = Role.RadioButton) {
		Row(Modifier.weight(1f).semantics { selected = isChosen }, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
			ChoiceLabel(choice, choice.line.label, network)
		}
		RadioButton(isChosen, onClick = null)
	}
}

@Composable
private fun ChoiceLabel(choice: LineChoice, title: String, network: String?) {
	Box(Modifier.widthIn(min = LineLabelBadgeWidth)) { LineBadge(choice.line, 26.dp, 72.dp) }
	Column {
		Text(title, style = Type.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
		if (network != null) Text(network, color = scheme.onSurfaceVariant, style = Type.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
	}
}

private val PreviewHeight = 158.dp

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Preview(setup: WidgetSetup, configuration: WidgetConfiguration?) {
	val views = setup.widgets.views
	val now by rememberNow()
	var content by remember { mutableStateOf<WidgetContent?>(null) }
	ActiveEffect(configuration) {
		if (configuration == null) return@ActiveEffect
		delay(150)
		content = setup.widgets.preview(setup.kind, configuration)
	}
	val description = string(R.string.preview)
	Box(
		Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth()
			.background(scheme.surfaceContainerHighest, RoundedCornerShape(28.dp)).padding(16.dp)
			.clearAndSetSemantics { contentDescription = description },
		Alignment.Center,
	) {
		BoxWithConstraints(Modifier.widthIn(max = 420.dp).fillMaxWidth().height(PreviewHeight)) {
			val size = SizeF(maxWidth.value, maxHeight.value)
			val shown = content
			if (shown == null) {
				Box(Modifier.matchParentSize(), Alignment.Center) { LoadingIndicator(Modifier.size(48.dp)) }
			} else {
				val moment = remember(now, shown) { setup.widgets.moment(now) }
				AndroidView(
					factory = ::FrameLayout,
					modifier = Modifier.matchParentSize(),
					update = { frame ->
						val picture = views.build(setup.kind, shown, moment, listOf(size), actions = null)
						frame.removeAllViews()
						frame.addView(picture.apply(frame.context, frame))
					},
				)
			}
		}
	}
}
