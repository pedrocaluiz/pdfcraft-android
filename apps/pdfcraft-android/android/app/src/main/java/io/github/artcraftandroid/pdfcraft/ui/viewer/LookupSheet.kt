package io.github.artcraftandroid.pdfcraft.ui.viewer

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.artcraftandroid.pdfcraft.R
import io.github.artcraftandroid.pdfcraft.engine.LookupResult
import io.github.artcraftandroid.pdfcraft.ui.AppViewModel
import io.github.artcraftandroid.pdfcraft.ui.BarIcon
import io.github.artcraftandroid.pdfcraft.ui.LucideIcons
import io.github.artcraftandroid.pdfcraft.ui.OpenDocument
import io.github.artcraftandroid.pdfcraft.ui.PdfSheet
import io.github.artcraftandroid.pdfcraft.ui.SheetDivider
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
    val tryOnline = action == LookupAction.Translate && vm.onlineTranslation
    var confirmOnline by remember { mutableStateOf(false) }
    var query by remember(doc, range, allowed) { mutableStateOf("") }
    var result by remember(doc, range, allowed, action, attempt, tryOnline) { mutableStateOf<LookupResult?>(null) }
    var status by remember(doc, range, allowed, action, attempt, tryOnline) {
        mutableIntStateOf(when (action) {
            LookupAction.Translate -> R.string.lookup_working
            LookupAction.Dictionary -> R.string.lookup_searching
            LookupAction.GoogleTranslate -> R.string.lookup_opening_google
        })
    }
    var retry by remember(doc, range, allowed, action, attempt, tryOnline) { mutableStateOf(false) }
    var externalStatus by remember(doc, range, allowed, action) { mutableIntStateOf(0) }
    val translator = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {}
    val launchTranslator: (android.content.Intent) -> Unit = { translator.launch(it) }

    fun openExternal(source: String) {
        if (openGoogleTranslation(source, launchTranslator)) close()
        else externalStatus = R.string.lookup_google_unavailable
    }

    LaunchedEffect(doc, range, allowed, action, attempt, tryOnline) {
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
                        LookupAction.Translate -> {
                            val online = if (tryOnline) {
                                status = R.string.lookup_working_online
                                vm.onlineLookup.translate(source)
                            } else null
                            result = online ?: run {
                                status = R.string.lookup_working
                                vm.offlineLookup.translate(source)
                            }
                        }
                        LookupAction.Dictionary -> {
                            result = vm.offlineLookup.define(source)
                            if (result == null) status = R.string.lookup_no_definition
                        }
                        LookupAction.GoogleTranslate -> openExternal(source)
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

    val current = result
    val message = if (action == LookupAction.GoogleTranslate && externalStatus != 0) externalStatus else status
    val busy = current == null && message in setOf(R.string.lookup_working, R.string.lookup_working_online, R.string.lookup_searching, R.string.lookup_opening_google)

    PdfSheet(onDismiss = close, maxHeightFraction = 0.76f, handleHeight = 18.dp) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = 640.dp).fillMaxWidth()) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.lookup_title),
                        color = c.text,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    BarIcon(LucideIcons.X, stringResource(R.string.viewer_close), close, iconSize = 21.dp)
                }
                Row(
                    Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 12.dp)
                        .clip(RoundedCornerShape(10.dp)).background(c.surfaceRaised).padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    for (option in listOf(LookupAction.Translate, LookupAction.Dictionary)) {
                        val selectedTab = option == action
                        TextButton(
                            onClick = { change(option) },
                            shape = RoundedCornerShape(7.dp),
                            colors = androidx.compose.material3.ButtonDefaults.textButtonColors(
                                containerColor = if (selectedTab) c.pressed else c.surfaceRaised,
                            ),
                            modifier = Modifier.weight(1f).semantics { selected = selectedTab },
                        ) {
                            Text(
                                stringResource(
                                    if (option == LookupAction.Translate && vm.onlineTranslation) R.string.lookup_translate_with_fallback else option.label,
                                ),
                                color = if (selectedTab) c.accent else c.text,
                                fontWeight = if (selectedTab) FontWeight.SemiBold else FontWeight.Normal,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(c.surfaceRaised).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (query.isNotEmpty()) {
                        Text(query, color = c.textSecondary, fontSize = 14.sp, lineHeight = 21.sp)
                    }
                    Row(
                        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (busy) CircularProgressIndicator(Modifier.size(16.dp), color = c.accent, strokeWidth = 2.dp)
                        val translation = current != null && action == LookupAction.Translate
                        Text(
                            current?.text ?: stringResource(message),
                            color = c.text,
                            fontSize = if (translation) 26.sp else 16.sp,
                            lineHeight = if (translation) 34.sp else 24.sp,
                            fontWeight = if (translation) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    }
                    val sourceLabel = current?.credit ?: if (current != null && tryOnline) stringResource(R.string.lookup_offline_result) else null
                    sourceLabel?.let { Text(it, color = c.textSecondary, fontSize = 12.sp, lineHeight = 17.sp) }
                }
                Row(
                    Modifier.fillMaxWidth().padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (action == LookupAction.Translate && allowed) {
                        TextButton(
                            onClick = {
                                if (tryOnline) vm.updateOnlineTranslation(false)
                                else confirmOnline = true
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                stringResource(if (tryOnline) R.string.lookup_use_offline else R.string.lookup_use_online),
                                color = c.accent,
                                textAlign = TextAlign.Center,
                            )
                        }
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                    if (current != null) {
                        BarIcon(LucideIcons.Copy, stringResource(R.string.lookup_copy_result), { vm.copyText(current.text) })
                    }
                    if (allowed && query.isNotEmpty()) {
                        BarIcon(LucideIcons.ExternalLink, stringResource(R.string.lookup_open_google), { openExternal(query) })
                    }
                    if (doc.info.allowsAnnotation) {
                        BarIcon(LucideIcons.Highlighter, stringResource(R.string.viewer_show_selection_markup), onAnnotate)
                    }
                }
                if (externalStatus != 0 && allowed && query.isNotEmpty()) {
                    SheetDivider()
                    if (action != LookupAction.GoogleTranslate) {
                        Text(
                            stringResource(externalStatus), color = c.textSecondary,
                            modifier = Modifier.padding(top = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    }
                    TextButton(onClick = {
                        vm.copyText(query)
                        if (openGoogleTranslationWebsite(launchTranslator)) close()
                        else externalStatus = R.string.lookup_website_unavailable
                    }) { Text(stringResource(R.string.lookup_copy_open_web), color = c.accent) }
                }
                if (retry) TextButton(onClick = { attempt++ }) {
                    Text(stringResource(R.string.lookup_retry), color = c.accent)
                }
            }
        }
    }
    if (confirmOnline) {
        AlertDialog(
            onDismissRequest = { confirmOnline = false },
            title = { Text(stringResource(R.string.lookup_use_online)) },
            text = { Text(stringResource(R.string.lookup_online_consent)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmOnline = false
                    vm.updateOnlineTranslation(true)
                }) { Text(stringResource(R.string.lookup_enable_online)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmOnline = false }) { Text(stringResource(R.string.common_cancel)) }
            },
        )
    }
}
