import SwiftUI

struct MissionCode: View {
	let code: String

	var body: some View { Text(code).font(.caption2.monospaced().bold()).foregroundStyle(.secondary) }
}

struct OnDemandMark: View {
	let onDemand: OnDemand

	var body: some View {
		Image(systemName: onDemand.symbol).font(.caption2).foregroundStyle(.secondary).accessibilityLabel(onDemand.label)
	}
}
