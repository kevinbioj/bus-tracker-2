package fr.kevinbioj.bustracker.app

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf

val LocalModel = staticCompositionLocalOf<AppModel> { error("Modèle absent") }

/** Empile un écran là où se trouve l'appelant : dans son onglet, ou dans la feuille de la carte. */
val LocalNavigate = compositionLocalOf<(Route) -> Unit> { error("Aucune pile d'écrans ici") }
