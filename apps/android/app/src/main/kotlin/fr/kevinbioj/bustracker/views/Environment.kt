package fr.kevinbioj.bustracker.views

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.staticCompositionLocalOf
import fr.kevinbioj.bustracker.app.AppModel
import fr.kevinbioj.bustracker.app.Route
import java.time.Instant
import kotlinx.coroutines.delay

val LocalModel = staticCompositionLocalOf<AppModel> { error("Modèle absent") }

/** Empile un écran là où se trouve l'appelant : dans son onglet, ou dans la feuille de la carte. */
val LocalNavigate = compositionLocalOf<(Route) -> Unit> { error("Aucune pile d'écrans ici") }

/** Heure courante, rafraîchie à intervalle régulier. */
@Composable
fun rememberNow(period: Long): State<Instant> = produceState(Instant.now(), period) {
	while (true) {
		value = Instant.now()
		delay(period)
	}
}

/** Répète une requête jusqu'à son annulation. */
suspend fun poll(seconds: Int, body: suspend () -> Unit): Nothing {
	while (true) {
		body()
		delay(seconds * 1000L)
	}
}
