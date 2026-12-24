package fr.kevinbioj.bustracker.support

import org.junit.Assert.assertEquals
import org.junit.Test

class GeoTest {
	@Test
	fun `la distance entre deux points voisins est en mètres`() {
		val rouen = Coordinate(49.44, 1.1)
		assertEquals(50.0, rouen.metersTo(rouen.offset(north = 30.0, east = 40.0)), 0.5)
	}

	@Test
	fun `l'emprise élargie reste dans les bornes que le serveur accepte`() {
		assertEquals(Bounds(-90.0, -180.0, 90.0, 180.0), Bounds(-85.0, -179.0, 85.0, 179.0).expanded(ratio = 0.1, meters = 500.0))
	}
}
