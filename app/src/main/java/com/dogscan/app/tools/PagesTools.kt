package com.dogscan.app.tools

import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.dogscan.app.R
import com.dogscan.app.scan.export.safeName
import com.dogscan.app.ui.DogColors
import com.dogscan.app.ui.DogIcon
import com.dogscan.app.ui.DogShapes
import com.dogscan.app.ui.DragState
import com.dogscan.app.ui.IconAction
import com.dogscan.app.ui.ToolAction
import com.dogscan.app.ui.dragToReorder
import com.dogscan.app.ui.lifted
import com.dogscan.app.viewer.PageDocument
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import java.io.File

/** Page numbers from 0 written as the user reads them: "1-3, 7". */
fun formatRanges(pages: Collection<Int>): String {
    val runs = mutableListOf<IntRange>()
    for (page in pages.sorted()) {
        val last = runs.lastOrNull()
        if (last != null && page <= last.last + 1) runs[runs.lastIndex] = last.first..page else runs += page..page
    }
    return runs.joinToString { if (it.first == it.last) "${it.first + 1}" else "${it.first + 1}-${it.last + 1}" }
}

/** The pages, from 0, that [text] names in a document of [count] pages; null when a part is not understood. */
fun parseRanges(text: String, count: Int): Set<Int>? {
    val pages = sortedSetOf<Int>()
    for (part in text.split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }) {
        val ends = part.split('-', '–').map { it.trim().toIntOrNull() ?: return null }
        if (ends.size > 2 || ends.any { it !in 1..count }) return null
        for (number in minOf(ends.first(), ends.last())..maxOf(ends.first(), ends.last())) pages += number - 1
    }
    return pages
}

/** A page of the source, by its number from 0, turned [turn] degrees further. */
data class PageEdit(val page: Int, val turn: Int = 0)

/**
 * Writes the pages of [source] that [edits] names, in that order, to [out]. Whatever belongs only to pages that are
 * left out (their content, filled form fields, bookmarks) does not get into the file.
 */
fun arrangePages(source: File, edits: List<PageEdit>, out: File) {
    require(edits.isNotEmpty())
    PDDocument.load(source, MemoryUsageSetting.setupTempFileOnly()).use { document ->
        val all = document.pages.toList()
        val catalog = document.documentCatalog.cosObject
        val tree = catalog.getDictionaryObject(COSName.PAGES) as COSDictionary
        val kept = edits.map { edit ->
            val page = all[edit.page]
            // What a page takes over from the page tree has to move onto the page before the tree is rebuilt.
            page.resources = page.resources
            page.mediaBox = page.mediaBox
            page.cropBox = page.cropBox
            page.rotation = (page.rotation + edit.turn).mod(360)
            page.cosObject
        }
        val removed = all.map { it.cosObject }.toSet() - kept.toSet()
        tree.setItem(COSName.KIDS, COSArray().apply { kept.forEach { add(it) } })
        tree.setInt(COSName.COUNT, kept.size)
        kept.forEach { it.setItem(COSName.PARENT, tree) }
        catalog.removeItem(COSName.getPDFName("PageLabels"))
        catalog.removeItem(COSName.OPEN_ACTION)
        if (removed.isNotEmpty()) {
            listOf("Outlines", "StructTreeRoot", "MarkInfo", "Threads").forEach { catalog.removeItem(COSName.getPDFName(it)) }
            pruneForm(catalog, kept)
            kept.forEach { dropLinksTo(it, removed) }
            // Links or names may still point at a page that is left out; emptied, it carries nothing along.
            removed.forEach { it.clear() }
        }
        document.save(out)
    }
}

private fun COSDictionary.dictionaries(key: COSName): List<COSDictionary> =
    (getDictionaryObject(key) as? COSArray)?.let { array ->
        (0 until array.size()).mapNotNull { array.getObject(it) as? COSDictionary }
    }
        .orEmpty()

/** Removes the fields that are not shown on any of the [pages]. */
private fun pruneForm(catalog: COSDictionary, pages: List<COSDictionary>) {
    val form = catalog.getDictionaryObject(COSName.ACRO_FORM) as? COSDictionary ?: return
    val shown = pages.flatMap { it.dictionaries(COSName.ANNOTS) }.toSet()
    val seen = mutableSetOf<COSDictionary>()
    fun prune(owner: COSDictionary, key: COSName): Boolean {
        val left = owner.dictionaries(key).filter { field ->
            seen.add(field) && if (field.containsKey(COSName.KIDS)) prune(field, COSName.KIDS) else field in shown
        }
        owner.setItem(key, COSArray().apply { left.forEach { add(it) } })
        return left.isNotEmpty()
    }
    form.removeItem(COSName.XFA)
    form.removeItem(COSName.getPDFName("CO"))
    if (!prune(form, COSName.FIELDS)) catalog.removeItem(COSName.ACRO_FORM)
}

