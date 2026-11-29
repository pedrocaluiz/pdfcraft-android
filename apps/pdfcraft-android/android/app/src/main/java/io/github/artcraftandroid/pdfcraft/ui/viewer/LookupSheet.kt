package io.github.artcraftandroid.pdfcraft.ui.viewer

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.artcraftandroid.pdfcraft.R
import io.github.artcraftandroid.pdfcraft.engine.LookupResult
import io.github.artcraftandroid.pdfcraft.ui.AppViewModel
import io.github.artcraftandroid.pdfcraft.ui.LucideIcons
import io.github.artcraftandroid.pdfcraft.ui.OpenDocument
import io.github.artcraftandroid.pdfcraft.ui.PdfSheet
import io.github.artcraftandroid.pdfcraft.ui.SheetDivider
import io.github.artcraftandroid.pdfcraft.ui.SheetRow
import io.github.artcraftandroid.pdfcraft.ui.SheetTitle
import io.github.artcraftandroid.pdfcraft.ui.pdfColors
import kotlinx.coroutines.CancellationException

enum class LookupAction(val label: Int) {
    Translate(R.string.lookup_translate),
    Dictionary(R.string.lookup_dictionary),
    GoogleTranslate(R.string.lookup_google_translate),
}

private const val MAX_LOOKUP_CHARACTERS = 2_000

@Composable
fun LookupSheet(
    vm: AppViewModel,
    doc: OpenDocument,
    action: LookupAction,
    change: (LookupAction) -> Unit,
    onAnnotate: () -> Unit,
    close: () -> Unit,
) {
    val range = doc.selection.selection?.range ?: return
    val c = pdfColors
    var attempt by remember { mutableIntStateOf(0) }
    val allowed = doc.info.allowsCopying
    var query by remember(doc, range, allowed) { mutableStateOf("") }
    var result by remember(doc, range, allowed, action, attempt) { mutableStateOf<LookupResult?>(null) }
    var status by remember(doc, range, allowed, action, attempt) {
        mutableIntStateOf(when (action) {
            LookupAction.Translate -> R.string.lookup_working
            LookupAction.Dictionary -> R.string.lookup_searching
            LookupAction.GoogleTranslate -> R.string.lookup_opening_google
        })
    }
    var retry by remember(doc, range, allowed, action, attempt) { mutableStateOf(false) }
    val translator = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {}
    val launchTranslator: (android.content.Intent) -> Unit = { translator.launch(it) }

    LaunchedEffect(doc, range, allowed, action, attempt) {
        if (!allowed) {
            status = R.string.msg_copy_not_allowed
            return@LaunchedEffect
        }
        try {
            val source = doc.selection.text()?.trim().orEmpty()
            when {
                source.isBlank() -> status = R.string.lookup_select_text
                source.codePointCount(0, source.length) > MAX_LOOKUP_CHARACTERS -> status = R.string.lookup_too_long
                else -> {
                    query = source
                    when (action) {
                        LookupAction.Translate -> result = vm.offlineLookup.translate(source)
                        LookupAction.Dictionary -> {
                            result = vm.offlineLookup.define(source)
                            if (result == null) status = R.string.lookup_no_definition
                        }
                        LookupAction.GoogleTranslate -> {
                            if (openGoogleTranslation(source, launchTranslator)) close()
                            else status = R.string.lookup_google_unavailable
                        }
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            status = if (action == LookupAction.Translate) R.string.lookup_offline_interrupted else R.string.lookup_failed
            retry = action != LookupAction.GoogleTranslate
        } catch (_: LinkageError) {
            status = R.string.lookup_failed
        }
    }

    PdfSheet(onDismiss = close, maxHeightFraction = 0.72f) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            SheetTitle(stringResource(R.string.lookup_title))
            Row(Modifier.fillMaxWidth()) {
                for (option in listOf(LookupAction.Translate, LookupAction.Dictionary)) {
                    androidx.compose.material3.TextButton(
                        onClick = { change(option) },
                        modifier = Modifier.weight(1f).semantics { selected = option == action },
                    ) {
                        Text(stringResource(option.label), color = if (option == action) c.accent else c.text)
                    }
                }
            }
            SheetDivider()
            Column(Modifier.padding(horizontal = 16.dp)) {
                if (query.isNotEmpty()) Text(
                    query,
                    color = c.textSecondary,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
                val current = result
                Text(
                    current?.text ?: stringResource(status),
                    color = c.text,
                    fontSize = 16.sp,
                    modifier = Modifier.padding(vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
                )
                current?.credit?.let { Text(it, color = c.textSecondary, fontSize = 12.sp) }
            }
            result?.let { current -> SheetRow(null, stringResource(R.string.lookup_copy_result), { vm.copyText(current.text) }) }
            if (allowed && query.isNotEmpty()) {
                if (action == LookupAction.GoogleTranslate) {
                    SheetRow(null, stringResource(R.string.lookup_copy_open_web), {
                        vm.copyText(query)
                        if (openGoogleTranslationWebsite(launchTranslator)) close()
                        else status = R.string.lookup_website_unavailable
                    })
                } else {
                    SheetRow(null, stringResource(R.string.lookup_open_google), { change(LookupAction.GoogleTranslate) })
                }
            }
            if (retry) SheetRow(null, stringResource(R.string.lookup_retry), { attempt++ })
            if (doc.info.allowsAnnotation) {
                SheetRow(LucideIcons.Highlighter, stringResource(R.string.viewer_show_selection_markup), onAnnotate)
            }
            SheetRow(null, stringResource(R.string.viewer_close), close)
        }
    }
}
