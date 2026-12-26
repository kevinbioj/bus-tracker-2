package fr.kevinbioj.bustracker.journeys

import fr.kevinbioj.bustracker.stops.Departure
import fr.kevinbioj.bustracker.support.Timestamp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Ce qu'un départ dit de la desserte d'une course que personne ne suit. */
class JourneyCallsTest {
	private fun at(time: String) = Timestamp.parse("2026-12-26T$time:00+01:00")

	private fun call(order: Int, ref: String, time: String, name: String = ref) =
		Call(aimedTime = at(time), stopRef = ref, stopName = name, stopOrder = order)

	private fun departure(ref: String, time: String, expected: String? = null, name: String = ref) =
		Departure(stopRef = ref, stopName = name, aimedTime = at(time), expectedTime = expected?.let(::at), tracked = false)

	private val loop = listOf(call(0, "A", "10:00"), call(1, "B", "10:05"), call(2, "A", "10:20"))

	@Test
	fun `rang de l'arrêt dans la desserte`() {
		assertEquals(1, departure("B", "10:05").orderIn(loop))
		// Une boucle repasse au même arrêt : l'heure tranche.
		assertEquals(2, departure("A", "10:20").orderIn(loop))
		assertEquals(1, departure("autre référence", "10:05", name = "B").orderIn(loop))
		assertNull(departure("Z", "23:00").orderIn(loop))
	}

	@Test
	fun `le retard connu à l'arrêt décale les suivants, pas ceux d'avant`() {
		val calls = listOf(call(0, "A", "23:50"), call(1, "B", "23:55"), call(2, "C", "23:58"))
		val announced = calls.announcedBy(departure("B", "23:55", expected = "23:58"), boardingOrder = 1)
		assertEquals(listOf("23:50", "23:58", "00:01"), announced.map { it.departure.best.localTime })
		assertEquals(at("23:58"), announced.last().departure.aimed)
	}

	@Test
	fun `une course supprimée l'est partout, un arrêt non desservi seulement là`() {
		fun skipped(departure: Departure) = loop.announcedBy(departure, boardingOrder = 1).map { it.statusIn(false) == CallStatus.SKIPPED }
		val departure = departure("B", "10:05").copy(callStatus = CallStatus.SKIPPED)
		assertEquals(listOf(true, true, true), skipped(departure.copy(canceled = true)))
		assertEquals(listOf(false, true, false), skipped(departure))
	}
}
