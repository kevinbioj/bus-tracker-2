package fr.kevinbioj.bustracker.catalog

import fr.kevinbioj.bustracker.support.InterfaceLanguage
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class VehicleTitleTest {
	@get:Rule
	val language = InterfaceLanguage()

	private fun line(type: VehicleType?) = Line(id = 1, number = "1", type = type)

	@Test
	fun `le type du véhicule prime sur celui de la ligne`() {
		assertEquals("Tramway n°831", vehicleTitle("831", VehicleType.TRAMWAY, null))
		assertEquals("Car n°12", vehicleTitle("12", VehicleType.COACH, line(VehicleType.RAIL)))
	}

	@Test
	fun `sans type, celui de la ligne`() {
		assertEquals("Train 82501", vehicleTitle("82501", null, line(VehicleType.RAIL)))
		assertEquals("Métro n°5", vehicleTitle("5", VehicleType.UNKNOWN, line(VehicleType.SUBWAY)))
		assertEquals("Véhicule n°5", vehicleTitle("5", VehicleType.UNKNOWN, line(null)))
	}
}
