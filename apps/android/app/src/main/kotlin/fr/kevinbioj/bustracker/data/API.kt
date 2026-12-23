package fr.kevinbioj.bustracker.data

import android.util.Log
import fr.kevinbioj.bustracker.support.json
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call as HttpCall
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

object API {
	private const val HOST = "bus-tracker.fr"
	const val BASE = "https://$HOST/api"
	const val REALTIME = "wss://$HOST/api/ws"

	/** Page du site, à ouvrir ou à partager. */
	fun page(path: String): String = "https://$HOST/$path"


	val client: OkHttpClient = OkHttpClient.Builder()
		.connectTimeout(15, TimeUnit.SECONDS)
		.readTimeout(15, TimeUnit.SECONDS)
		.build()

	fun route(vararg path: String, query: List<Pair<String, String>> = emptyList()): HttpUrl = BASE.toHttpUrl().newBuilder()
		.apply { path.forEach(::addPathSegment) }
		.apply { query.forEach { (name, value) -> addQueryParameter(name, value) } }
		.build()

	suspend inline fun <reified T> get(url: HttpUrl): T {
		val body = fetch(url.toString()).decodeToString()
		return withContext(Dispatchers.Default) { json.decodeFromString<T>(body) }
	}

	/** Comme [get], mais nul quand la requête échoue. L'annulation, elle, doit se propager. */
	suspend inline fun <reified T> tryGet(url: HttpUrl): T? =
		try {
			get<T>(url)
		} catch (error: CancellationException) {
			throw error
		} catch (error: Exception) {
			Log.w("API", "Échec de ${url.encodedPath}", error)
			null
		}

	suspend inline fun <reified T> get(vararg path: String, query: List<Pair<String, String>> = emptyList()): T = get(route(*path, query = query))

	suspend inline fun <reified T> tryGet(vararg path: String, query: List<Pair<String, String>> = emptyList()): T? =
		tryGet(route(*path, query = query))

	suspend fun fetch(url: String): ByteArray = withContext(Dispatchers.IO) {
		client.newCall(Request.Builder().url(url).build()).await().use { response ->
			if (response.code != 200) throw IOException("HTTP ${response.code}")
			response.body.bytes()
		}
	}

	private suspend fun HttpCall.await(): Response = suspendCancellableCoroutine { continuation ->
		continuation.invokeOnCancellation { cancel() }
		enqueue(object : Callback {
			override fun onFailure(call: HttpCall, e: IOException) = continuation.resumeWithException(e)
			override fun onResponse(call: HttpCall, response: Response) = continuation.resume(response) { _, value, _ -> value.close() }
		})
	}
}
