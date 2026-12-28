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
import fr.kevinbioj.bustracker.fleet.FleetEndpoints
import fr.kevinbioj.bustracker.support.API
import fr.kevinbioj.bustracker.support.retry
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
		"PRESENT" -> "Fonctionnelle"
		"OUT_OF_SERVICE" -> "Hors-service"
		"ABSENT" -> "Absente"
		else -> null
	}
	val details = listOf(
		"Modèle" to vehicle.designation,
		"Exploitant" to operatorName,
		"Climatisation" to airConditioning,
		"Ports USB" to vehicle.usbPorts?.let { if (it) "Présents" else "Absents" },
	).filter { !it.second.isNullOrEmpty() }

	Screen(title) {
		section(items = details, key = { it.first }) { (label, value) -> ListRow { RowLabel(label, value) } }
		if (id != null) {
			item(key = "history") {
				ActionButton("Voir l'historique", Symbols.history, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 16.dp)) {
					openHistory(id)
				}
			}
		}
	}
}