private fun dropLinksTo(page: COSDictionary, removed: Set<COSDictionary>) {
    fun leads(destination: Any?) = destination is COSArray && destination.size() > 0 && destination.getObject(0) in removed
    page.dictionaries(COSName.ANNOTS).forEach { annotation ->
        if (leads(annotation.getDictionaryObject(COSName.DEST))) annotation.removeItem(COSName.DEST)
        val action = annotation.getDictionaryObject(COSName.A) as? COSDictionary
        if (leads(action?.getDictionaryObject(COSName.D))) annotation.removeItem(COSName.A)
    }
}

@Composable
fun ExtractPagesScreen(source: ToolSource, work: ToolWork, onBack: () -> Unit) {
    val count = source.pages.sizes.size
    var chosen by rememberSaveable { mutableStateOf(IntArray(0)) }
    var text by rememberSaveable { mutableStateOf("") }
    val selected = chosen.toSet()
    val valid = parseRanges(text, count) != null
    fun select(pages: Set<Int>) {
        chosen = pages.toIntArray()
        text = formatRanges(pages)
    }
    val fileName = stringResource(R.string.pages_extract_name, source.name)
    ToolScaffold(
        stringResource(R.string.tool_extract_pages), stringResource(R.string.pages_selected, selected.size, count), onBack,
        stringResource(R.string.pages_extract),
        {
            val edits = selected.sorted().map { PageEdit(it) }
            work.run { _ ->
                val out = File(work.folder, "${safeName(fileName, "Pages")}.pdf")
                arrangePages(source.pdf, edits, out)
                ToolResult.Document(out)
            }
        },
        actionEnabled = valid && selected.isNotEmpty(),
        tools = {
            ToolAction(R.drawable.ic_check, stringResource(R.string.pages_select_all), { select((0 until count).toSet()) })
            ToolAction(
                R.drawable.ic_close, stringResource(R.string.pages_clear), { select(emptySet()) }, enabled = text.isNotEmpty(),
            )
        },
    ) { modifier ->
        Column(modifier) {
            PagePicker(
                source.pages, selected, { select(if (it in selected) selected - it else selected + it) }, Modifier.weight(1f),
            )
            OutlinedTextField(
                text,
                { typed ->
                    text = typed
                    parseRanges(typed, count)?.let { chosen = it.toIntArray() }
                },
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                label = { Text(stringResource(R.string.pages_ranges)) },
                placeholder = { Text(stringResource(R.string.pages_ranges_example)) },
                supportingText = if (valid) null else ({ Text(stringResource(R.string.pages_ranges_error, count)) }),
                isError = !valid, singleLine = true, shape = DogShapes.Main,
                // The phone keyboard has digits, the comma and the dash together.
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            )
        }
    }
}

/** A place in the new order: the page and its quarter turns in one number, so that it can be saved. */
private fun code(page: Int, quarters: Int) = page * 4 + quarters.mod(4)
private val Int.page get() = this / 4
private val Int.quarters get() = this % 4

