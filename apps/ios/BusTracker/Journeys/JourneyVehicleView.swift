import SwiftUI

struct JourneyVehicleView: View {
	let title: String
	let vehicle: Journey.Vehicle
	let openHistory: () -> Void
	/// La course ne dit pas qui exploite le véhicule.
	@State private var operatorName: String?

	var body: some View {
		HalfSheet(title: "\(title)") {
			List {
				Section {
					if let designation = vehicle.designation { LabeledContent("Modèle", value: designation) }
					if let operatorName { LabeledContent("Exploitant", value: operatorName) }
					if let airConditioning = vehicle.airConditioning { LabeledContent("Climatisation", value: airConditioning.state) }
					if let hasUsbPorts = vehicle.usbPorts { LabeledContent("Ports USB", value: hasUsbPorts ? String(localized: "Présents") : String(localized: "Absents")) }
				}
				Section {
					ActionButton(title: "Voir l'historique", symbol: "clock.arrow.circlepath", action: openHistory)
						.listRowInsets(.init())
						.listRowBackground(Color.clear)
				}
			}
			.animation(.default, value: operatorName)
		}
		.task(id: vehicle.id) {
			operatorName = nil
			guard let id = vehicle.id else { return }
			operatorName = await retry(every: 10) { await API.fetch(.vehicle(id)) }?.operator?.name
		}
	}
}

extension Journey.AirConditioning {
	fileprivate var state: String {
		switch self {
		case .present: String(localized: "Fonctionnelle")
		case .outOfService: String(localized: "Hors-service")
		case .absent: String(localized: "Absente")
		}
	}
}
