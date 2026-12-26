import SwiftUI

struct RealtimeMark: View {
	var body: some View {
		Image(systemName: "dot.radiowaves.up.forward")
			.font(.system(size: 9, weight: .bold))
			// Les ondes partent de l'heure, à droite, comme sur la version web.
			.scaleEffect(x: -1)
			.accessibilityLabel("Temps réel")
	}
}

struct TimeMark: View {
	let text: String
	var spokenText: String?
	let isRealtime: Bool
	let isStruck: Bool

	var body: some View {
		HStack(alignment: .top, spacing: 2) {
			if isRealtime { RealtimeMark() }
			Text(text).strikethrough(isStruck).accessibilityLabel(spokenText ?? text)
		}
	}
}
