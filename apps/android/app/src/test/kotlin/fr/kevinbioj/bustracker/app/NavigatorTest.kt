package fr.kevinbioj.bustracker.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigatorTest {
	private val journey = Route.Journey("a")

	private fun following() = Navigator().apply {
		openSheet(journey)
		following = Navigator.Following(journey.id, zoom = 15.0)
	}

	@Test
	fun `follows the journey under a stop pushed over it`() {
		val navigator = following()
		navigator.pushSheet(Route.Stop("s"))
		assertTrue(navigator.isFollowing)
		navigator.popSheet()
		assertTrue(navigator.isFollowing)
	}

	@Test
	fun `pauses while another journey is shown`() {
		val navigator = following()
		navigator.pushSheet(Route.Journey("b"))
		assertFalse(navigator.isFollowing)
		navigator.popSheet()
		assertTrue(navigator.isFollowing)
	}

	@Test
	fun `stops with the sheet`() {
		val navigator = following()
		navigator.closeSheet()
		navigator.openSheet(journey)
		assertFalse(navigator.isFollowing)
	}
}
