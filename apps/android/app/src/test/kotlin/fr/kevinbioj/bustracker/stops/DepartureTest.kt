package fr.kevinbioj.bustracker.stops

import fr.kevinbioj.bustracker.journeys.Call
import fr.kevinbioj.bustracker.support.Timestamp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DepartureTest {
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
	fun `le retard décale l'heure des arrêts suivants`() {
		val delay = departure("A", "23:55", expected = "23:58").delay!!
		val call = call(1, "B", "23:58").delayedBy(delay)
		assertEquals("00:01", call.departure.best.localTime)
		assertEquals(at("23:58"), call.departure.aimed)
	}
}
