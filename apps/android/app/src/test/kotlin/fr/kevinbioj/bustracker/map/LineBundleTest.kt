package fr.kevinbioj.bustracker.map

import fr.kevinbioj.bustracker.support.Coordinate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LineBundleTest {
	private val origin = Coordinate(49.44, 1.09)

	/** Points donnés en mètres vers l'est et le nord. */
	private fun path(vararg points: Pair<Int, Int>) =
		points.map { (east, north) -> origin.offset(north = north.toDouble(), east = east.toDouble()) }

	private fun ranks(vararg lines: List<Coordinate>) = LineBundle.paths(lines.map { listOf(it) }).map { pieces -> pieces.map { it.rank } }

	@Test
	fun `une ligne seule reste dans l'axe`() {
		val path = path(0 to 0, 1000 to 0)
		assertEquals(path, LineBundle.paths(listOf(listOf(path))).single().single().coordinates)
		assertEquals(listOf(0.0), ranks(path).single())
	}

	@Test
	fun `trois lignes confondues se rangent de part et d'autre de l'axe`() {
		val path = path(0 to 0, 1000 to 0)
		assertEquals(listOf(listOf(-1.0), listOf(0.0), listOf(1.0)), ranks(path, path, path))
	}

	@Test
	fun `une ligne tracée en sens inverse garde son côté`() {
		val path = path(0 to 0, 1000 to 0)
		// À droite d'un tracé inversé se trouve la gauche du premier : les deux lignes ne se recouvrent pas.
		assertEquals(listOf(listOf(-0.5), listOf(-0.5)), ranks(path, path.reversed()))
	}

	@Test
	fun `deux lignes qui se croisent restent dans l'axe`() {
		assertEquals(listOf(listOf(0.0), listOf(0.0)), ranks(path(0 to 0, 1000 to 0), path(500 to -500, 500 to 500)))
	}

	@Test
	fun `à la sortie du tronc commun, la ligne revient peu à peu dans l'axe`() {
		val (first, second) = ranks(path(0 to 0, 1000 to 0), path(0 to 0, 500 to 0, 500 to 500))
		for ((ranks, start) in listOf(first to -0.5, second to 0.5)) {
			assertEquals(start, ranks.first(), 0.0)
			assertEquals(0.0, ranks.last(), 0.0)
			assertTrue(ranks.zipWithNext().all { (a, b) -> kotlin.math.abs(b - a) < 0.1 })
		}
	}

	@Test
	fun `une ligne sans tracé garde sa place dans la liste`() {
		val path = path(0 to 0, 1000 to 0)
		val paths = LineBundle.paths(listOf(emptyList(), listOf(path)))
		assertTrue(paths[0].isEmpty())
		assertEquals(0.0, paths[1].single().rank, 0.0)
	}
}
