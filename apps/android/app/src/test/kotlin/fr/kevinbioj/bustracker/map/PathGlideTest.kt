package fr.kevinbioj.bustracker.map

import fr.kevinbioj.bustracker.journeys.EncodedJourneyPaths
import fr.kevinbioj.bustracker.journeys.JourneyPath
import fr.kevinbioj.bustracker.support.Coordinate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PathGlideTest {
	/** De (0, 0) à (0, 0.01), puis (0.01, 0.01) : un virage à angle droit, à 1,1 km de chaque bout. */
	private val corner = JourneyPath(EncodedJourneyPaths(EncodedJourneyPaths.Path("???_pR_pR?")))

	/** Même route à l'aller et au retour. */
	private val roundTrip = JourneyPath(EncodedJourneyPaths(EncodedJourneyPaths.Path("???_pR?~oR")))

	private fun assertNear(expected: Coordinate, actual: Coordinate) = assertEquals(0.0, expected.metersTo(actual), 0.5)

	@Test
	fun `prend le virage au lieu de le couper`() {
		val glide = PathGlide.along(corner, Coordinate(0.0, 0.008), Coordinate(0.002, 0.01))!!
		assertNear(Coordinate(0.0, 0.008), glide.coordinate(0.0))
		assertNear(Coordinate(0.0, 0.01), glide.coordinate(0.5))
		assertNear(Coordinate(0.002, 0.01), glide.coordinate(1.0))
	}

	@Test
	fun `part et arrive aux positions relevées, même à côté du tracé`() {
		val (from, to) = Coordinate(0.0001, 0.008) to Coordinate(0.002, 0.0098)
		val glide = PathGlide.along(corner, from, to)!!
		assertNear(from, glide.coordinate(0.0))
		assertNear(to, glide.coordinate(1.0))
	}

	@Test
	fun `va tout droit si un point est hors du tracé`() {
		assertNull(PathGlide.along(corner, Coordinate(0.0, 0.008), Coordinate(0.002, 0.012)))
		assertNull(PathGlide.along(corner, Coordinate(0.001, 0.008), Coordinate(0.002, 0.01)))
	}

	@Test
	fun `ne traverse pas la ville après une longue absence`() {
		assertNull(PathGlide.along(corner, Coordinate(0.0, 0.0), Coordinate(0.0, 0.0095)))
	}

	@Test
	fun `ne fait pas demi-tour quand le tracé repasse au même endroit`() {
		val glide = PathGlide.along(roundTrip, Coordinate(0.0, 0.002), Coordinate(0.0, 0.004))
		assertNotNull(glide)
		assertNear(Coordinate(0.0, 0.003), glide!!.coordinate(0.5))
	}
}
