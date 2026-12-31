package fr.kevinbioj.bustracker.support

import android.content.Context
import android.util.Log
import java.io.File
import java.security.MessageDigest
import java.time.Duration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class DiskCache(context: Context, name: String) {
	private val directory = context.cacheDir.resolve(name)

	private fun file(key: String): File {
		val digest = MessageDigest.getInstance("SHA-256").digest(key.encodeToByteArray())
		return directory.resolve(digest.joinToString("") { "%02x".format(it) })
	}

	suspend fun read(key: String): ByteArray? = withContext(Dispatchers.IO) {
		file(key).takeIf { it.exists() }?.let { runCatching { it.readBytes() }.getOrNull() }
	}

	suspend fun write(key: String, data: ByteArray): Unit = withContext(Dispatchers.IO) {
		runCatching {
			directory.mkdirs()
			val draft = File.createTempFile("draft", null, directory)
			draft.writeBytes(data)
			draft.renameTo(file(key))
		}.onFailure { Log.w("DiskCache", "Réponse non conservée", it) }
	}

	suspend fun prune(maximumAge: Duration): Unit = withContext(Dispatchers.IO) {
		val limit = System.currentTimeMillis() - maximumAge.toMillis()
		directory.listFiles()?.filter { it.lastModified() < limit }?.forEach { it.delete() }
	}
}
