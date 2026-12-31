package fr.kevinbioj.bustracker.widget

import android.content.Context
import android.util.Log
import fr.kevinbioj.bustracker.support.API
import fr.kevinbioj.bustracker.support.DiskCache
import fr.kevinbioj.bustracker.support.Endpoint
import fr.kevinbioj.bustracker.support.json
import java.time.Duration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

interface Responses {
	suspend fun <T : Any> get(endpoint: Endpoint<T>): T?
}

class ResponseCache(context: Context) {
	private val cache = DiskCache(context, "widget-responses")

	val recalled = object : Responses {
		override suspend fun <T : Any> get(endpoint: Endpoint<T>): T? = recall(endpoint)
	}

	val fresh = object : Responses {
		override suspend fun <T : Any> get(endpoint: Endpoint<T>): T? = fetch(endpoint) ?: recall(endpoint)
	}

	private suspend fun <T : Any> fetch(endpoint: Endpoint<T>): T? {
		val body = API.download(endpoint.url) ?: return null
		return decode(endpoint, body)?.also { cache.write(endpoint.url.toString(), body) }
	}

	private suspend fun <T : Any> recall(endpoint: Endpoint<T>): T? = cache.read(endpoint.url.toString())?.let { decode(endpoint, it) }

	private suspend fun <T : Any> decode(endpoint: Endpoint<T>, body: ByteArray): T? = withContext(Dispatchers.Default) {
		runCatching { json.decodeFromString(endpoint.response, body.decodeToString()) }
			.onFailure { Log.w("Widgets", "Réponse illisible", it) }
			.getOrNull()
	}

	suspend fun prune() = cache.prune(MAXIMUM_AGE)

	private companion object {
		val MAXIMUM_AGE: Duration = Duration.ofDays(7)
	}
}