@Composable
fun ReorderScreen(source: ToolSource, work: ToolWork, onBack: () -> Unit) {
    val count = source.pages.sizes.size
    var order by rememberSaveable { mutableStateOf(IntArray(count) { code(it, 0) }) }
    var chosen by rememberSaveable { mutableStateOf(IntArray(0)) }
    // One entry for each deletion: position and code of every page it took, to put them back.
    var deleted by rememberSaveable { mutableStateOf(ArrayList<IntArray>()) }
    val selected = chosen.toSet()

    fun rotate(pages: Set<Int>) {
        order = IntArray(order.size) { i -> order[i].let { if (it.page in pages) code(it.page, it.quarters + 1) else it } }
    }
    fun delete(pages: Set<Int>) {
        val taken = order.indices.filter { order[it].page in pages }
        if (taken.isEmpty() || taken.size == order.size) return
        deleted = ArrayList(deleted + listOf(taken.flatMap { listOf(it, order[it]) }.toIntArray()))
        order = order.filter { it.page !in pages }.toIntArray()
        chosen = (selected - pages).toIntArray()
    }
    fun undo() {
        val last = deleted.lastOrNull() ?: return
        val restored = order.toMutableList()
        for (i in last.indices step 2) restored.add(last[i].coerceAtMost(restored.size), last[i + 1])
        order = restored.toIntArray()
        deleted = ArrayList(deleted.dropLast(1))
    }
    fun move(from: Int, to: Int) {
        if (from !in order.indices || to !in order.indices) return
        order = order.toMutableList().apply { add(to, removeAt(from)) }.toIntArray()
    }

    val fileName = stringResource(R.string.pages_reorder_name, source.name)
    val changed = order.size != count || order.indices.any { order[it] != code(it, 0) }
    ToolScaffold(
        stringResource(R.string.tool_reorder),
        if (selected.isEmpty()) pluralStringResource(R.plurals.merge_pages, order.size, order.size)
        else stringResource(R.string.pages_selected, selected.size, order.size),
        onBack, stringResource(R.string.tool_save),
        {
            val edits = order.map { PageEdit(it.page, it.quarters * 90) }
            work.run { _ ->
                val out = File(work.folder, "${safeName(fileName, "Pages")}.pdf")
                arrangePages(source.pdf, edits, out)
                ToolResult.Document(out)
            }
        },
        actionEnabled = changed,
        tools = {
            val all = selected.size == order.size
            ToolAction(R.drawable.ic_check, stringResource(R.string.pages_all), {
                chosen = if (all) IntArray(0) else order.map { it.page }.toIntArray()
            }, selected = all)
            ToolAction(
                R.drawable.ic_rotate, stringResource(R.string.pages_rotate), { rotate(selected) },
                enabled = selected.isNotEmpty(),
            )
            ToolAction(
                R.drawable.ic_trash, stringResource(R.string.pages_delete), { delete(selected) },
                enabled = selected.isNotEmpty() && !all,
            )
            ToolAction(R.drawable.ic_undo, stringResource(R.string.scan_undo), ::undo, enabled = deleted.isNotEmpty())
        },
    ) { modifier ->
        val grid = rememberLazyGridState()
        val drag = remember(grid) { DragState(grid) }
        Column(modifier) {
            LazyVerticalGrid(
                GridCells.Adaptive(104.dp), Modifier.weight(1f).dragToReorder(grid, drag, ::move), state = grid,
                contentPadding = PaddingValues(20.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(order.toList(), key = { _, it -> it.page }) { index, entry ->
                    val page = entry.page
                    val earlier = stringResource(R.string.scan_move_earlier)
                    val later = stringResource(R.string.scan_move_later)
                    val on = page in selected
                    Column(
                        if (drag.key == page) Modifier.lifted(drag) else Modifier.animateItem(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Thumbnail(
                            source.pages, page, entry.quarters, index + 1, on,
                            Modifier.toggleable(on, role = Role.Checkbox) {
                                chosen = (if (on) selected - page else selected + page).toIntArray()
                            }.semantics {
                                customActions = listOfNotNull(
                                    CustomAccessibilityAction(earlier) { move(index, index - 1); true }.takeIf { index > 0 },
                                    CustomAccessibilityAction(later) { move(index, index + 1); true }
                                        .takeIf { index < order.size - 1 },
                                )
                            },
                        )
                        Text("${index + 1}", Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelSmall)
                        Row {
                            IconAction(
                                R.drawable.ic_rotate, stringResource(R.string.pages_rotate_page, index + 1),
                                { rotate(setOf(page)) },
                                tint = DogColors.Muted,
                            )
                            IconAction(
                                R.drawable.ic_trash, stringResource(R.string.pages_delete_page, index + 1),
                                { delete(setOf(page)) },
                                tint = DogColors.Muted, enabled = order.size > 1,
                            )
                        }
                    }
                }
            }
            Text(
                stringResource(R.string.merge_hint), Modifier.fillMaxWidth().padding(vertical = 8.dp),
                color = DogColors.Muted, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun Thumbnail(pages: PageDocument, page: Int, quarters: Int, number: Int, on: Boolean, modifier: Modifier) {
    val label = stringResource(R.string.scan_page_number, number)
    val picture = rememberPage(pages, page, 300)
    val shown = remember(picture, quarters) { picture?.turned(quarters) }
    val size = pages.sizes[page]
    val ratio = size.width.toFloat() / size.height
    Box(modifier.fillMaxWidth().aspectRatio(.707f), contentAlignment = Alignment.Center) {
        Box(
            Modifier.aspectRatio(if (quarters % 2 == 0) ratio else 1 / ratio).shadow(4.dp).background(Color.White)
                .then(if (on) Modifier.border(2.dp, DogColors.Chosen) else Modifier).semantics { contentDescription = label },
        ) { if (shown != null) Image(shown, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
        Box(
            Modifier.align(Alignment.TopEnd).padding(6.dp).size(24.dp)
                .background(if (on) DogColors.Chosen else Color.White, CircleShape)
                .border(1.5.dp, if (on) DogColors.Chosen else DogColors.PaperMuted, CircleShape),
            contentAlignment = Alignment.Center,
        ) { if (on) DogIcon(R.drawable.ic_check, size = 16.dp, tint = DogColors.OnChosen) }
    }
}

private fun ImageBitmap.turned(quarters: Int): ImageBitmap {
    if (quarters == 0) return this
    val matrix = Matrix().apply { postRotate(quarters * 90f) }
    return Bitmap.createBitmap(asAndroidBitmap(), 0, 0, width, height, matrix, true).asImageBitmap()
}
