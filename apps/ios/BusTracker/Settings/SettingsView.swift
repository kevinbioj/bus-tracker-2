import SwiftUI

private struct MapSettingsSections: View {
	@Environment(AppModel.self) private var model

	var body: some View {
		@Bindable var settings = model.settings
		Section(title: "Carte") {
			Picker("Fond de carte", selection: $settings.mapBackground) {
				Text("Plan").tag(MapBackground.standard)
				Text("Satellite").tag(MapBackground.satellite)
			}
			Picker("Couleurs de la carte", selection: $settings.mapTheme) {
				Text("Auto").tag(MapTheme.auto)
				Text("Clair").tag(MapTheme.light)
				Text("Sombre").tag(MapTheme.dark)
			}
		}
		Section(title: "Véhicules à afficher") {
			ForEach(PositionKind.allCases, id: \.self) { kind in
				Toggle(isOn: $settings.positionKinds.contains(kind)) {
					Label { Text(kind.title) } icon: { Image(systemName: PositionKind.symbol).foregroundStyle(kind.tone.background) }
				}
				.disabled(settings.positionKinds == [kind])
			}
		}
		Section(title: "Véhicules") {
			Toggle("Numéro de véhicule", isOn: $settings.showVehicleNumber)
			Picker("Tracés", selection: $settings.pathDisplay) {
				Text("Non").tag(PathDisplay.disabled)
				Text("Courses uniquement").tag(PathDisplay.journeys)
				Text("Courses et lignes").tag(PathDisplay.journeysAndLines)
			}
			if settings.pathDisplay != .disabled { Toggle("Desserte du véhicule", isOn: $settings.showJourneyStops) }
		}
		Section(title: "Arrêts") {
			Toggle("Afficher les arrêts", isOn: $settings.showStops)
			if settings.showStops { Toggle("Lignes desservies", isOn: $settings.showStopLines) }
		}
	}
}

struct DisplayOptionsView: View {
	var body: some View { HalfSheet(title: "Affichage") { Form { MapSettingsSections() } } }
}

struct SettingsView: View {
	@Environment(AppModel.self) private var model

	var body: some View {
		@Bindable var settings = model.settings
		NavigationStack {
			Form {
				Section {
					NavigationLink { AnnouncementsView().readableWidth() } label: { Label("Actualités", systemImage: "megaphone") }
						.badge(model.unreadAnnouncementCount)
					NavigationLink { AboutView().readableWidth() } label: { Label("À propos", systemImage: "info.circle") }
				}
				Section {
					Toggle("Géolocalisation automatique", isOn: $settings.geolocateOnStart)
					NavigationLink {
						CountriesView().readableWidth()
					} label: {
						LabeledContent("Pays à afficher", value: settings.countries.sorted().map(\.flag).joined(separator: " "))
					}
				} header: {
					Text("Général").sectionTitle()
				} footer: {
					Text("Me localiser à l'ouverture de l'application.").font(.achemine(.footnote))
				}
				MapSettingsSections()
				Section(title: "Horaires et fiches") {
					TimeFormatPicker(title: "Format des horaires", selection: $settings.timeFormat)
					TimeFormatPicker(title: "Heure de relevé", selection: $settings.recordedTimeFormat)
					Toggle("Numéro de voiture", isOn: $settings.showVoitureNumber)
					Toggle("Code arrêt", isOn: $settings.showStopCode)
				}
				Section(title: "Accessibilité") {
					Toggle("Accessibilité des arrêts et des courses", isOn: $settings.showWheelchair)
					Toggle("Prise en charge des vélos", isOn: $settings.showBikes)
				}
			}
			.readableWidth()
			.navigationTitle("Réglages")
		}
	}
}

private struct TimeFormatPicker: View {
	let title: String
	@Binding var selection: TimeFormat

	var body: some View {
		Picker(title, selection: $selection) {
			Text("Auto").tag(TimeFormat.auto)
			Text("Heure relative").tag(TimeFormat.relative)
			Text("Heure absolue").tag(TimeFormat.absolute)
		}
	}
}

extension String {
	fileprivate var flag: String {
		String(String.UnicodeScalarView(unicodeScalars.compactMap { Unicode.Scalar(0x1F1E6 - 65 + $0.value) }))
	}
}

private struct CountriesView: View {
	@Environment(AppModel.self) private var model

	var body: some View {
		@Bindable var settings = model.settings
		let codes = Set(model.catalog.networks.map(\.country))
		let names = codes.map { ($0, Locale.french.localizedString(forRegionCode: $0) ?? $0) }.sorted { $0.1 < $1.1 }
		List(names, id: \.0) { code, name in
			Toggle("\(code.flag)  \(name)", isOn: $settings.countries.contains(code))
				.disabled(settings.countries == [code])
		}
		.navigationTitle("Pays à afficher")
	}
}

private struct AboutView: View {
	@Environment(AppModel.self) private var model

	/// Le numéro de build distingue deux versions de test d'une même version.
	private let version = {
		let info = Bundle.main.infoDictionary
		return "\(info?["CFBundleShortVersionString"] as? String ?? "—") (\(info?["CFBundleVersion"] as? String ?? "—"))"
	}()

	private var email: URL {
		var components = URLComponents()
		components.scheme = "mailto"
		components.path = "contact@bus-tracker.fr"
		components.queryItems = [URLQueryItem(name: "subject", value: "Bus Tracker \(version), iOS \(UIDevice.current.systemVersion)")]
		return components.url!
	}

	var body: some View {
		List {
			VStack(spacing: 8) {
				Image("Logo").resizable().frame(width: 96, height: 96).clipShape(.rect(cornerRadius: 22))
				Text("Bus Tracker").font(.achemine(.title2, bold: true))
				Text("Localisez vos trains, bus, tramways, métros et bateaux dans toute la France.")
					.font(.achemine(.callout)).foregroundStyle(.secondary).multilineTextAlignment(.center)
			}
			.frame(maxWidth: .infinity)
			.listRowBackground(Color.clear)
			Section {
				Link("Rejoindre le Discord", destination: Site.discord)
				Link("Envoyer un e-mail", destination: email)
			} header: {
				Text("Vos retours").sectionTitle()
			} footer: {
				Text("Un bug, une donnée erronée, une idée ? Dites-le-nous.").font(.achemine(.footnote))
			}
			Section { Button("Revoir la présentation") { model.isOnboarding = true } }
			Section(title: "Liens") {
				Link("bus-tracker.fr", destination: Site.page(""))
				Link("Attributions des sources", destination: Site.page("attributions"))
				Link("Mentions légales", destination: Site.page("legal"))
			}
			Section { LabeledContent("Version", value: version) }
		}
		.navigationTitle("À propos")
		.navigationBarTitleDisplayMode(.inline)
	}
}
