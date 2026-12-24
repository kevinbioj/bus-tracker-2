package fr.kevinbioj.bustracker.support

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ColorsTest {
	@Test
	fun `codes hexadécimaux, dans toutes leurs écritures`() {
		assertEquals(0xFF8B1A4B.toInt(), parseHex("#8B1A4B"))
		assertEquals(0xFFFFEEAA.toInt(), parseHex("fea"))
		assertNull(parseHex("rouge"))
	}
}
