package fr.kevinbioj.bustracker.support

import android.util.Log
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.serializer
import okhttp3.Call as HttpCall
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/** Adresse à interroger, et forme de sa réponse. Chaque domaine déclare les siennes à côté de ses modèles. */
class Endpoint<T : Any>(val url: HttpUrl, val response: KSerializer<T>) {
	companion object {
		inline fun <reified T : Any> of(vararg path: Any, query: List<Pair<String, Any>> = emptyList()): Endpoint<T> =
			Endpoint(API.url(path.asList(), query), serializer())
	}
}

/** Réessaie à intervalle régulier jusqu'à une réponse : un démarrage hors ligne laisserait sinon l'écran vide. */
suspend fun <T : Any> retry(seconds: Int, attempt: suspend () -> T?): T {
	while (true) {
		attempt()?.let { return it }
		delay(seconds * 1000L)
	}
}

object API {
	private const val HOST = "bus-tracker.fr"
	const val REALTIME = "wss://$HOST/api/ws"

	const val DISCORD = "https://discord.gg/DpwtEU4qBg"

	fun page(path: String): String = "https://$HOST/$path"

	val client: OkHttpClient = OkHttpClient.Builder()
		.connectTimeout(15, TimeUnit.SECONDS)
		.readTimeout(15, TimeUnit.SECONDS)
		.build()

	fun url(path: List<Any>, query: List<Pair<String, Any>>): HttpUrl = "https://$HOST/api".toHttpUrl().newBuilder()
		.apply { path.forEach { addPathSegment(it.toString()) } }
		.apply { query.forEach { (name, value) -> addQueryParameter(name, value.toString()) } }
		.build()

	/** Nulle si la requête échoue. */
	suspend fun <T : Any> fetch(endpoint: Endpoint<T>): T? = attempt(endpoint.url) { body ->
		withContext(Dispatchers.Default) { json.decodeFromString(endpoint.response, body.decodeToString()) }
	}

	/** Nul si la requête échoue. */
	suspend fun download(url: HttpUrl): ByteArray? = attempt(url) { it }

	private suspend fun <T> attempt(url: HttpUrl, read: suspend (ByteArray) -> T): T? =
		try {
			val body = withContext(Dispatchers.IO) {
				client.newCall(Request.Builder().url(url).build()).await().use { response ->
					if (response.code != 200) throw IOException("HTTP ${response.code}")
					response.body.bytes()
				}
			}
			read(body)
		} catch (error: CancellationException) {
			throw error
		} catch (error: Exception) {
			Log.w("API", "Échec de ${url.encodedPath}", error)
			null
		}

	private suspend fun HttpCall.await(): Response = suspendCancellableCoroutine { continuation ->
		continuation.invokeOnCancellation { cancel() }
		enqueue(object : Callback {
			override fun onFailure(call: HttpCall, e: IOException) = continuation.resumeWithException(e)
			override fun onResponse(call: HttpCall, response: Response) = continuation.resume(response) { _, value, _ -> value.close() }
		})
	}
}
