package com.dogscan.app.library

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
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
)

private val filters = listOf(
    null to R.string.filter_all, DocKind.WORD to R.string.filter_word, DocKind.EXCEL to R.string.filter_excel,
    DocKind.POWERPOINT to R.string.filter_ppt, DocKind.PDF to R.string.filter_pdf,
)

@Composable
fun HomeTab(state: HomeState, actions: HomeActions, picture: suspend (DocItem) -> ImageBitmap?, bottomSpace: PaddingValues) {
    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(top = 12.dp, bottom = bottomSpace.calculateBottomPadding()),
        verticalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        item { Header(state, actions) }
        items(state.items, key = { it.id }) { item ->
            DocumentRow(item, picture, { actions.onOpen(item) }, { actions.onShare(item) }, { actions.onRemove(item) })
        }
        if (state.items.isEmpty()) item {
            if (state.hasDocuments) Text(stringResource(R.string.no_matches), Modifier.padding(horizontal = 20.dp), color = DogColors.Muted)
            else EmptyHome(actions.onOpenFile)
        }
    }
}

@Composable
private fun Header(state: HomeState, actions: HomeActions) = Column(Modifier.padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    Row(
        Modifier.padding(start = 20.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Image(painterResource(R.drawable.logo_mark), null, Modifier.size(32.dp), colorFilter = ColorFilter.tint(DogColors.Ink))
        Text(stringResource(R.string.app_name), Modifier.weight(1f).semantics { heading() },
            style = MaterialTheme.typography.headlineMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        IconAction(R.drawable.ic_folder, stringResource(R.string.open_file), actions.onOpenFile)
    }
    Box(Modifier.padding(horizontal = 20.dp)) { SearchField(state.query, actions.onQuery) }
    Row(
        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        filters.forEach { (kind, label) ->
            FilterButton(stringResource(label), state.filter == kind, { actions.onFilter(kind) })
        }
    }
    if (state.hasDocuments) Text(
        stringResource(if (state.query.isBlank()) R.string.recent else R.string.results),
        Modifier.padding(start = 20.dp, top = 2.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium,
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
        text, Modifier.fillMaxWidth(), textStyle = style, cursorBrush = SolidColor(DogColors.Ink), lineLimits = TextFieldLineLimits.SingleLine,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        onKeyboardAction = { focus.clearFocus() },
        decorator = { field ->
            Row(
                Modifier.heightIn(min = 44.dp).clip(DogShapes.Main).background(DogColors.Segment).padding(start = 12.dp),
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
    DogIcon(R.drawable.ic_file, size = 40.dp, tint = DogColors.Muted)
    Text(stringResource(R.string.empty_title), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
    Text(stringResource(R.string.empty_text), color = DogColors.Muted, textAlign = TextAlign.Center)
    PrimaryButton(stringResource(R.string.open_file), onOpenFile, Modifier.padding(top = 8.dp), icon = R.drawable.ic_folder)
}
