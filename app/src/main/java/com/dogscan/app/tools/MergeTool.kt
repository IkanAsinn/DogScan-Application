package com.dogscan.app.tools

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dogscan.app.R
import com.dogscan.app.scan.export.safeName
import com.dogscan.app.ui.DogColors
import com.dogscan.app.ui.DogShapes
import com.dogscan.app.ui.DragState
import com.dogscan.app.ui.IconAction
import com.dogscan.app.ui.ToolAction
import com.dogscan.app.ui.dragToReorder
import com.dogscan.app.ui.lifted
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import java.io.File

class MergeActions(
    val back: () -> Unit = {}, val add: () -> Unit = {}, val move: (from: Int, to: Int) -> Unit = { _, _ -> },
    val remove: (ToolSource) -> Unit = {},
)

/** For [Tool.MERGE] and [Tool.TO_PDF]: both turn the files, in the order shown, into one PDF. */
@Composable
fun MergeScreen(tool: Tool, sources: List<ToolSource>, work: ToolWork, actions: MergeActions) {
    val merging = tool == Tool.MERGE
    val merged = stringResource(R.string.merge_name)
    val pages = sources.sumOf { it.pages.sizes.size }
    val files = pluralStringResource(R.plurals.merge_files, sources.size, sources.size)
    ToolScaffold(
        stringResource(tool.title), "$files · ${pluralStringResource(R.plurals.merge_pages, pages, pages)}", actions.back,
        stringResource(if (merging) R.string.merge_action else R.string.merge_create),
        {
            val inputs = sources.map { it.pdf }
            val name = safeName(sources.singleOrNull()?.name ?: merged, merged)
            work.run { progress ->
                val out = File(work.folder, "$name.pdf")
                mergePdfs(inputs, out, progress)
                ToolResult.Document(out)
            }
        },
        actionEnabled = sources.size >= if (merging) 2 else 1,
        tools = { ToolAction(R.drawable.ic_plus, stringResource(R.string.merge_add), actions.add) },
    ) { modifier -> FileList(sources, merging, actions, modifier) }
}

@Composable
private fun FileList(sources: List<ToolSource>, merging: Boolean, actions: MergeActions, modifier: Modifier) {
    val grid = rememberLazyGridState()
    val drag = remember(grid) { DragState(grid) }
    Column(modifier) {
        LazyVerticalGrid(
            GridCells.Fixed(1), Modifier.weight(1f).dragToReorder(grid, drag, actions.move), state = grid,
            contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            itemsIndexed(sources, key = { _, source -> source.id }) { index, source ->
                FileRow(
                    index, sources.size, source, actions,
                    if (drag.key == source.id) Modifier.lifted(drag) else Modifier.animateItem(),
                )
            }
        }
        val hint = when {
            merging && sources.size < 2 -> R.string.merge_need_two
            sources.size > 1 -> R.string.merge_hint
            else -> null
        }
        if (hint != null) Text(
            stringResource(hint), Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
            color = DogColors.Muted, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun FileRow(index: Int, count: Int, source: ToolSource, actions: MergeActions, modifier: Modifier) {
    val earlier = stringResource(R.string.scan_move_earlier)
    val later = stringResource(R.string.scan_move_later)
    Row(
        modifier.fillMaxWidth().clip(DogShapes.Main).background(Color.White).border(1.dp, DogColors.Line, DogShapes.Main)
            .semantics(mergeDescendants = true) {
                customActions = listOfNotNull(
                    CustomAccessibilityAction(earlier) { actions.move(index, index - 1); true }.takeIf { index > 0 },
                    CustomAccessibilityAction(later) { actions.move(index, index + 1); true }.takeIf { index < count - 1 },
                )
            }
            .padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(44.dp, 62.dp), contentAlignment = Alignment.Center) { PagePicture(source.pages, 0, 150, source.name) }
        Column(Modifier.weight(1f)) {
            Text(source.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val pages = source.pages.sizes.size
            Text(
                pluralStringResource(R.plurals.merge_pages, pages, pages), color = DogColors.Muted,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        IconAction(
            R.drawable.ic_close, stringResource(R.string.merge_remove, source.name), { actions.remove(source) },
            tint = DogColors.Muted,
        )
    }
}

/** Joins the pages of [files], in this order, into [out]. */
fun mergePdfs(files: List<File>, out: File, progress: Progress = Progress { _, _ -> }) {
    if (files.size == 1) {
        files.first().copyTo(out, overwrite = true)
        return
    }
    // A broken form in one file must not stop the others from being joined.
    val merger = PDFMergerUtility().apply { isIgnoreAcroFormErrors = true }
    val open = mutableListOf<PDDocument>()
    try {
        PDDocument(MemoryUsageSetting.setupTempFileOnly()).use { target ->
            files.forEachIndexed { index, file ->
                val source = PDDocument.load(file, MemoryUsageSetting.setupTempFileOnly())
                open += source
                merger.appendDocument(target, source)
                progress.at(index + 1, files.size)
            }
            target.save(out)
        }
    } finally {
        open.forEach { it.close() }
    }
}
