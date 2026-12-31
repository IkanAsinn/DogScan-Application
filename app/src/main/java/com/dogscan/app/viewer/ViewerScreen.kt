package com.dogscan.app.viewer

import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.dogscan.app.R
import com.dogscan.app.container
import com.dogscan.app.data.DocItem
import com.dogscan.app.data.DocKind
import com.dogscan.app.data.shareDocument
import com.dogscan.app.tools.Needs
import com.dogscan.app.tools.Tool
import com.dogscan.app.tools.ToolTiles
import com.dogscan.app.ui.BarAction
import com.dogscan.app.ui.DogColors
import com.dogscan.app.ui.IconAction
import com.dogscan.app.ui.ScreenHeader
import kotlinx.coroutines.launch

@Composable
fun ViewerScreen(documentId: String, onBack: () -> Unit, onTool: (Tool) -> Unit) {
    val context = LocalContext.current
    val model = viewModel(key = "viewer-$documentId") { ViewerViewModel(documentId, ViewerDeps.of(context)) }
    val scope = rememberCoroutineScope()
    ViewerContent(
        model, onBack,
        onShare = { item ->
            scope.launch {
                runCatching { shareDocument(context, context.container.documents, item) }
                    .onFailure { Toast.makeText(context, R.string.cannot_open, Toast.LENGTH_LONG).show() }
            }
        },
        onRemove = { item ->
            context.container.scope.launch { context.container.documents.forget(item) }
            onBack()
        },
        onTool = onTool,
    )
}

@Composable
fun ViewerContent(
    model: ViewerViewModel, onBack: () -> Unit, onShare: (DocItem) -> Unit, onRemove: (DocItem) -> Unit, onTool: (Tool) -> Unit = {},
) {
    val content = model.content
    val item = model.item
    val slides = item?.kind == DocKind.POWERPOINT && content is Content.Pages
    if (slides && model.playing) {
        Slideshow(model, content)
        return
    }
    val word = item?.kind == DocKind.WORD
    var webSearch by remember { mutableStateOf(WebSearch()) }
    var webMatches by remember { mutableStateOf(WebMatches()) }
    var showOutline by rememberSaveable { mutableStateOf(false) }
    var showSheets by rememberSaveable { mutableStateOf(false) }
    var showDetails by rememberSaveable { mutableStateOf(false) }
    var showTools by rememberSaveable { mutableStateOf(false) }
    val slideList = rememberLazyGridState()
    BackHandler(model.searchOpen) { model.closeSearch() }

    Column(Modifier.fillMaxSize().background(DogColors.ViewerBackground).imePadding()) {
        if (model.searchOpen) {
            val search = model.search
            val query = if (model.reading) webSearch.query else search.query
            val count = if (model.reading) webMatches.count else search.hits.size
            val current = if (model.reading) webMatches.current else search.current
            val status = when {
                query.isBlank() -> ""
                count > 0 -> stringResource(R.string.match_of, current + 1, count)
                search.running -> stringResource(R.string.searching)
                else -> stringResource(R.string.no_results)
            }
            SearchHeader(
                query, status, count > 0,
                onQuery = {
                    if (model.reading) webSearch = WebSearch(it)
                    model.find(it)
                },
                onStep = {
                    if (model.reading) webSearch = webSearch.copy(step = webSearch.step + 1, forward = it > 0)
                    else model.step(it)
                },
                onClose = {
                    webSearch = WebSearch()
                    model.closeSearch()
                },
            )
        } else {
            val searchable = content is Content.PlainText || content is Content.Pages && item?.kind != DocKind.IMAGE
            Column(Modifier.background(DogColors.Surface)) {
                ScreenHeader(item?.name.orEmpty(), subtitle(model), onBack) {
                    if (searchable) IconAction(R.drawable.ic_search, stringResource(R.string.search_document), model::openSearch)
                    if (item != null) MoreMenu({ showDetails = true }, { onRemove(item) }) { close ->
                        if (word && content is Content.Pages) DropdownMenuItem(
                            { Text(stringResource(if (model.reading) R.string.page_view else R.string.reading_view)) },
                            {
                                close()
                                webSearch = WebSearch()
                                model.showReading(!model.reading)
                            },
                        )
                    }
                }
                HorizontalDivider(color = DogColors.Line)
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (content) {
                Content.Loading -> Loading()
                is Content.Password -> PasswordDialog(content.wrong, model::load, onBack)
                is Content.Failed -> Problem(
                    stringResource(content.message), if (content.canRetry) ({ model.load() }) else null, onBack,
                )
                is Content.Pages -> when {
                    slides -> SlidesView(model, content, slideList)
                    word && model.reading -> Reading(model, webSearch) { webMatches = it }
                    else -> PagesView(
                        content, model.tiles, model.search,
                        if (item?.kind == DocKind.IMAGE) stringResource(R.string.image_description, item.name)
                        else stringResource(R.string.page_of, model.currentPage + 1, content.layout.sizes.size),
                    )
                }
                is Content.Sheets -> SheetView(content.state, model.tiles)
                is Content.PlainText -> TextFileView(content, model.search)
            }
        }

        if (item != null && (content is Content.Pages || content is Content.Sheets || content is Content.PlainText)) {
            val share = stringResource(R.string.share)
            val margin = with(LocalDensity.current) { PageMargin.toPx() }
            val scope = rememberCoroutineScope()
            val context = LocalContext.current
            ViewerBar {
                when {
                    content is Content.Sheets -> {
                        BarAction(R.drawable.ic_list, stringResource(R.string.sheets), { showSheets = true })
                        val frozen = content.state.freeze != Frozen()
                        BarAction(
                            R.drawable.ic_freeze, stringResource(if (frozen) R.string.unfreeze else R.string.freeze),
                            {
                                if (!content.state.toggleFreeze()) {
                                    Toast.makeText(context, R.string.freeze_hint, Toast.LENGTH_LONG).show()
                                }
                            },
                            selected = frozen,
                        )
                        BarAction(R.drawable.ic_fit, stringResource(R.string.fit_width), {
                            if (content.state.viewport.ready && content.state.sheet.width > 0) content.state.fitWidth()
                        })
                    }
                    slides -> {
                        val hasNotes = model.notes != null
                        BarAction(R.drawable.ic_grid, stringResource(R.string.slides), {
                            scope.launch { slideList.animateScrollToItem(slidesItem(hasNotes)) }
                        })
                        if (hasNotes) BarAction(R.drawable.ic_text, stringResource(R.string.notes), {
                            scope.launch { slideList.animateScrollToItem(NOTES_ITEM) }
                        })
                        BarAction(R.drawable.ic_fit, stringResource(R.string.full_screen), { model.playing = true })
                    }
                    content is Content.Pages && !(word && model.reading) -> {
                        if (model.outline.isNotEmpty()) {
                            BarAction(R.drawable.ic_list, stringResource(R.string.outline), { showOutline = true })
                        }
                        BarAction(R.drawable.ic_fit, stringResource(R.string.fit_page), { model.fitPage(margin) })
                    }
                }
                BarAction(R.drawable.ic_tools, stringResource(R.string.tab_tools), { showTools = true })
                BarAction(R.drawable.ic_share, share, { onShare(item) })
            }
        }
    }

    if (showOutline) Sheet({ showOutline = false }) {
        items(model.outline) { entry ->
            SheetRow(entry.title, indent = entry.depth) {
                showOutline = false
                model.goToPage(entry.page)
            }
        }
    }
    if (showSheets && content is Content.Sheets) Sheet({ showSheets = false }) {
        items(content.state.document.sheets.size) { index ->
            SheetRow(content.state.document.sheets[index].name, selected = index == content.state.index) {
                showSheets = false
                content.state.index = index
            }
        }
    }
    if (showTools && item != null) Sheet({ showTools = false }) {
        // A PDF is one already.
        val tools = Tool.entries.filter { it.needs != Needs.NOTHING && (it != Tool.TO_PDF || item.kind != DocKind.PDF) }
        item {
            ToolTiles(
                tools,
                {
                    showTools = false
                    onTool(it)
                },
                Modifier.padding(start = 16.dp, end = 16.dp, bottom = 32.dp),
            )
        }
    }
    if (showDetails && item != null) Details(item) { showDetails = false }
}

@Composable
private fun Reading(model: ViewerViewModel, search: WebSearch, onMatches: (WebMatches) -> Unit) {
    val html = model.html
    when {
        html != null -> ReadingView(html, search, onMatches, Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp))
        model.htmlFailed -> Problem(stringResource(R.string.error_damaged), { model.showReading(true) }) { model.showReading(false) }
        else -> Loading()
    }
}

