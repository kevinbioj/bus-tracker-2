package fr.kevinbioj.bustracker.journeys

import fr.kevinbioj.bustracker.support.Coordinate

/** Écriture compacte des tracés, d'après `libraries/contracts/src/line-paths.ts`. */
object PathCodec {
	private class Reader(private val text: String) {
		private var index = 0

		val isAtEnd: Boolean get() = index >= text.length

		/** « ! » tient lieu de distance absente. */
		fun skipMissing(): Boolean {
			if (isAtEnd || text[index] != '!') return false
			index++
			return true
		}

		fun next(): Double? {
			var result = 0L
			var shift = 0
			while (true) {
				if (index >= text.length || shift >= 60) return null
				val byte = text[index++].code - 63
				result = result or ((byte and 0x1F).toLong() shl shift)
				shift += 5
				if (byte < 0x20) break
			}
			return (if (result and 1L == 1L) -((result + 1) / 2) else result / 2).toDouble()
		}
	}

	fun points(encoded: String, factor: Double): List<Coordinate> {
		val reader = Reader(encoded)
		val points = ArrayList<Coordinate>()
		var latitude = 0.0
		var longitude = 0.0
		while (!reader.isAtEnd) {
			latitude += reader.next() ?: return emptyList()
			longitude += reader.next() ?: return emptyList()
			points += Coordinate(latitude / factor, longitude / factor)
		}
		return points
	}

	fun distances(encoded: String, count: Int): List<Double?> {
		val reader = Reader(encoded)
		var distance = 0.0
		return List(count) {
			if (reader.isAtEnd || reader.skipMissing()) {
				null
			} else {
				distance += reader.next() ?: 0.0
				distance / 1000
			}
		}
	}
}
