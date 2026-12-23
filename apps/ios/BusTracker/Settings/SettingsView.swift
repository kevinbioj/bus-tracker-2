import SwiftUI

/// Réglages de la carte, dans l'onglet Réglages comme derrière le bouton « Affichage » de la carte.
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
			Toggle("Desserte du véhicule", isOn: $settings.showJourneyStops)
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
					NavigationLink { AnnouncementsView() } label: { Label("Actualités", systemImage: "megaphone") }
						.badge(model.unreadAnnouncementCount)
					NavigationLink { AboutView() } label: { Label("À propos", systemImage: "info.circle") }
				}
				Section {
					Toggle("Géolocalisation automatique", isOn: $settings.geolocateOnStart)
					NavigationLink {
						CountriesView()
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
					Picker("Format des horaires", selection: $settings.absoluteTimes) {
						Text("Heure relative").tag(false)
						Text("Heure absolue").tag(true)
					}
					Picker("Heure de relevé", selection: $settings.absoluteRecordedTime) {
						Text("Heure relative").tag(false)
						Text("Heure absolue").tag(true)
					}
					Toggle("Numéro de voiture", isOn: $settings.showVoitureNumber)
					Toggle("Code arrêt", isOn: $settings.showStopCode)
				}
				Section(title: "Accessibilité") {
					Toggle("Accessibilité des arrêts et des courses", isOn: $settings.showWheelchair)
					Toggle("Prise en charge des vélos", isOn: $settings.showBikes)
				}
			}
			.navigationTitle("Réglages")
		}
	}
}

extension AppModel {
	var unreadAnnouncementCount: Int { announcements.items.count { !settings.readAnnouncements.contains($0.id) } }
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
		let names = codes.map { ($0, Locale(identifier: "fr_FR").localizedString(forRegionCode: $0) ?? $0) }.sorted { $0.1 < $1.1 }
		List(names, id: \.0) { code, name in
			Toggle("\(code.flag)  \(name)", isOn: $settings.countries.contains(code))
				.disabled(settings.countries == [code])
		}
		.navigationTitle("Pays à afficher")
	}
}

private struct AnnouncementsView: View {
	@Environment(AppModel.self) private var model

	var body: some View {
		let announcements = model.announcements.items
		List(announcements) { announcement in
			VStack(alignment: .leading, spacing: 6) {
				Chip(text: announcement.isOutage ? "Incident" : "Information", tone: announcement.isOutage ? .red : .sky)
				Text(announcement.title).font(.achemine(.headline, bold: true))
				if let content = announcement.content { Text(model.catalog.plainText(content)).font(.achemine(.callout)) }
				Text("Publiée le \(announcement.date.date.formatted("d MMMM yyyy"))").font(.achemine(.caption)).foregroundStyle(.secondary)
			}
			.padding(.vertical, 4)
		}
		.overlay { if announcements.isEmpty { ContentUnavailableView("Aucune actualité pour le moment", systemImage: "megaphone") } }
		.navigationTitle("Actualités")
		.refreshable { await model.announcements.load() }
		.onAppear { model.settings.readAnnouncements.formUnion(announcements.map(\.id)) }
	}
}

private struct AboutView: View {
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
			Section(title: "Liens") {
				Link("bus-tracker.fr", destination: Site.page(""))
				Link("Attributions des sources", destination: Site.page("attributions"))
				Link("Mentions légales", destination: Site.page("legal"))
			}
			Section { LabeledContent("Version", value: Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "—") }
		}
		.navigationTitle("À propos")
		.navigationBarTitleDisplayMode(.inline)
	}
}
