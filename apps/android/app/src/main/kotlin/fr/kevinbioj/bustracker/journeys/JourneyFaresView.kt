package fr.kevinbioj.bustracker.journeys

import android.icu.text.ListFormatter
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.catalog.Line
import fr.kevinbioj.bustracker.support.interfaceLocale
import fr.kevinbioj.bustracker.support.string
import fr.kevinbioj.bustracker.ui.ActionButton
import fr.kevinbioj.bustracker.ui.ListRow
import fr.kevinbioj.bustracker.ui.RowLabel
import fr.kevinbioj.bustracker.ui.RowSymbol
import fr.kevinbioj.bustracker.ui.Screen
import fr.kevinbioj.bustracker.ui.SectionHeader
import fr.kevinbioj.bustracker.ui.Symbol
import fr.kevinbioj.bustracker.ui.Symbols
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.digits
import fr.kevinbioj.bustracker.ui.scheme
import fr.kevinbioj.bustracker.ui.section
import java.time.Instant
import kotlin.math.max
import kotlin.math.min

private const val WALLET_PACKAGE = "com.google.android.apps.walletnfcrel"

@Composable
fun JourneyFaresView(fares: JourneyFares, calls: List<Call>, line: Line?) {
	val context = LocalContext.current
	val wallet = remember { context.packageManager.getLaunchIntentForPackage(WALLET_PACKAGE) }
	val methods = remember(fares) { fares.paymentMethods() }
	val groups = remember(fares, calls) { fares.group(calls) }
	val now = remember { Instant.now() }

	val list = rememberLazyListState()

	Screen(string(R.string.fares), state = list) {
		section(string(R.string.prices), items = fares.fares, key = null) { FareRow(it, fares) }
		section(string(R.string.payment_methods), items = methods, key = null) { PaymentRow(it) }
		if (wallet != null && methods.any { it.type == "BANK_CARD" }) {
			item(key = "wallet") {
				ActionButton(string(R.string.open_google_wallet), Symbols.wallet, Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 12.dp)) {
					context.startActivity(wallet)
				}
			}
		}
		if (groups.isNotEmpty()) item { SectionHeader(string(R.string.fare_zones)) }
		for ((zoneIds, stops) in groups) {
			val key = "zone/${stops.first().stopOrder}"
			item(key) {
				Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(end = 16.dp)) {
					Column(Modifier.weight(1f)) {
						for (call in stops) {
							val isFirst = call.stopOrder == calls.first().stopOrder
							val isLast = call.stopOrder == calls.last().stopOrder
							val state = CallState(call, line?.type, isAdded = false, isCurrent = false, isLast = isLast, now = now)
							CallRow(state, line, isFirst, hasPrevious = !isFirst, format = null, fade = CallFade(0, 0))
						}
					}
					ZoneBand(fares.zoneName(zoneIds), list, key)
				}
			}
		}
	}
}

@Composable
private fun FareRow(fare: JourneyFares.Fare, fares: JourneyFares) {
	ListRow {
		Column(Modifier.weight(1f)) {
			if (fares.zones.isEmpty()) {
				Text(string(R.string.whole_trip), style = Type.bodyLarge)
			} else if (fare.from == fare.to) {
				Text(fares.zoneTitle(fare.from), style = Type.bodyLarge)
			} else {
				Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
					Text(fares.zoneName(fare.from), style = Type.bodyLarge)
					if (fare.bothWays) Symbol(Symbols.bothWays, 18.dp, scheme.onSurface, Modifier.rotate(90f)) else Symbol(Symbols.arrow, 18.dp, scheme.onSurface)
					Text(fares.zoneName(fare.to), style = Type.bodyLarge)
				}
			}
			Text(fare.name, color = scheme.onSurfaceVariant, style = Type.bodyMedium)
		}
		Text(fare.label(), style = Type.titleMedium.digits)
	}
}

@Composable
private fun PaymentRow(method: PaymentMethod) {
	ListRow {
		RowSymbol(method.symbol)
		RowLabel(method.name ?: method.label, method.restriction?.let { string(R.string.only_at, it) })
		if (method.ownPrice != null) Text(method.ownPrice, style = Type.titleMedium.digits)
	}
}

@Composable
private fun ZoneBand(name: String, list: LazyListState, key: String) {
	Row(Modifier.width(96.dp).fillMaxHeight(), Arrangement.spacedBy(10.dp)) {
		Box(Modifier.width(2.dp).fillMaxHeight().padding(vertical = 5.dp).background(scheme.outlineVariant, CircleShape))
		var height by remember { mutableIntStateOf(0) }
		Text(
			name,
			Modifier.onSizeChanged { height = it.height }.graphicsLayer {
				val item = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key } ?: return@graphicsLayer
				val top = max(0, -item.offset)
				val bottom = min(item.size, list.layoutInfo.viewportEndOffset - item.offset)
				translationY = ((top + bottom - height) / 2f).coerceIn(0f, max(0, item.size - height).toFloat())
			},
			scheme.onSurfaceVariant, style = Type.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis,
		)
	}
}

private fun JourneyFares.zoneName(id: String?): String = zones.firstOrNull { it.id == id }?.name ?: string(R.string.other_stops)

private fun JourneyFares.zoneTitle(id: String?): String {
	val name = zones.firstOrNull { it.id == id }?.name
	return if (name == null || name.contains("zone", ignoreCase = true)) zoneName(id) else string(R.string.zone_name, name)
}

private fun JourneyFares.zoneName(ids: List<String>): String = if (ids.isEmpty()) zoneName(null) else ids.joinToString(" / ") { zoneName(it) }

private class PaymentMethod(val type: String, val name: String?, val ownPrice: String?, val restriction: String?) {
	val symbol: ImageVector
		get() = when (type) {
			"TRANSIT_CARD" -> Symbols.transitCard
			"BANK_CARD" -> Symbols.bankCard
			"APP" -> Symbols.smartphone
			else -> Symbols.ticket
		}

	val label: String
		get() = when (type) {
			"PAPER" -> string(R.string.paper_ticket)
			"TRANSIT_CARD" -> string(R.string.transit_card)
			"BANK_CARD" -> string(R.string.contactless_bank_card)
			"APP" -> string(R.string.mobile_app)
			else -> string(R.string.cash)
		}
}

private fun JourneyFares.paymentMethods(): List<PaymentMethod> {
	val paid = fares.filter { it.amount > 0 }
	return paid.flatMap { it.media }.distinctBy { it.type to it.name }.map { media ->
		fun JourneyFares.Fare.accepted() = this.media.filter { it.type == media.type && it.name == media.name }
		val accepting = paid.filter { it.accepted().isNotEmpty() }
		val own = accepting.flatMap { fare -> fare.accepted().filter { it.amount != fare.amount }.map { fare.label(it.amount) } }.distinct()
		PaymentMethod(
			media.type, media.name, own.joinToString(" / ").ifEmpty { null },
			if (accepting.size == paid.size) null else ListFormatter.getInstance(interfaceLocale).format(accepting.map { it.label() }.distinct()),
		)
	}
}

private fun JourneyFares.group(calls: List<Call>): List<Pair<List<String>, List<Call>>> {
	if (zones.isEmpty()) return emptyList()
	return calls.fold(emptyList()) { groups, call ->
		val zoneIds = zoneIds(call.stopOrder)
		val last = groups.lastOrNull()
		if (last?.first == zoneIds) groups.dropLast(1) + (zoneIds to last.second + call) else groups + (zoneIds to listOf(call))
	}
}
