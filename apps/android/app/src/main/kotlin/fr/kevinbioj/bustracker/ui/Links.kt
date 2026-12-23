package fr.kevinbioj.bustracker.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.net.toUri

fun Context.share(url: String) {
	val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url)
	startActivity(Intent.createChooser(intent, null))
}

fun Context.browse(url: String) {
	try {
		startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
	} catch (error: ActivityNotFoundException) {
		Log.w("Links", "Aucune app pour ouvrir $url", error)
	}
}
