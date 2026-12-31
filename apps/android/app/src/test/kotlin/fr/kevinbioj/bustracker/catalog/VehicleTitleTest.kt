package fr.kevinbioj.bustracker.catalog

import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.support.InterfaceLanguage
import fr.kevinbioj.bustracker.support.string
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class VehicleTitleTest {
	@get:Rule
	val language = InterfaceLanguage()

	private fun titled(type: VehicleType, number: String) = string(R.string.vehicle_title, type.label, number)

	private fun line(type: VehicleType?) = Line(id = 1, number = "1", type = type)

	@Test
	fun `le type du véhicule prime sur celui de la ligne`() {
		assertEquals(titled(VehicleType.TRAMWAY, "831"), vehicleTitle("831", VehicleType.TRAMWAY, null))
		assertEquals(titled(VehicleType.COACH, "12"), vehicleTitle("12", VehicleType.COACH, line(VehicleType.RAIL)))
	}

	@Test
	fun `sans type, celui de la ligne`() {
		assertEquals(string(R.string.vehicle_title_train, "82501"), vehicleTitle("82501", null, line(VehicleType.RAIL)))
		assertEquals(titled(VehicleType.SUBWAY, "5"), vehicleTitle("5", VehicleType.UNKNOWN, line(VehicleType.SUBWAY)))
		assertEquals(string(R.string.vehicle_title_untyped, "5"), vehicleTitle("5", VehicleType.UNKNOWN, line(null)))
	}
}
