import Foundation

extension Board {
	/// Ce que montre la galerie, avant tout réglage.
	static var sample: Board {
		let now = Date.now
		let metro = #"{"id":1,"number":"Métro","girouetteNumber":"M","color":"123E8B","textColor":"FFFFFF"}"#
		let t1 = #"{"id":2,"number":"T1","color":"E63027","textColor":"FFFFFF"}"#
		let t2 = #"{"id":3,"number":"T2","color":"008F5B","textColor":"FFFFFF"}"#
		let t3 = #"{"id":4,"number":"T3","color":"6D1C74","textColor":"FFFFFF"}"#
		let f5 = #"{"id":5,"number":"F5","color":"AFCA0B","textColor":"1D1D1B"}"#
		let passages = [
			(metro, "Boulingrin", 2, true), (t1, "Mont aux Malades", 4, true), (f5, "Mairie", 7, false), (t3, "Monet", 9, true),
			(metro, "Technopôle", 11, true), (t2, "Tamarelle", 14, true), (t1, "CHU Charles Nicolle", 16, false),
			(metro, "Georges Braque", 19, false), (f5, "Mairie", 22, false), (t3, "Durécu-Lavoisier", 24, false),
			(metro, "Boulingrin", 26, false), (t1, "Mont aux Malades", 29, false), (t2, "Tamarelle", 32, false), (metro, "Technopôle", 34, false),
		].enumerated().compactMap { index, passage -> Passage? in
			let (line, destination, minutes, isRealtime) = passage
			// Une demi-minute de marge : l'aperçu ne doit pas perdre une minute le temps d'apparaître.
			let time = now.addingTimeInterval(Double(minutes) * 60 + 30).formatted("yyyy-MM-dd'T'HH:mm:ssxxx")
			let expected = isRealtime ? #""expectedTime":"\#(time)","# : ""
			let platform = ["Technopôle", "Georges Braque"].contains(destination) ? "2" : "1"
			let departure = """
				{"stopRef":"\(platform)","stopName":"","destination":"\(destination)","aimedTime":"\(time)",\(expected)"callStatus":"SCHEDULED","tracked":false}
				"""
			guard let line = decode(Line.self, line), let departure = decode(Departure.self, departure) else { return nil }
			return .init(id: index, departure: departure, line: .init(line: line))
		}
		return .init(stopName: "Théâtre des Arts", passages: passages, loadedAt: now, end: now.addingTimeInterval(3600))
	}

	static var lineSample: Board {
		let sample = sample
		let line = sample.passages.first?.line
		return .init(
			stopName: sample.stopName, line: line, passages: sample.passages.filter { $0.line.line.id == line?.line.id },
			loadedAt: sample.loadedAt, end: sample.end)
	}

	private static func decode<Value: Decodable>(_ type: Value.Type, _ json: String) -> Value? {
		try? JSONDecoder().decode(type, from: Data(json.utf8))
	}
}