@Composable
private fun subtitle(model: ViewerViewModel): String? = when (val content = model.content) {
    is Content.Pages -> when {
        model.item?.kind == DocKind.IMAGE -> null
        model.item?.kind == DocKind.POWERPOINT ->
            stringResource(R.string.slide_of, model.slide.coerceIn(0, content.layout.sizes.size - 1) + 1, content.layout.sizes.size)
        model.reading -> stringResource(R.string.reading_view)
        else -> stringResource(R.string.page_of, model.currentPage + 1, content.layout.sizes.size)
    }
    is Content.Sheets -> content.state.document.sheets.size.let { pluralStringResource(R.plurals.sheet_count, it, it) }
    else -> null
}

@Composable
private fun MoreMenu(onDetails: () -> Unit, onRemove: () -> Unit, first: @Composable (close: () -> Unit) -> Unit) = Box {
    var open by remember { mutableStateOf(false) }
    IconAction(R.drawable.ic_more, stringResource(R.string.more_options), { open = true })
    DropdownMenu(open, onDismissRequest = { open = false }) {
        first { open = false }
        DropdownMenuItem({ Text(stringResource(R.string.file_details)) }, { open = false; onDetails() })
        DropdownMenuItem({ Text(stringResource(R.string.remove_recent)) }, { open = false; onRemove() })
    }
}

@Composable
private fun Details(item: DocItem, onClose: () -> Unit) {
    val size = Formatter.formatShortFileSize(LocalContext.current, item.sizeBytes)
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.file_details)) },
        text = { Text(stringResource(R.string.details_text, item.name, size)) },
        confirmButton = { TextButton(onClose) { Text(stringResource(R.string.close)) } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Sheet(onClose: () -> Unit, rows: LazyListScope.() -> Unit) =
    ModalBottomSheet(onClose, containerColor = DogColors.Surface) { LazyColumn(content = rows) }

@Composable
private fun SheetRow(text: String, indent: Int = 0, selected: Boolean = false, onClick: () -> Unit) {
    TextButton(onClick, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Text(
            text, Modifier.weight(1f).padding(start = (indent * 16).dp), color = DogColors.Ink,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}
