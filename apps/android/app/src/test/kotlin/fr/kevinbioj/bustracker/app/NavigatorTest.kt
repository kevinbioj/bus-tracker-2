package fr.kevinbioj.bustracker.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigatorTest {
	private val journey = SheetRoute.Journey("a")

	private fun following() = Navigator().apply {
		openSheet(journey)
		following = Navigator.Following(journey.id, zoom = 15.0)
	}

	@Test
	fun `follows the journey under a stop pushed over it`() {
		val navigator = following()
		navigator.pushSheet(SheetRoute.Stop("s"))
		assertTrue(navigator.isFollowing)
		// La carte, elle, montre l'arrêt.
		assertNull(navigator.accompanied)
		navigator.popSheet()
		assertEquals(navigator.following, navigator.accompanied)
	}

	@Test
	fun `pauses while another journey is shown`() {
		val navigator = following()
		navigator.pushSheet(SheetRoute.Journey("b"))
		assertFalse(navigator.isFollowing)
		navigator.popSheet()
		assertTrue(navigator.isFollowing)
	}

	@Test
	fun `stops with the sheet`() {
		val navigator = following()
		navigator.closeSheet()
		assertNull(navigator.following)
		val replaced = following()
		replaced.openSheet(journey)
		assertFalse(replaced.isFollowing)
	}
}
