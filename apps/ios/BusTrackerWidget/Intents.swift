import AppIntents

/// Réglages du widget « Prochains départs », que chacun fixe en le modifiant.
struct DeparturesIntent: WidgetConfigurationIntent {
	static let title: LocalizedStringResource = "Prochains départs"
	static let description = IntentDescription("Les prochains départs d'un arrêt, dans l'ordre de passage.")

	@Parameter(title: "Arrêt")
	var stop: StopEntity?

	/// Un paramètre à part : la liste d'iOS ne sait pas déplier une station pour montrer ses quais.
	@Parameter(title: "Quai")
	var platform: PlatformEntity?

	/// Toutes, si aucune n'est choisie.
	@Parameter(title: "Lignes")
	var lines: [LineEntity]?

	static var parameterSummary: some ParameterSummary {
		When(\.$stop, .hasAnyValue) {
			Summary {
				\.$stop
				\.$platform
				\.$lines
			}
		} otherwise: {
			Summary { \.$stop }
		}
	}
}

/// Réglages du widget « Ligne à un arrêt ».
struct LineDeparturesIntent: WidgetConfigurationIntent {
	static let title: LocalizedStringResource = "Ligne à un arrêt"
	static let description = IntentDescription("Les deux prochains passages d'une ligne à un arrêt, par destination.")

	@Parameter(title: "Arrêt")
	var stop: StopEntity?

	@Parameter(title: "Ligne")
	var line: LineEntity?

	static var parameterSummary: some ParameterSummary {
		When(\.$stop, .hasAnyValue) {
			Summary {
				\.$stop
				\.$line
			}
		} otherwise: {
			Summary { \.$stop }
		}
	}
}

/// iOS rafraîchit de lui-même un widget dont un bouton vient d'être touché : il n'y a rien à faire de plus.
struct RefreshIntent: AppIntent {
	static let title: LocalizedStringResource = "Actualiser les départs"
	static let isDiscoverable = false

	func perform() async throws -> some IntentResult { .result() }
}
