package com.dogscan.app.library

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dogscan.app.R
import com.dogscan.app.data.DocItem
import com.dogscan.app.data.DocKind
import com.dogscan.app.ui.DogColors
import com.dogscan.app.ui.DogIcon
import com.dogscan.app.ui.DogShapes
import com.dogscan.app.ui.FilterButton
import com.dogscan.app.ui.IconAction
import com.dogscan.app.ui.PrimaryButton

data class HomeState(val items: List<DocItem>, val query: String, val filter: DocKind?, val hasDocuments: Boolean)

class HomeActions(
    val onQuery: (String) -> Unit = {},
    val onFilter: (DocKind?) -> Unit = {},
    val onOpen: (DocItem) -> Unit = {},
    val onShare: (DocItem) -> Unit = {},
    val onRemove: (DocItem) -> Unit = {},
    val onOpenFile: () -> Unit = {},
    val onAbout: () -> Unit = {},
)

private val filters = listOf(
    null to R.string.filter_all, DocKind.WORD to R.string.filter_word, DocKind.EXCEL to R.string.filter_excel,
    DocKind.POWERPOINT to R.string.filter_ppt, DocKind.PDF to R.string.filter_pdf,
)

@Composable
fun HomeTab(state: HomeState, actions: HomeActions, picture: suspend (DocItem) -> ImageBitmap?, bottomSpace: PaddingValues) {
    LazyVerticalGrid(
        GridCells.Fixed(2), Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 20.dp, bottom = bottomSpace.calculateBottomPadding()),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) { Header(state, actions) }
        items(state.items, key = { it.id }) { item ->
            DocumentCard(item, picture, { actions.onOpen(item) }, { actions.onShare(item) }, { actions.onRemove(item) })
        }
        if (state.items.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
            if (state.hasDocuments) Text(stringResource(R.string.no_matches), color = DogColors.Muted)
            else EmptyHome(actions.onOpenFile)
        }
    }
}

@Composable
private fun Header(state: HomeState, actions: HomeActions) = Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Image(painterResource(R.drawable.logo_mark), null, Modifier.size(46.dp))
        Text(stringResource(R.string.app_name), Modifier.weight(1f).semantics { heading() },
            style = MaterialTheme.typography.headlineMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Box {
            var menu by remember { mutableStateOf(false) }
            IconAction(R.drawable.ic_more, stringResource(R.string.more_options), { menu = true })
            DropdownMenu(menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem({ Text(stringResource(R.string.about)) }, { menu = false; actions.onAbout() })
            }
        }
    }
    SearchField(state.query, actions.onQuery)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        filters.forEach { (kind, label) ->
            FilterButton(stringResource(label), state.filter == kind, { actions.onFilter(kind) })
        }
    }
    if (state.hasDocuments) Text(
        stringResource(if (state.query.isBlank()) R.string.recent else R.string.results),
        Modifier.padding(top = 4.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium,
    )
}

@Composable
private fun SearchField(query: String, onQuery: (String) -> Unit) {
    val focus = LocalFocusManager.current
    val style = MaterialTheme.typography.bodyLarge.copy(color = DogColors.Ink)
    val text = rememberTextFieldState(query)
    val report by rememberUpdatedState(onQuery)
    LaunchedEffect(text) { snapshotFlow { text.text.toString() }.collect { report(it) } }
    BasicTextField(
        text, Modifier.fillMaxWidth(), textStyle = style, lineLimits = TextFieldLineLimits.SingleLine,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        onKeyboardAction = { focus.clearFocus() },
        decorator = { field ->
            Row(
                Modifier.heightIn(min = 48.dp).clip(DogShapes.Main).background(Color.White)
                    .border(1.dp, DogColors.Line, DogShapes.Main).padding(start = 14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                DogIcon(R.drawable.ic_search, size = 20.dp, tint = DogColors.Muted)
                Box(Modifier.weight(1f)) {
                    if (text.text.isEmpty()) Text(stringResource(R.string.search_hint), style = style, color = DogColors.Muted,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    field()
                }
                if (text.text.isNotEmpty()) {
                    IconAction(R.drawable.ic_close, stringResource(R.string.clear_search), { text.clearText() }, tint = DogColors.Muted)
                }
            }
        },
    )
}

@Composable
private fun EmptyHome(onOpenFile: () -> Unit) = Column(
    Modifier.fillMaxWidth().padding(top = 48.dp), horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(10.dp),
) {
    Box(Modifier.size(88.dp).clip(DogShapes.Dialog).background(Color.White), contentAlignment = Alignment.Center) {
        DogIcon(R.drawable.ic_file, size = 40.dp, tint = DogColors.Muted)
    }
    Text(stringResource(R.string.empty_title), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
    Text(stringResource(R.string.empty_text), color = DogColors.Muted, textAlign = TextAlign.Center)
    PrimaryButton(stringResource(R.string.open_file), onOpenFile, Modifier.padding(top = 8.dp), icon = R.drawable.ic_folder)
}
