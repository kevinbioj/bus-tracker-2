package fr.kevinbioj.bustracker.widget

import android.content.Context
import fr.kevinbioj.bustracker.support.API
import fr.kevinbioj.bustracker.support.Endpoint
import fr.kevinbioj.bustracker.support.json
import java.io.File
import java.security.MessageDigest
import java.time.Duration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

interface Responses {
	suspend fun <T : Any> get(endpoint: Endpoint<T>): T?
}

class ResponseCache(context: Context) {
	private val directory = context.cacheDir.resolve("widget-responses")

	val recalled = object : Responses {
		override suspend fun <T : Any> get(endpoint: Endpoint<T>): T? = recall(endpoint)
	}

	val fresh = object : Responses {
		override suspend fun <T : Any> get(endpoint: Endpoint<T>): T? = fetch(endpoint) ?: recall(endpoint)
	}

	private suspend fun <T : Any> fetch(endpoint: Endpoint<T>): T? {
		val body = API.download(endpoint.url) ?: return null
		return withContext(Dispatchers.IO) {
			decode(endpoint, body)?.also {
				runCatching {
					directory.mkdirs()
					val draft = File.createTempFile("response", null, directory)
					draft.writeBytes(body)
					draft.renameTo(file(endpoint))
				}
			}
		}
	}

	private suspend fun <T : Any> recall(endpoint: Endpoint<T>): T? = withContext(Dispatchers.IO) {
		runCatching { file(endpoint).readBytes() }.getOrNull()?.let { decode(endpoint, it) }
	}

	private fun <T : Any> decode(endpoint: Endpoint<T>, body: ByteArray): T? =
		runCatching { json.decodeFromString(endpoint.response, body.decodeToString()) }.getOrNull()

	private fun file(endpoint: Endpoint<*>): File {
		val digest = MessageDigest.getInstance("SHA-256").digest(endpoint.url.toString().encodeToByteArray())
		return directory.resolve(digest.joinToString("") { "%02x".format(it) })
	}

	suspend fun prune() = withContext(Dispatchers.IO) {
		val limit = System.currentTimeMillis() - MAXIMUM_AGE.toMillis()
		directory.listFiles()?.filter { it.lastModified() < limit }?.forEach { it.delete() }
	}

	private companion object {
		val MAXIMUM_AGE: Duration = Duration.ofDays(7)
	}
}
