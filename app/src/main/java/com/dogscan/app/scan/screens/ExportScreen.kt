package com.dogscan.app.scan.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dogscan.app.R
import com.dogscan.app.scan.export.ExportOptions
import com.dogscan.app.scan.export.ExportOptions.Format
import com.dogscan.app.scan.export.ImageType
import com.dogscan.app.scan.export.PageSize
import com.dogscan.app.scan.session.Page
import com.dogscan.app.ui.DogColors
import com.dogscan.app.ui.DogIcon
import com.dogscan.app.ui.DogShapes
import com.dogscan.app.ui.PrimaryButton
import com.dogscan.app.ui.ScreenHeader
import com.dogscan.app.ui.SegmentedChoice

class ExportActions(
    val back: () -> Unit = {},
    val change: (ExportOptions) -> Unit = {},
    val save: () -> Unit = {},
    val share: () -> Unit = {},
)

@Composable
fun ExportScreen(pages: List<Page>, load: PageLoader, options: ExportOptions, actions: ExportActions) =
    Column(Modifier.fillMaxSize().background(DogColors.Background).navigationBarsPadding().imePadding()) {
        val count = pages.size
        ScreenHeader(stringResource(R.string.scan_export_title), pluralStringResource(R.plurals.scan_page_count, count, count), actions.back)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Stack(pages.take(4), load)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val label = stringResource(R.string.scan_file_name)
                Text(label, fontWeight = FontWeight.SemiBold)
                OutlinedTextField(
                    options.name, { actions.change(options.copy(name = it)) },
                    Modifier.fillMaxWidth().semantics { contentDescription = label }, singleLine = true, shape = DogShapes.Main,
                )
            }
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.scan_save_as), fontWeight = FontWeight.SemiBold)
                val type = options.imageType.name
                FormatCard(options, Format.PDF, R.string.scan_pdf, pluralStringResource(R.plurals.scan_pdf_note, count, count), actions)
                FormatCard(options, Format.IMAGES, R.string.scan_images, pluralStringResource(R.plurals.scan_images_note, count, count, type), actions)
                FormatCard(options, Format.ZIP, R.string.scan_zip, pluralStringResource(R.plurals.scan_zip_note, count, count, type), actions)
            }
            if (options.format == Format.PDF) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.scan_page_size), fontWeight = FontWeight.SemiBold)
                    SegmentedChoice(
                        listOf(stringResource(R.string.scan_size_a4), stringResource(R.string.scan_size_picture)),
                        options.pageSize.ordinal, { actions.change(options.copy(pageSize = PageSize.entries[it])) },
                    )
                }
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .toggleable(options.searchable, role = Role.Checkbox) { actions.change(options.copy(searchable = it)) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.scan_searchable), fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Text(stringResource(R.string.scan_searchable_note), color = DogColors.Muted, fontSize = 13.sp)
                    }
                    Checkbox(options.searchable, null)
                }
            } else {
                SegmentedChoice(ImageType.entries.map { it.name }, options.imageType.ordinal, {
                    actions.change(options.copy(imageType = ImageType.entries[it]))
                })
            }
        }
        Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 24.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val share = stringResource(R.string.share)
            Box(
                Modifier.size(56.dp).clip(DogShapes.Main).border(1.dp, DogColors.Ink, DogShapes.Main)
                    .clickable(enabled = count > 0, role = Role.Button, onClick = actions.share).semantics { contentDescription = share },
                contentAlignment = Alignment.Center,
            ) { DogIcon(R.drawable.ic_share, tint = DogColors.Ink) }
            val save = when (options.format) {
                Format.PDF -> stringResource(R.string.scan_save_pdf)
                Format.IMAGES -> pluralStringResource(R.plurals.scan_save_images, count, count)
                Format.ZIP -> stringResource(R.string.scan_save_zip)
            }
            PrimaryButton(save, actions.save, Modifier.weight(1f), enabled = count > 0)
        }
    }

@Composable
private fun FormatCard(options: ExportOptions, format: Format, name: Int, note: String, actions: ExportActions) {
    val on = options.format == format
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(DogShapes.Main).background(Color.White)
            .border(2.dp, if (on) DogColors.Ink else DogColors.Line, DogShapes.Main)
            .selectable(on, role = Role.RadioButton) { actions.change(options.copy(format = format)) }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(on, null)
        Column {
            Text(stringResource(name), fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Text(note, color = DogColors.Muted, fontSize = 13.sp)
        }
    }
}

/** The first pages, fanned so that each overlaps the one after it. */
@Composable
private fun Stack(pages: List<Page>, load: PageLoader) = Layout(
    modifier = Modifier.fillMaxWidth(),
    content = {
        pages.forEachIndexed { index, page ->
            Picture(
                rememberPicture(rememberPageFile(page, load), 320), stringResource(R.string.scan_page_number, index + 1),
                Modifier.width(88.dp).aspectRatio(.707f).shadow(4.dp).background(Color.White),
            )
        }
    },
) { items, constraints ->
    val placed = items.map { it.measure(constraints.copy(minWidth = 0)) }
    val step = placed.firstOrNull()?.let { it.width - 30.dp.roundToPx() } ?: 0
    val width = placed.firstOrNull()?.let { it.width + step * (placed.size - 1) } ?: 0
    layout(constraints.maxWidth, placed.maxOfOrNull { it.height } ?: 0) {
        placed.forEachIndexed { index, item ->
            item.place((constraints.maxWidth - width) / 2 + index * step, 0, zIndex = (placed.size - index).toFloat())
        }
    }
}
