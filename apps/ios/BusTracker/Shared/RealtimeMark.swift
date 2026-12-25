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
