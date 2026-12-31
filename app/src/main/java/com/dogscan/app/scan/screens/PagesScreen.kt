package com.dogscan.app.scan.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dogscan.app.R
import com.dogscan.app.scan.session.Page
import com.dogscan.app.ui.DogColors
import com.dogscan.app.ui.DragState
import com.dogscan.app.ui.dragToReorder
import com.dogscan.app.ui.lifted
import com.dogscan.app.ui.DogShapes
import com.dogscan.app.ui.IconAction
import com.dogscan.app.ui.OutlineButton
import com.dogscan.app.ui.PrimaryButton
import com.dogscan.app.ui.ScreenHeader
import kotlinx.coroutines.launch

class PagesActions(
    val back: () -> Unit = {},
    val open: (Page) -> Unit = {},
    val move: (from: Int, to: Int) -> Unit = { _, _ -> },
    val delete: (Page) -> Unit = {},
    val undo: () -> Unit = {},
    val add: () -> Unit = {},
    val export: () -> Unit = {},
)

@Composable
fun PagesScreen(title: String, pages: List<Page>, load: PageLoader, actions: PagesActions) {
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val resources = LocalResources.current
    Box(Modifier.fillMaxSize().background(DogColors.Background).navigationBarsPadding()) {
        Column(Modifier.fillMaxSize()) {
            ScreenHeader(title, pluralStringResource(R.plurals.scan_pages_done, pages.size, pages.size), actions.back)
            Grid(pages, load, actions, Modifier.weight(1f).padding(horizontal = 20.dp)) { page ->
                actions.delete(page)
                scope.launch {
                    snackbar.currentSnackbarData?.dismiss()
                    val result = snackbar.showSnackbar(
                        resources.getString(R.string.scan_page_deleted), resources.getString(R.string.scan_undo),
                        duration = SnackbarDuration.Long,
                    )
                    if (result == SnackbarResult.ActionPerformed) actions.undo()
                }
            }
            Text(
                stringResource(R.string.scan_reorder_hint), Modifier.fillMaxWidth().padding(vertical = 10.dp),
                color = DogColors.Muted, fontSize = 13.sp, textAlign = TextAlign.Center,
            )
            Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlineButton(stringResource(R.string.scan_add_page), actions.add, Modifier.fillMaxWidth(), R.drawable.ic_plus)
                PrimaryButton(
                    pluralStringResource(R.plurals.scan_export_pages, pages.size, pages.size), actions.export,
                    Modifier.fillMaxWidth(), R.drawable.ic_share, enabled = pages.isNotEmpty(),
                )
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter)) { Snackbar(it, actionColor = DogColors.Yellow) }
    }
}

@Composable
private fun Grid(
    pages: List<Page>, load: PageLoader, actions: PagesActions, modifier: Modifier, onDelete: (Page) -> Unit,
) {
    val grid = rememberLazyGridState()
    val drag = remember(grid) { DragState(grid) }
    LazyVerticalGrid(
        GridCells.Fixed(2),
        modifier.background(Color(0xFFE6EAEE), DogShapes.Main).dragToReorder(grid, drag, actions.move),
        state = grid,
        contentPadding = PaddingValues(12.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        itemsIndexed(pages, key = { _, page -> page.id }) { index, page ->
            val dragged = drag.key == page.id
            Thumbnail(
                index, pages.size, page, load, actions, onDelete,
                if (dragged) Modifier.lifted(drag) else Modifier.animateItem(),
            )
        }
    }
}

@Composable
private fun Thumbnail(
    index: Int, count: Int, page: Page, load: PageLoader, actions: PagesActions, onDelete: (Page) -> Unit, modifier: Modifier,
) = Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    val edit = stringResource(R.string.scan_edit_page, index + 1)
    val earlier = stringResource(R.string.scan_move_earlier)
    val later = stringResource(R.string.scan_move_later)
    Picture(
            rememberPicture(rememberPageFile(page, load), 480), edit,
            Modifier.fillMaxWidth().aspectRatio(.707f).shadow(4.dp).background(Color.White)
                .clickable(role = Role.Button) { actions.open(page) }
                .semantics {
                    contentDescription = edit
                    customActions = listOfNotNull(
                        CustomAccessibilityAction(earlier) { actions.move(index, index - 1); true }.takeIf { index > 0 },
                        CustomAccessibilityAction(later) { actions.move(index, index + 1); true }.takeIf { index < count - 1 },
                    )
                },
        )
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Spacer(Modifier.size(48.dp))
        Text("${index + 1}", fontWeight = FontWeight.Bold, fontSize = 14.sp)
        IconAction(R.drawable.ic_trash, stringResource(R.string.scan_delete_page, index + 1), { onDelete(page) }, tint = DogColors.Muted)
    }
}
