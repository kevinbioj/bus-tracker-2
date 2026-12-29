import SwiftUI

struct JourneyActivityView: View {
	let id: Int
	@Environment(AppModel.self) private var model
	@State private var journey: JourneyActivity?

	var body: some View {
		let line = model.catalog.line(journey?.lineId)
		let timeZone = model.catalog.timeZone(ofNetwork: line?.networkId)
		List {
			if let journey {
				Section {
					ForEach(journey.calls, id: \.order) { call in
						let isSkipped = call.callStatus == .skipped
						HStack {
							Text(call.stopName).font(.achemine(.subheadline)).strikethrough(isSkipped)
							Spacer()
							Text(call.aimedTime.time(in: timeZone)).font(.achemine(.subheadline)).foregroundStyle(.secondary)
							Text(isSkipped ? String(localized: "Supp.") : call.realTime.time(in: timeZone))
								.font(.achemine(.subheadline, bold: true))
								.foregroundStyle(isSkipped ? Color.cancelled : call.realTime == nil ? .secondary : .onTime)
								.frame(width: 52, alignment: .trailing)
						}
					}
				} header: {
					HStack {
						Text("Arrêt")
						Spacer()
						Text("Prévu")
						Text("Réel").frame(width: 52, alignment: .trailing)
					}
				}
			}
		}
		.listStyle(.plain)
		.overlay { if journey == nil { ProgressView() } }
		.navigationTitle(journey?.terminus.name ?? String(localized: "Course"), subtitle: line?.label)
		.navigationBarTitleDisplayMode(.inline)
		.task {
			await poll(every: Fleet.refreshInterval) {
				guard let loaded = await API.fetch(.journeyActivity(id)) else { return }
				journey = loaded
				model.catalog.ensureLines([loaded.lineId])
			}
		}
	}
}
