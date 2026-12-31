package fr.kevinbioj.bustracker.app

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf

val LocalModel = staticCompositionLocalOf<AppModel> { error("Modèle absent") }

val LocalNavigate = compositionLocalOf<(TabRoute) -> Unit> { error("Aucun onglet ici") }
