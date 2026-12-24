package fr.kevinbioj.bustracker.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import fr.kevinbioj.bustracker.support.API
import fr.kevinbioj.bustracker.support.Remote
import fr.kevinbioj.bustracker.support.SharedLoads
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

val LocalImages = staticCompositionLocalOf<ImageStore> { error("Aucune réserve d'images") }

@Composable
fun rememberRemoteImage(href: String): Remote<ImageBitmap> {
	val images = LocalImages.current
	val image by produceState(images.cached(href), href) {
		value = images.cached(href)
		value = Remote.of(images.image(href))
	}
	return image
}

/**
 * Logos, pictogrammes de ligne et images d'info trafic. La plupart sont des SVG, qu'Android ne sait pas afficher :
 * WebView les convertit une fois en image, conservée ensuite sur le disque.
 */
class ImageStore(context: Context, scope: CoroutineScope) {
	private val memory = object : LruCache<String, ImageBitmap>(MEMORY_SIZE) {
		override fun sizeOf(key: String, value: ImageBitmap) = value.asAndroidBitmap().allocationByteCount
	}
	private val loads = SharedLoads<String, ImageBitmap?>(scope)
	private val rasterizer = SvgRasterizer(context)
	private val directory: File = context.cacheDir.resolve("images")

	fun cached(href: String): Remote<ImageBitmap> = memory.get(href)?.let { Remote.Loaded(it) } ?: Remote.Loading

	/** À appeler depuis le fil principal. Nulle si l'image est introuvable ou illisible. */
	suspend fun image(href: String): ImageBitmap? =
		memory.get(href) ?: loads.get(href) { load(href)?.asImageBitmap()?.also { memory.put(href, it) } }

	private suspend fun load(href: String): Bitmap? {
		val url = href.toHttpUrlOrNull()?.takeIf { it.isHttps } ?: return null
		val digest = MessageDigest.getInstance("SHA-256").digest(href.encodeToByteArray())
		val file = directory.resolve(digest.joinToString("") { "%02x".format(it) })
		withContext(Dispatchers.IO) { if (file.exists()) decode(file.readBytes()) else null }?.let { return it }

		val data = API.download(url) ?: return null
		val image = withContext(Dispatchers.Default) { decode(data) }
		val encoded = if (image != null) data else rasterizer.rasterize(data.decodeToString()) ?: return null
		return withContext(Dispatchers.IO) {
			// Sans copie sur le disque, l'image sera simplement rechargée la prochaine fois.
			runCatching { directory.mkdirs(); file.writeBytes(encoded) }.onFailure { Log.w("ImageStore", "Image non conservée", it) }
			image ?: decode(encoded)
		}
	}

	/** Certaines images d'info trafic dépassent 3000 pixels de côté, soit 20 Mo une fois décodées. */
	private fun decode(data: ByteArray): Bitmap? {
		val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
		BitmapFactory.decodeByteArray(data, 0, data.size, options)
		val side = maxOf(options.outWidth, options.outHeight)
		options.inJustDecodeBounds = false
		options.inSampleSize = 1
		while (side / options.inSampleSize > MAXIMUM_SIDE) options.inSampleSize *= 2
		return BitmapFactory.decodeByteArray(data, 0, data.size, options)
	}

	private companion object {
		const val MAXIMUM_SIDE = 1600

		/** En octets : environ cinq cents pictogrammes. */
		const val MEMORY_SIZE = 64 * 1024 * 1024
	}
}
