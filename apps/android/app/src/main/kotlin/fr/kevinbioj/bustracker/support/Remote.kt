package fr.kevinbioj.bustracker.support

sealed interface Remote<out T : Any> {
	val value: T? get() = null

	data object Loading : Remote<Nothing>

	data object Unavailable : Remote<Nothing>

	data class Loaded<T : Any>(override val value: T) : Remote<T>

	companion object {
		fun <T : Any> of(answer: T?): Remote<T> = answer?.let(::Loaded) ?: Unavailable
	}
}

fun <T : Any> Remote<T>.updated(answer: T?): Remote<T> = Remote.of(answer ?: value)
