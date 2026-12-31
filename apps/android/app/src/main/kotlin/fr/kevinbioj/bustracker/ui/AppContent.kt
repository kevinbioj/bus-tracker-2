package fr.kevinbioj.bustracker.ui

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider

fun ComponentActivity.setAppContent(images: ImageStore, content: @Composable () -> Unit) {
	enableEdgeToEdge()
	window.isNavigationBarContrastEnforced = false
	setContent { BusTrackerTheme { CompositionLocalProvider(LocalImages provides images, content = content) } }
}
