package fr.kevinbioj.bustracker.ui

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.Log
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

@SuppressLint("SetJavaScriptEnabled")
internal class SvgRasterizer(private val context: Context) {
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
