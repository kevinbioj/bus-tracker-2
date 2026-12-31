nonisolated enum WidgetSuggestions {
	static func refresh(_ settings: WidgetSettings) async -> [StopResult] {
		if settings.favoriteStops.isEmpty { return [] }
		async let networks = API.fetchOrRecall(.networks)
		let stops = await StopResult.load(settings.favoriteStops, with: API.fetchOrRecall) ?? []
		_ = await networks
		return stops
	}

	static func favoriteStops(_ settings: WidgetSettings) async -> [StopResult] {
		await StopResult.load(settings.favoriteStops, with: API.recallOrFetch) ?? []
	}

	static func networks() async -> [Network] { await API.recallOrFetch(.networks) ?? [] }
}
