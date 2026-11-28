package io.github.artcraftandroid.pdfcraft.ui.viewer

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri

private const val TRANSLATOR_PACKAGE = "com.google.android.apps.translate"

/** Prefer Android's translation actions, which let the translator choose an overlay when supported. */
internal fun openGoogleTranslation(text: String, launch: (Intent) -> Unit): Boolean {
    val translate = Intent(Intent.ACTION_TRANSLATE).putExtra(Intent.EXTRA_TEXT, text)
    val process = Intent(Intent.ACTION_PROCESS_TEXT).setType("text/plain")
        .putExtra(Intent.EXTRA_PROCESS_TEXT, text)
        .putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    return listOf(translate, Intent(translate).setType("text/plain"), process, send).any { intent ->
        launchTranslator(intent.setPackage(TRANSLATOR_PACKAGE), launch)
    }
}

internal fun openGoogleTranslationWebsite(launch: (Intent) -> Unit): Boolean =
    launchTranslator(Intent(Intent.ACTION_VIEW, Uri.parse("https://translate.google.com/")), launch)

private fun launchTranslator(intent: Intent, launch: (Intent) -> Unit): Boolean = try {
    launch(intent)
    true
} catch (_: ActivityNotFoundException) {
    false
} catch (_: SecurityException) {
    false
}
