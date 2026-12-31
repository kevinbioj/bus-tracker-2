package fr.kevinbioj.bustracker.journeys

import fr.kevinbioj.bustracker.support.json
import org.junit.Assert.assertEquals
import org.junit.Test

class JourneyFaresTest {
	private val fares = json.decodeFromString<JourneyFares>(
		"""
		{
			"zones": [{ "id": "west", "name": "West" }, { "id": "east", "name": "East" }],
			"calls": [{ "stopOrder": 1, "zoneIds": ["west"] }, { "stopOrder": 2, "zoneIds": ["west", "east"] }, { "stopOrder": 3, "zoneIds": ["east"] }],
			"fares": [
				{ "from": "west", "to": "west", "bothWays": true, "name": "Short", "amount": 1.5, "currency": "EUR", "media": [{ "type": "BANK_CARD", "amount": 1.5 }] },
				{ "from": "east", "to": "west", "bothWays": true, "name": "Long", "amount": 1.8, "currency": "EUR", "media": [] }
			]
		}
		""",
	)

	@Test
	fun coversTheWholeJourney() = assertEquals(PriceRange(1.5, 1.8, "EUR"), fares.range())

	@Test
	fun narrowsToTheStopsStillAhead() {
		assertEquals(PriceRange(1.5, 1.8, "EUR"), fares.range(boardingOrder = 1))
		assertEquals(PriceRange(1.8, 1.8, "EUR"), fares.range(boardingOrder = 2))
	}

	@Test
	fun appliesASingleFareWithoutZones() {
		val flat = fares.copy(calls = fares.calls.map { it.copy(zoneIds = emptyList()) }, fares = fares.fares + fares.fares.first().copy(from = null, to = null, amount = 1.6))
		assertEquals(PriceRange(1.6, 1.6, "EUR"), flat.range(boardingOrder = 1))
	}
}
