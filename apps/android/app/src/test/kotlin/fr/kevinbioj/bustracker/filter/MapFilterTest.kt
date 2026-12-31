package fr.kevinbioj.bustracker.filter

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

class MapFilterTest {
	@Test
	fun `les mêmes lignes font le même filtre`() {
		assertEquals(MapFilter(1, listOf(8, 9)), MapFilter(1, listOf(9, 8, 9)))
	}

	@Test
	fun `un filtre ne dépasse pas ce que le serveur accepte`() {
		val contract = File("../../../libraries/contracts/src/realtime.ts").readText()
		val limit = Regex("lineIds: .*max\\((\\d+)\\)").findAll(contract).minOf { it.groupValues[1].toInt() }
		assertEquals(limit, MapFilter(1, (1..limit + 30).toList()).lineIds.size)
	}
}
