package fr.kevinbioj.bustracker.support

/** Valeur demandée au serveur, qui peut aussi répondre qu'il ne l'a pas. */
sealed interface Remote<out T : Any> {
	val value: T? get() = null

	data object Loading : Remote<Nothing>

	data object Unavailable : Remote<Nothing>

	data class Loaded<T : Any>(override val value: T) : Remote<T>

	companion object {
		fun <T : Any> of(answer: T?): Remote<T> = answer?.let(::Loaded) ?: Unavailable
	}
}

/** Une valeur déjà reçue reste affichée quand le serveur ne l'a plus. */
fun <T : Any> Remote<T>.updated(answer: T?): Remote<T> = Remote.of(answer ?: value)
