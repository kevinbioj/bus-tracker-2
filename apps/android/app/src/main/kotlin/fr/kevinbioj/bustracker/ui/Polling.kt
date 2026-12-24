package fr.kevinbioj.bustracker.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import java.time.Instant
import kotlinx.coroutines.delay

@Composable
fun rememberNow(period: Long): State<Instant> = produceState(Instant.now(), period) {
	while (true) {
		value = Instant.now()
		delay(period)
	}
}

suspend fun poll(seconds: Int, action: suspend () -> Unit): Nothing {
	while (true) {
		action()
		delay(seconds * 1000L)
	}
}

/** Réponse renouvelée à intervalle régulier. Un échec garde la précédente. */
class Polled<T : Any>(private val load: suspend () -> T?) {
	var value by mutableStateOf<T?>(null)
		private set

	suspend fun refresh() {
		load()?.let { value = it }
	}
}

/**
 * Interroge le serveur tant que l'écran est visible, et aussitôt que l'une des [keys] change ; la dernière réponse
 * reste affichée en attendant la suivante.
 */
@Composable
fun <T : Any> rememberPolled(vararg keys: Any?, seconds: Int = 20, load: suspend () -> T?): Polled<T> {
	val currentLoad by rememberUpdatedState(load)
	val polled = remember { Polled { currentLoad() } }
	ActiveEffect(*keys) { poll(seconds) { polled.refresh() } }
	return polled
}
