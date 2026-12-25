import SwiftUI
import WidgetKit

@main
struct BusTrackerWidgets: WidgetBundle {
	var body: some Widget {
		StopDeparturesWidget()
		LineDeparturesWidget()
	}
}

private struct StopDeparturesWidget: Widget {
	private static var families: [WidgetFamily] {
		var families: [WidgetFamily] = [.systemSmall, .systemMedium, .systemLarge]
		if #available(iOS 27.0, *) { families.append(.systemExtraLargePortrait) }
		return families
	}

	var body: some WidgetConfiguration {
		AppIntentConfiguration(kind: "departures", intent: DeparturesIntent.self, provider: StopDeparturesProvider()) { entry in
			WidgetContent(entry: entry) { StopDeparturesView(entry: entry, isSmall: $0) }
		}
		.configurationDisplayName("Prochains départs")
		.description("Les prochains départs d'un arrêt ou d'un seul de ses quais, toutes lignes confondues ou celles de votre choix.")
		.supportedFamilies(Self.families)
	}
}

private struct LineDeparturesWidget: Widget {
	var body: some WidgetConfiguration {
		AppIntentConfiguration(kind: "line-departures", intent: LineDeparturesIntent.self, provider: LineDeparturesProvider()) { entry in
			WidgetContent(entry: entry) { LineDeparturesView(entry: entry, isSmall: $0) }
		}
		.configurationDisplayName("Ligne à un arrêt")
		.description("Les deux prochains passages d'une ligne à un arrêt, vers chacune de ses destinations.")
		.supportedFamilies([.systemSmall, .systemMedium, .systemLarge])
	}
}

private struct WidgetContent<Content: View>: View {
	let entry: DeparturesEntry
	@ViewBuilder let content: (_ isSmall: Bool) -> Content
	@Environment(\.widgetFamily) private var family

	var body: some View {
		content(family == .systemSmall)
			.containerBackground(for: .widget) { Color(.systemBackground) }
			.widgetURL(url)
	}

	private var url: URL? {
		var components = URLComponents()
		components.scheme = "bustracker"
		components.host = ""
		if let ref = entry.stopRef { components.queryItems = [.init(name: "stop", value: ref)] }
		return components.url
	}
}
