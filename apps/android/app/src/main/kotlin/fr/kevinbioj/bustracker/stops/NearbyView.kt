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
import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.app.LocalModel
import fr.kevinbioj.bustracker.support.Remote
import fr.kevinbioj.bustracker.support.string
import fr.kevinbioj.bustracker.ui.ActiveEffect
import fr.kevinbioj.bustracker.ui.BarButton
import fr.kevinbioj.bustracker.ui.Loading
import fr.kevinbioj.bustracker.ui.Screen
import fr.kevinbioj.bustracker.ui.Symbols
import fr.kevinbioj.bustracker.ui.Type
import fr.kevinbioj.bustracker.ui.message
import fr.kevinbioj.bustracker.ui.rememberNow
import fr.kevinbioj.bustracker.ui.scheme

@Composable
fun NearbyView() {
	val model = LocalModel.current
	// Une feuille qui redescend montre encore ce qu'elle contenait.
	var state by remember { mutableStateOf(model.live.nearby) }
	model.live.nearby?.let { state = it }
	val now by rememberNow()

	ActiveEffect(model.navigator.coveredHeight) { model.nearby.recenter() }

	Screen(
		title = string(R.string.nearby_departures),
		actions = {
			val isAroundUser = state?.isAroundUser != false
			BarButton(string(R.string.around_me), if (isAroundUser) Symbols.locationFilled else Symbols.location, onClick = model.nearby::start)
		},
	) {
		when (val departures = state?.departures ?: Remote.Loading) {
			is Remote.Loaded -> {
				if (departures.value.isEmpty()) message(string(R.string.no_departure_within_walking_reach_in_the_next))
				departures(departures.value, model.catalog, now)
			}
			Remote.Unavailable -> message(string(R.string.nearby_departures_are_unavailable))
			Remote.Loading -> item {
				Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
					Loading()
					Text(string(R.string.looking_for_nearby_departures), color = scheme.onSurfaceVariant, style = Type.bodyMedium)
				}
			}
		}
	}
}
