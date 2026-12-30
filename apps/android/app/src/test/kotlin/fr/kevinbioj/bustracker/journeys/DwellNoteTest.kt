package fr.kevinbioj.bustracker.journeys

import fr.kevinbioj.bustracker.catalog.VehicleType
import fr.kevinbioj.bustracker.support.InterfaceLanguage
import fr.kevinbioj.bustracker.support.json
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

@RunWith(Parameterized::class)
class DwellNoteTest(folder: String, private val expected: Expected) {
	class Expected(
		val platform: String, val pier: String, val quay: String, val stop: String,
		val now: String, val oneMinute: String, val threeMinutes: String,
	)

	@get:Rule
	val language = InterfaceLanguage(folder)

	private fun note(type: VehicleType?, now: String, aimedArrival: String = "14:05"): String? {
		val call = json.decodeFromString<Call>(
			"""{"aimedTime":"2026-12-23T14:10:00Z","expectedTime":"2026-12-23T14:12:00Z","aimedArrivalTime":"2026-12-23T$aimedArrival:00Z",
			"expectedArrivalTime":"2026-12-23T14:08:00Z","stopRef":"s","stopName":"n","stopOrder":1,"callStatus":"SCHEDULED"}""",
		)
		return CallState(call, type, isAdded = false, isCurrent = true, isLast = false, now = Instant.parse("2026-12-23T${now}Z")).note
	}

	private fun place(type: VehicleType?) = when (type) {
		VehicleType.RAIL, VehicleType.SUBWAY -> expected.platform
		VehicleType.FERRY -> expected.pier
		VehicleType.TRAMWAY, VehicleType.FUNICULAR -> expected.quay
		else -> expected.stop
	}

	@Test
	fun `le lieu du stationnement dépend du type de ligne`() {
		for (type in VehicleType.entries + null) {
			assertEquals(place(type), note(type, "14:09:00", aimedArrival = "14:10"))
			assertEquals("${place(type)}, ${expected.threeMinutes}", note(type, "14:09:00"))
			assertEquals("${place(type)}, ${expected.oneMinute}", note(type, "14:10:30"))
			assertEquals("${place(type)}, ${expected.now}", note(type, "14:11:30"))
		}
	}

	companion object {
		@JvmStatic
		@Parameterized.Parameters(name = "{0}")
		fun languages() = listOf(
			arrayOf("values", Expected("À quai", "À quai", "À quai", "À l'arrêt", "départ imminent", "départ dans 1 minute", "départ dans 3 minutes")),
			arrayOf("values-en", Expected("At platform", "At stop", "At stop", "At stop", "departing now", "departing in 1 minute", "departing in 3 minutes")),
			arrayOf(
				"values-de",
				Expected("Am Bahnsteig", "Am Anleger", "An der Haltestelle", "An der Haltestelle", "Abfahrt sofort", "Abfahrt in 1 Minute", "Abfahrt in 3 Minuten"),
			),
		)
	}
}
