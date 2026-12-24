package fr.kevinbioj.bustracker.stops

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import fr.kevinbioj.bustracker.app.LocalModel
import fr.kevinbioj.bustracker.support.Remote
import fr.kevinbioj.bustracker.ui.ActiveEffect
import fr.kevinbioj.bustracker.ui.BarButton
import fr.kevinbioj.bustracker.ui.Loading
import fr.kevinbioj.bustracker.ui.Screen
import fr.kevinbioj.bustracker.ui.Symbols
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.message
import fr.kevinbioj.bustracker.ui.palette
import fr.kevinbioj.bustracker.ui.rememberNow

@Composable
fun NearbyView() {
	val model = LocalModel.current
	// Une feuille qui redescend montre encore ce qu'elle contenait.
	var state by remember { mutableStateOf(model.live.nearby) }
	model.live.nearby?.let { state = it }
	val now by rememberNow(5000)

	ActiveEffect(model.navigator.coveredHeight) { model.nearby.recenter() }

	Screen(
		title = "Départs à proximité",
		leading = {
			val isAroundUser = state?.isAroundUser != false
			BarButton("Autour de moi", if (isAroundUser) Symbols.locationFilled else Symbols.location, onClick = model.nearby::start)
		},
	) {
		when (val departures = state?.departures ?: Remote.Loading) {
			is Remote.Loaded -> {
				if (departures.value.isEmpty()) message("Aucun départ atteignable à pied dans les deux prochaines heures.")
				departures(departures.value, model.catalog, now)
			}
			Remote.Unavailable -> message("Les départs à proximité sont indisponibles.")
			Remote.Loading -> item {
				Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
					Loading()
					Text("Recherche des départs à proximité…", color = palette.secondary, style = Type.subheadline)
				}
			}
		}
	}
}
