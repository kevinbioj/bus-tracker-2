package fr.kevinbioj.bustracker.data

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.Log
import android.util.LruCache
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/**
 * Logos et pictogrammes de ligne. La plupart sont des SVG, qu'Android ne sait pas afficher : WebView les convertit
 * une fois en image, conservée ensuite sur le disque.
 */
class ImageStore(context: Context, private val scope: CoroutineScope) {
	private val memory = LruCache<String, ImageBitmap>(600)
	private val pending = HashMap<String, Deferred<ImageBitmap?>>()
	private val rasterizer = SvgRasterizer(context)
	private val directory: File = context.cacheDir.resolve("images")

	fun cached(href: String): ImageBitmap? = memory.get(href)

	/** À appeler depuis le fil principal. Un écran qui se ferme n'interrompt pas un chargement qui servira à d'autres. */
	suspend fun image(href: String): ImageBitmap? {
		cached(href)?.let { return it }
		val task = pending.getOrPut(href) {
			scope.async {
				try {
					load(href)?.asImageBitmap()?.also { memory.put(href, it) }
				} finally {
					pending.remove(href)
				}
			}
		}
		return task.await()
	}

	private suspend fun load(href: String): Bitmap? {
		if (!href.startsWith("https://")) return null
		val digest = MessageDigest.getInstance("SHA-256").digest(href.encodeToByteArray())
		val file = directory.resolve(digest.joinToString("") { "%02x".format(it) })
		withContext(Dispatchers.IO) { if (file.exists()) BitmapFactory.decodeFile(file.path) else null }?.let { return it }

		val data = try {
			API.fetch(href)
		} catch (error: CancellationException) {
			throw error
		} catch (error: Exception) {
			Log.w("ImageStore", "Image non chargée : $href", error)
			return null
		}
		val image = withContext(Dispatchers.Default) { BitmapFactory.decodeByteArray(data, 0, data.size) }
		val encoded = if (image != null) data else rasterizer.rasterize(data.decodeToString()) ?: return null
		return withContext(Dispatchers.IO) {
			// Sans copie sur le disque, l'image sera simplement rechargée la prochaine fois.
			runCatching { directory.mkdirs(); file.writeBytes(encoded) }.onFailure { Log.w("ImageStore", "Image non conservée", it) }
			image ?: BitmapFactory.decodeByteArray(encoded, 0, encoded.size)
		}
	}
}

@SuppressLint("SetJavaScriptEnabled")
private class SvgRasterizer(private val context: Context) {
	private val ready = CompletableDeferred<Unit>()
	private val answers = HashMap<Int, CompletableDeferred<String?>>()
	private var lastId = 0

	private val webView by lazy {
		WebView(context).apply {
			settings.javaScriptEnabled = true
			settings.allowFileAccess = false
			settings.allowContentAccess = false
			addJavascriptInterface(Bridge(), "bridge")
			webViewClient = object : WebViewClient() {
				override fun onPageFinished(view: WebView, url: String) {
					ready.complete(Unit)
				}
			}
			loadDataWithBaseURL(null, "<!doctype html><title></title><script>$SCRIPT</script>", "text/html", "utf-8", null)
		}
	}

	private inner class Bridge {
		@JavascriptInterface
		fun done(id: Int, result: String?) {
			Handler(Looper.getMainLooper()).post { answers.remove(id)?.complete(result) }
		}
	}

	suspend fun rasterize(source: String): ByteArray? {
		val view = webView
		ready.await()
		val id = ++lastId
		val answer = CompletableDeferred<String?>()
		answers[id] = answer
		view.evaluateJavascript("rasterize($id, ${JSONObject.quote(source)})", null)
		val result = withTimeoutOrNull(10_000) { answer.await() }
		answers.remove(id)
		if (result == null) Log.w("ImageStore", "SVG non converti")
		return result?.let { Base64.decode(it, Base64.DEFAULT) }
	}

	private companion object {
		/** Chargé comme image, un SVG ne peut ni exécuter de script ni chercher de ressource. */
		val SCRIPT = """
			async function rasterize(id, source) {
				try {
					const root = new DOMParser().parseFromString(source, "image/svg+xml").documentElement;
					const box = (root.getAttribute("viewBox") ?? "").trim().split(/[\s,]+/).map(Number);
					const length = (name) => {
						const value = root.getAttribute(name) ?? "";
						return value.includes("%") ? Number.NaN : Number.parseFloat(value);
					};
					let [width, height] = [length("width"), length("height")];
					if (!(width > 0 && height > 0)) [width, height] = box.length === 4 ? [box[2], box[3]] : [100, 100];
					if (box.length !== 4) root.setAttribute("viewBox", "0 0 " + width + " " + height);
					const scale = Math.min(600 / width, 168 / height);
					const canvas = document.createElement("canvas");
					canvas.width = Math.max(1, Math.round(width * scale));
					canvas.height = Math.max(1, Math.round(height * scale));
					root.setAttribute("width", canvas.width);
					root.setAttribute("height", canvas.height);
					const image = new Image();
					await new Promise((resolve, reject) => {
						image.onload = resolve;
						image.onerror = () => reject(new Error("SVG illisible"));
						image.src = "data:image/svg+xml;charset=utf-8," + encodeURIComponent(new XMLSerializer().serializeToString(root));
					});
					canvas.getContext("2d").drawImage(image, 0, 0, canvas.width, canvas.height);
					bridge.done(id, canvas.toDataURL("image/png").split(",")[1]);
				} catch {
					bridge.done(id, null);
				}
			}
		""".trimIndent()
	}
}
