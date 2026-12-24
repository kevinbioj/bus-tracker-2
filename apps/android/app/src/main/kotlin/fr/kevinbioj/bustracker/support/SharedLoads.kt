package fr.kevinbioj.bustracker.support

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async

/**
 * Un seul chargement à la fois par clé : qui demande la même chose entre-temps attend la même réponse, et s'en aller
 * n'interrompt pas un chargement qui servira à d'autres. À appeler depuis le fil principal.
 */
class SharedLoads<K, V>(private val scope: CoroutineScope) {
	private val pending = HashMap<K, Deferred<V>>()

	suspend fun get(key: K, load: suspend () -> V): V =
		pending.getOrPut(key) {
			scope.async(start = CoroutineStart.LAZY) {
				try {
					load()
				} finally {
					pending.remove(key)
				}
			}
		}.await()
}
