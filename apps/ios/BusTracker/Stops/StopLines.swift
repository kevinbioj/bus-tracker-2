import SwiftUI

struct PlatformLines: View {
	let platform: StopResult
	var limit = Int.max
	var showsLogos = true
	@Environment(AppModel.self) private var model

	var body: some View {
		let services = platform.services
		let shown = Array(services.prefix(limit))
		VStack(alignment: .leading, spacing: 6) {
			ForEach(platform.networks) { network in
				let rows = shown.filter { $0.networkId == network.id }
				if !rows.isEmpty {
					let grid = grid(rows, last: shown.last?.id, hiddenCount: services.count - shown.count)
					if showsLogos { grid.beside(NetworkLogo(network: model.catalog.network(network.id))) } else { grid }
				}
			}
		}
	}

	private func grid(_ services: [StopResult.Service], last: String?, hiddenCount: Int) -> some View {
		Grid(alignment: .leading, horizontalSpacing: 10, verticalSpacing: 6) {
			ForEach(services) { service in
				GridRow {
					LineBadge.atStop(service.line)
					HStack(spacing: 10) {
						Text(service.destination).font(.achemine(.subheadline)).lineLimit(1)
						if hiddenCount > 0, service.id == last {
							Text("+ \(hiddenCount)")
								.font(.achemine(.subheadline, bold: true))
								.foregroundStyle(.secondary)
								.fixedSize()
								.accessibilityLabel(hiddenCount == 1 ? "et une autre ligne" : "et \(hiddenCount) autres lignes")
						}
					}
				}
			}
		}
	}
}

struct NetworkLines: View {
	let network: Network?
	let lines: [Line]

	var body: some View {
		if lines.isEmpty {
			NetworkLogo(network: network).stopLogoFrame()
		} else {
			FlowLayout(spacing: 4) {
				ForEach(lines) { LineBadge.atStop($0) }
			}
			.beside(NetworkLogo(network: network))
		}
	}
}

extension LineBadge {
	fileprivate static let stopHeight: CGFloat = 22

	fileprivate static func atStop(_ line: Line) -> LineBadge { .init(line: line, height: stopHeight, maxWidth: 72) }
}

extension NetworkLogo {
	fileprivate func stopLogoFrame() -> some View { frame(width: 44, height: LineBadge.stopHeight) }
}

extension View {
	fileprivate func beside(_ logo: NetworkLogo) -> some View {
		HStack(alignment: .top, spacing: 8) {
			logo.stopLogoFrame()
			padding(.leading, 9).overlay(alignment: .leading) { Rectangle().fill(Color(.separator)).frame(width: 1) }
		}
	}
}
