import SwiftUI

struct MonthPicker: View {
	let months: [String]
	@Binding var selection: String?

	var body: some View {
		let index = selection.flatMap(months.firstIndex(of:))
		HStack {
			step("chevron.left", "Mois précédent", index.flatMap { $0 > 0 ? months[$0 - 1] : nil })
			Spacer()
			Menu(selection.map(CalendarLabel.month) ?? "") {
				ForEach(months.reversed(), id: \.self) { month in Button(CalendarLabel.month(month)) { selection = month } }
			}
			.font(.achemine(.headline, bold: true))
			Spacer()
			step("chevron.right", "Mois suivant", index.flatMap { $0 < months.count - 1 ? months[$0 + 1] : nil })
		}
		.textCase(nil)
		.sensoryFeedback(.selection, trigger: selection)
	}

	private func step(_ symbol: String, _ title: String, _ target: String?) -> some View {
		Button(title, systemImage: symbol) { selection = target }
			.labelStyle(.iconOnly).font(.achemine(.headline, bold: true)).frame(width: 40, height: 36).disabled(target == nil)
	}
}

struct DayStrip: View {
	let months: [String]
	let activeDays: [String]
	@Binding var selection: String

	var body: some View {
		VStack(spacing: 6) {
			MonthPicker(months: months, selection: .init(get: { String(selection.prefix(7)) }, set: { month in
				if let month, !selection.hasPrefix(month) { selection = "\(month)-01" }
			}))
			ScrollViewReader { proxy in
				ScrollView(.horizontal) {
					HStack(spacing: 6) {
						ForEach(activeDays, id: \.self) { day in
							let isSelected = day == selection
							Button { selection = day } label: {
								VStack(spacing: 1) {
									Text(CalendarLabel.weekday(day)).font(.achemine(.caption2))
									Text(CalendarLabel.dayNumber(day)).font(.achemine(.headline, bold: true))
								}
								.frame(width: 44, height: 46)
								.foregroundStyle(isSelected ? Color.white : .primary)
								.background(isSelected ? Color.branding : Color(.secondarySystemFill), in: .rect(cornerRadius: 10))
							}
							.buttonStyle(.plain)
							.id(day)
						}
					}
				}
				.scrollIndicators(.hidden)
				.onChange(of: activeDays, initial: true) {
					// Au changement de mois, le premier n'est pas forcément un jour actif.
					if !activeDays.isEmpty, !activeDays.contains(selection), let last = activeDays.last { selection = last }
					proxy.scrollTo(selection, anchor: .center)
				}
			}
		}
		.textCase(nil)
	}
}
