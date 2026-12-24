import CryptoKit
import ImageIO
import SwiftUI
import WebKit

/// Logos, pictogrammes de ligne et images d'info trafic. La plupart sont des SVG, qu'iOS ne sait pas charger depuis le réseau :
/// WebKit les convertit une fois en image, conservée ensuite sur le disque.
@MainActor
final class ImageStore {
	static let shared = ImageStore()

	private let memory = NSCache<NSString, UIImage>()
	private let loads = SharedLoads<String, UIImage?>()
	private let rasterizer = SVGRasterizer()
	private let directory: URL

	private init() {
		directory = URL.cachesDirectory.appending(path: "images")
		try? FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
	}

	func cached(_ href: String) -> UIImage? { memory.object(forKey: href as NSString) }

	func image(_ href: String) async -> UIImage? {
		if let image = cached(href) { return image }
		let image = await loads.value(for: href) { await self.load(href) }
		if let image { memory.setObject(image, forKey: href as NSString) }
		return image
	}

	private func load(_ href: String) async -> UIImage? {
		let name = SHA256.hash(data: Data(href.utf8)).map { String(format: "%02x", $0) }.joined()
		let file = directory.appending(path: name)
		if let data = try? Data(contentsOf: file), let image = await Self.decode(data) { return image }

		guard let url = URL(string: href), url.scheme == "https",
			let (data, response) = try? await URLSession.shared.data(from: url),
			(response as? HTTPURLResponse)?.statusCode == 200
		else { return nil }
		let isSVG = url.pathExtension.lowercased() == "svg" || response.mimeType == "image/svg+xml"
		let bitmap = isSVG ? await rasterizer.rasterize(data) : data
		guard let bitmap, let image = await Self.decode(bitmap) else { return nil }
		try? bitmap.write(to: file)
		return image
	}

	/// Certaines images d'info trafic dépassent 3000 pixels de côté, soit 20 Mo une fois décodées.
	@concurrent
	private nonisolated static func decode(_ data: Data) async -> UIImage? {
		guard let image = UIImage(data: data, scale: 3) else { return nil }
		let maximum: CGFloat = 1600
		let side = max(image.size.width, image.size.height) * image.scale
		guard side > maximum, let source = CGImageSourceCreateWithData(data as CFData, nil) else { return image }
		let options: [CFString: Any] = [
			kCGImageSourceCreateThumbnailFromImageAlways: true,
			kCGImageSourceCreateThumbnailWithTransform: true,
			kCGImageSourceThumbnailMaxPixelSize: maximum,
		]
		return CGImageSourceCreateThumbnailAtIndex(source, 0, options as CFDictionary).map { UIImage(cgImage: $0, scale: 3, orientation: .up) } ?? image
	}
}

private final class SVGRasterizer: NSObject, WKNavigationDelegate {
	private lazy var webView: WKWebView = {
		let view = WKWebView(frame: .init(x: 0, y: 0, width: 1, height: 1))
		view.navigationDelegate = self
		loadPage(in: view)
		return view
	}()
	private var isReady = false
	private var waiting: [CheckedContinuation<Void, Never>] = []

	private func loadPage(in view: WKWebView) {
		isReady = false
		view.loadHTMLString("<!doctype html><title></title>", baseURL: nil)
	}

	/// Un script lancé avant la fin du chargement se perd, sans erreur ni réponse : son logo n'arriverait jamais.
	private func readyWebView() async -> WKWebView {
		let view = webView
		if !isReady { await withCheckedContinuation { waiting.append($0) } }
		return view
	}

	func webView(_: WKWebView, didFinish _: WKNavigation!) {
		isReady = true
		for continuation in waiting { continuation.resume() }
		waiting = []
	}

	/// iOS arrête le processus de WebKit quand la mémoire manque.
	func webViewWebContentProcessDidTerminate(_ view: WKWebView) { loadPage(in: view) }

	private static let script = """
		const root = new DOMParser().parseFromString(source, "image/svg+xml").documentElement;
		const box = (root.getAttribute("viewBox") ?? "").trim().split(/[\\s,]+/).map(Number);
		const length = (name) => {
			const value = root.getAttribute(name) ?? "";
			return value.includes("%") ? Number.NaN : Number.parseFloat(value);
		};
		let [width, height] = [length("width"), length("height")];
		if (!(width > 0 && height > 0)) [width, height] = box.length === 4 ? [box[2], box[3]] : [100, 100];
		if (box.length !== 4) root.setAttribute("viewBox", `0 0 ${width} ${height}`);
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
		return canvas.toDataURL("image/png").split(",")[1];
		"""

	func rasterize(_ data: Data) async -> Data? {
		let source = String(decoding: data, as: UTF8.self)
		do {
			let result = try await readyWebView().callAsyncJavaScript(
				Self.script, arguments: ["source": source], in: nil, contentWorld: .defaultClient)
			return (result as? String).flatMap { Data(base64Encoded: $0) }
		} catch {
			print("✘ SVG non converti :", error)
			return nil
		}
	}
}

enum RemoteImagePhase { case loading, loaded(UIImage), failed }

struct RemoteImage<Content: View>: View {
	let href: String
	@ViewBuilder let content: (RemoteImagePhase) -> Content
	@State private var phase = RemoteImagePhase.loading

	var body: some View {
		Group { content(shownPhase) }
			.task(id: href) {
				phase = .loading
				phase = await ImageStore.shared.image(href).map(RemoteImagePhase.loaded) ?? .failed
			}
	}

	private var shownPhase: RemoteImagePhase {
		if case .loaded = phase { phase } else { ImageStore.shared.cached(href).map(RemoteImagePhase.loaded) ?? phase }
	}
}

struct RemotePicture<Placeholder: View>: View {
	let href: String
	@ViewBuilder let placeholder: Placeholder

	var body: some View {
		RemoteImage(href: href) { phase in
			if case .loaded(let image) = phase { Image(uiImage: image).resizable().scaledToFit() } else { placeholder }
		}
	}
}
