package fr.kevinbioj.bustracker.support

import kotlinx.serialization.json.Json

val json = Json {
	ignoreUnknownKeys = true
	coerceInputValues = true
	explicitNulls = false
}
