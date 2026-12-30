package fr.kevinbioj.bustracker.journeys

import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.support.interfaceLocale
import fr.kevinbioj.bustracker.support.string
import java.text.NumberFormat
import java.util.Currency
import kotlinx.serialization.Serializable

@Serializable
data class JourneyFares(val zones: List<Zone> = emptyList(), val calls: List<CallZones> = emptyList(), val fares: List<Fare> = emptyList()) {
	@Serializable
	data class Zone(val id: String, val name: String)

	@Serializable
	data class CallZones(val stopOrder: Int, val zoneIds: List<String> = emptyList())

	@Serializable
	data class Media(val type: String, val name: String? = null, val amount: Double)

	@Serializable
	data class Fare(
		val from: String? = null,
		val to: String? = null,
		val bothWays: Boolean = false,
		val name: String,
		val amount: Double,
		val currency: String,
		val media: List<Media> = emptyList(),
	) {
		internal fun links(origin: List<String>, destination: List<String>): Boolean = from.isIn(origin) && to.isIn(destination)

		private fun String?.isIn(zoneIds: List<String>): Boolean = if (this == null) zoneIds.isEmpty() else this in zoneIds

		fun label(amount: Double = this.amount): String = amount.price(currency)
	}

	fun zoneIds(stopOrder: Int): List<String> = calls.firstOrNull { it.stopOrder == stopOrder }?.zoneIds.orEmpty()

	fun range(boardingOrder: Int? = null): PriceRange? {
		val currency = fares.firstOrNull()?.currency ?: return null
		val amounts = boardingOrder?.let(::amountsFrom).orEmpty().ifEmpty { fares.map { it.amount } }
		return PriceRange(amounts.min(), amounts.max(), currency)
	}

	private fun amountsFrom(stopOrder: Int): List<Double> {
		val origin = zoneIds(stopOrder)
		return calls.filter { it.stopOrder > stopOrder }.mapNotNull { call ->
			fares.filter { it.links(origin, call.zoneIds) || it.bothWays && it.links(call.zoneIds, origin) }.minOfOrNull { it.amount }
		}
	}
}

data class PriceRange(val lower: Double, val upper: Double, val currency: String) {
	val label: String
		get() {
			if (lower == upper) return upper.price(currency)
			val digits = if (lower % 1 == 0.0 && upper % 1 == 0.0) 0 else 2
			val highest = upper.formatted(currency, digits)
			return if (highest.first().isDigit()) "${lower.formatted(null, digits)}–$highest"
			else "${lower.formatted(currency, digits)}–${upper.formatted(null, digits)}"
		}
}

private fun Double.price(currency: String): String = if (this == 0.0) string(R.string.free) else formatted(currency, 2)

private fun Double.formatted(currency: String?, digits: Int): String {
	val format = if (currency == null) NumberFormat.getNumberInstance(interfaceLocale) else NumberFormat.getCurrencyInstance(interfaceLocale)
	if (currency != null) format.currency = Currency.getInstance(currency)
	format.minimumFractionDigits = digits
	format.maximumFractionDigits = digits
	return format.format(this)
}
