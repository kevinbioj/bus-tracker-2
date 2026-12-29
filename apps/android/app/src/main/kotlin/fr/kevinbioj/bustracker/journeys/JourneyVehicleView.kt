package fr.kevinbioj.bustracker.journeys

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.fleet.FleetEndpoints
import fr.kevinbioj.bustracker.support.API
import fr.kevinbioj.bustracker.support.retry
import fr.kevinbioj.bustracker.support.string
import fr.kevinbioj.bustracker.ui.ActionButton
import fr.kevinbioj.bustracker.ui.ListRow
import fr.kevinbioj.bustracker.ui.RowLabel
import fr.kevinbioj.bustracker.ui.Screen
import fr.kevinbioj.bustracker.ui.Symbols
import fr.kevinbioj.bustracker.ui.section

/** L'essentiel sur le véhicule d'une course, avant d'en consulter tout l'historique. */
@Composable
fun JourneyVehicleView(title: CharSequence, vehicle: Journey.Vehicle, openHistory: (Int) -> Unit) {
	val id = vehicle.id
	// La course ne dit pas qui exploite le véhicule.
	var operatorName by remember(id) { mutableStateOf<String?>(null) }
	LaunchedEffect(id) {
		if (id != null) operatorName = retry(seconds = 10) { API.fetch(FleetEndpoints.vehicle(id)) }.operator?.name
	}
	val airConditioning = when (vehicle.airConditioning) {
		"PRESENT" -> string(R.string.working)
		"OUT_OF_SERVICE" -> string(R.string.out_of_service)
		"ABSENT" -> string(R.string.air_conditioning_absent)
		else -> null
	}
	val details = listOf(
		string(R.string.model) to vehicle.designation,
		string(R.string.operator) to operatorName,
		string(R.string.air_conditioning) to airConditioning,
		string(R.string.usb_ports) to vehicle.usbPorts?.let { if (it) string(R.string.usb_ports_present) else string(R.string.usb_ports_absent) },
	).filter { !it.second.isNullOrEmpty() }

	Screen(title) {
		section(items = details, key = { it.first }) { (label, value) -> ListRow { RowLabel(label, value) } }
		if (id != null) {
			item(key = "history") {
				ActionButton(string(R.string.view_history), Symbols.history, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 16.dp)) {
					openHistory(id)
				}
			}
		}
	}
}
