import SwiftUI

struct FoldingChip: Identifiable {
	let id: String
	let symbol: String
	let label: String
	let tone: Chip.Tone
	var opticalOffset: CGFloat = 0
	var open: (() -> Void)?
}

extension AppModel {
	func hasInfo(_ chips: [FoldingChip], alerts: [ServiceAlert], networkIds: [Int]) -> Bool {
		!chips.isEmpty || !alerts.isEmpty || !catalog.annotated(networkIds).isEmpty
	}
}

struct InfoChips<Leading: View, Trailing: View>: View {
	private static var notesId: String { "notes" }

	let chips: [FoldingChip]
	let alertsTitle: LocalizedStringKey
	let alerts: [ServiceAlert]
	let networkIds: [Int]
	@ViewBuilder let leading: (_ isCompact: Bool, _ reservesWidth: Bool) -> Leading
	@ViewBuilder let trailing: (_ isCompact: Bool) -> Trailing
	@Environment(AppModel.self) private var model
	@State private var expanded: String?
	@State private var availableWidth: CGFloat = 0
	@State private var foldedWidth: CGFloat = 0
	@State private var widths: [String: CGFloat] = [:]

	private var hasNotes: Bool { !model.catalog.annotated(networkIds).isEmpty }

	private var unfolded: Set<String> {
		if let expanded { return [expanded] }
		guard availableWidth > 0, foldedWidth > 0 else { return [] }
		var free = availableWidth - foldedWidth
		var unfolded: Set<String> = []
		for id in chips.map(\.id) + (hasNotes ? [Self.notesId] : []) {
			guard let width = widths[id], width - Chip.minimumSize <= free else { continue }
			free -= width - Chip.minimumSize
			unfolded.insert(id)
		}
		return unfolded
	}

	var body: some View {
		row(unfolded, isCompact: expanded != nil, reservesWidth: false)
			.frame(minWidth: 0, maxWidth: .infinity, alignment: .leading)
			.background(alignment: .leading) { measures.hidden() }
			.onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width in resize(from: availableWidth) { availableWidth = width } }
			.sensoryFeedback(.selection, trigger: expanded)
			.task(id: expanded) {
				guard expanded != nil else { return }
				try? await Task.sleep(for: .seconds(3))
				if !Task.isCancelled { withAnimation(.folding) { expanded = nil } }
			}
	}

	private var measures: some View {
		ZStack {
			row([], isCompact: false, reservesWidth: true).fixedSize()
				.onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width in resize(from: foldedWidth) { foldedWidth = width } }
			ForEach(chips) { chip in
				label(chip, isUnfolded: true).fixedSize()
					.onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width in resize(from: widths[chip.id]) { widths[chip.id] = width } }
			}
			if hasNotes {
				NotesButton(networkIds: networkIds).fixedSize()
					.onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width in resize(from: widths[Self.notesId]) { widths[Self.notesId] = width } }
			}
		}
	}

	private func resize(from known: CGFloat?, _ update: () -> Void) {
		withAnimation(known ?? 0 == 0 ? nil : .folding, update)
	}

	private func row(_ unfolded: Set<String>, isCompact: Bool, reservesWidth: Bool) -> some View {
		HStack(spacing: 6) {
			leading(isCompact, reservesWidth)
			ForEach(chips) { chip in
				let isUnfolded = unfolded.contains(chip.id)
				Button { touch(chip, isUnfolded: isUnfolded) } label: { label(chip, isUnfolded: isUnfolded) }
					.buttonStyle(.plain)
					.accessibilityLabel(chip.label)
			}
			AlertsButton(title: alertsTitle, alerts: alerts)
			NotesButton(networkIds: networkIds, isFolded: !unfolded.contains(Self.notesId))
			trailing(isCompact)
		}
	}

	private func touch(_ chip: FoldingChip, isUnfolded: Bool) {
		if isUnfolded { chip.open?() }
		withAnimation(.folding) { expanded = isUnfolded ? nil : chip.id }
	}

	private func label(_ chip: FoldingChip, isUnfolded: Bool) -> some View {
		HStack(spacing: 5) {
			Image(systemName: chip.symbol).font(.system(size: 13, weight: .semibold)).offset(x: chip.opticalOffset)
			if isUnfolded {
				Text(chip.label).font(.achemine(.footnote, bold: true)).lineLimit(1).minimumScaleFactor(0.8).transition(.opacity)
				if chip.open != nil { Image(systemName: "chevron.right").font(.caption2.bold()).opacity(0.7).transition(.opacity) }
			}
		}
		.chip(chip.tone, isStretched: isUnfolded)
	}
}

extension Animation {
	fileprivate static let folding = Animation.snappy(duration: 0.28)
}
