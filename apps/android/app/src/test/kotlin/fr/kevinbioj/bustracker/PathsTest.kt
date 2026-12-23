package fr.kevinbioj.bustracker

import fr.kevinbioj.bustracker.app.JourneyState
import fr.kevinbioj.bustracker.data.Call
import fr.kevinbioj.bustracker.data.EncodedJourneyPaths
import fr.kevinbioj.bustracker.data.EncodedLinePath
import fr.kevinbioj.bustracker.data.JourneyPath
import fr.kevinbioj.bustracker.support.Coordinate
import fr.kevinbioj.bustracker.support.PathCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Chaînes produites par `libraries/contracts/src/line-paths.ts` : ce que le serveur envoie vraiment. */
class PathsTest {
	/** De (0, 0) à (0, 0.01), puis (0.01, 0.01) : deux côtés de même longueur. */
	private fun corner(distances: String? = null) =
		JourneyPath(EncodedJourneyPaths(EncodedJourneyPaths.Path("???_pR_pR?", distances)))

	@Test
	fun `tracé de ligne, dans ses deux versions`() {
		val current = EncodedLinePath(v = 2, segments = listOf("ojwh}AfabbAf^vj@", "_c`|@_c`|@")).coordinates
		// Un segment d'un seul point ne se trace pas.
		assertEquals(listOf(listOf(Coordinate(49.443, -1.0993), Coordinate(49.4425, -1.1))), current)
		// Exemple de référence de l'algorithme de Google, au facteur de la première version.
		val old = EncodedLinePath(v = 1, segments = listOf("_p~iF~ps|U_ulLnnqC_mqNvxq`@")).coordinates
		assertEquals(listOf(listOf(Coordinate(38.5, -120.2), Coordinate(40.7, -120.95), Coordinate(43.252, -126.453))), old)
	}

	@Test
	fun `une chaîne tronquée ne donne pas de tracé partiel`() {
		assertEquals(emptyList<Coordinate>(), PathCodec.points("_p~iF~ps|U_ulL", 1e5))
	}

	@Test
	fun `distances, dont une absente`() {
		assertEquals(listOf(0.0, null, 2.5), PathCodec.distances("?!g{C", 3))
	}

	@Test
	fun `le tracé se coupe à hauteur du véhicule`() {
		val path = corner()
		// À 100 m au nord du milieu du premier côté.
		val progress = path.progress(Coordinate(0.001, 0.005), traveled = null)
		assertEquals(0.25, progress, 1e-6)
		val (past, future) = path.split(progress)
		assertEquals(0.005, past.last().longitude, 1e-9)
		assertEquals(past.last(), future.first())
		assertEquals(path.coordinates.first(), past.first())
		assertEquals(path.coordinates.last(), future.last())
	}

	@Test
	fun `aux terminus, un seul côté reste`() {
		assertTrue(corner().split(0.0).first.isEmpty())
		assertTrue(corner().split(1.0).second.isEmpty())
	}

	@Test
	fun `la distance parcourue prime sur la position`() {
		assertEquals(0.75, corner("?o}@o}@").progress(Coordinate(0.0, 0.0), traveled = 1.5), 1e-6)
	}

	@Test
	fun `le terminus n'est quitté que pour un arrêt situé plus loin`() {
		fun call(order: Int, longitude: Double?) = Call(
			aimedTime = "", stopRef = "", stopName = "", stopOrder = order, latitude = longitude?.let { 0.0 }, longitude = longitude,
			callStatus = "SCHEDULED",
		)
		val located = JourneyState(path = corner())
		assertFalse(located.isPastOrigin(call(1, longitude = 0.0)))
		assertTrue(located.isPastOrigin(call(1, longitude = 0.002)))
		// Sans tracé, ou sans position, seul le rang renseigne.
		assertFalse(JourneyState().isPastOrigin(call(1, longitude = 0.002)))
		assertTrue(JourneyState().isPastOrigin(call(2, longitude = 0.0)))
		assertTrue(located.isPastOrigin(call(2, longitude = null)))
	}
}
