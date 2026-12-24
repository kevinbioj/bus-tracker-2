nonisolated enum MapTheme: String, Sendable { case auto, light, dark }
nonisolated enum MapBackground: String, Sendable { case standard, satellite }

extension MapTheme: Storable {}
extension MapBackground: Storable {}

nonisolated struct MapStyle: Equatable, Sendable {
	let theme: MapTheme
	let background: MapBackground
}
