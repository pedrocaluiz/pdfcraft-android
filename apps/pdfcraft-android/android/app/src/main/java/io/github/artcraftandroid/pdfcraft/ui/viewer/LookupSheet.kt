package io.github.artcraftandroid.pdfcraft.ui.viewer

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
}

private const val MAX_LOOKUP_CHARACTERS = 2_000

@Composable
fun LookupSheet(vm: AppViewModel, doc: OpenDocument, action: LookupAction, change: (LookupAction) -> Unit, close: () -> Unit) {
    val range = doc.selection.selection?.range ?: return
    val c = pdfColors
    var attempt by remember { mutableIntStateOf(0) }
    var query by remember(doc, range) { mutableStateOf("") }
    var result by remember(doc, range, action, attempt) { mutableStateOf<LookupResult?>(null) }
    var status by remember(doc, range, action, attempt) {
        mutableIntStateOf(if (action == LookupAction.Translate) R.string.lookup_working else R.string.lookup_searching)
    }
    var retry by remember(doc, range, action, attempt) { mutableStateOf(false) }

    LaunchedEffect(doc, range, action, attempt) {
        if (!doc.info.allowsCopying) {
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
                    result = if (action == LookupAction.Dictionary) vm.offlineLookup.define(source) else vm.offlineLookup.translate(source)
                    if (result == null) status = R.string.lookup_no_definition
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            status = R.string.lookup_failed
            retry = true
        } catch (_: LinkageError) {
            status = R.string.lookup_failed
        } catch (_: OutOfMemoryError) {
            status = R.string.lookup_memory
        }
    }

    PdfSheet(onDismiss = close, maxHeightFraction = 0.72f) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            SheetTitle(stringResource(R.string.lookup_title))
            Row(Modifier.fillMaxWidth()) {
                for (option in LookupAction.entries) {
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
                if (query.isNotEmpty()) Text(query, color = c.textSecondary, fontSize = 14.sp, modifier = Modifier.padding(vertical = 8.dp))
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
            if (retry) SheetRow(null, stringResource(R.string.lookup_retry), { attempt++ })
            SheetRow(null, stringResource(R.string.viewer_close), close)
        }
    }
}
