package com.dogscan.app.library

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dogscan.app.R
import com.dogscan.app.data.DocItem
import com.dogscan.app.data.DocKind
import com.dogscan.app.data.extensionOf
import com.dogscan.app.ui.DogColors
import com.dogscan.app.ui.DogIcon
import com.dogscan.app.ui.DogShapes
import com.dogscan.app.ui.IconAction
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

fun kindColor(kind: DocKind) = when (kind) {
    DocKind.WORD -> DogColors.Word
    DocKind.EXCEL -> DogColors.Excel
    DocKind.POWERPOINT -> DogColors.PowerPoint
    DocKind.PDF -> DogColors.Pdf
    else -> DogColors.Muted
}

fun kindTint(kind: DocKind) = when (kind) {
    DocKind.WORD -> DogColors.WordTint
    DocKind.EXCEL -> DogColors.ExcelTint
    DocKind.POWERPOINT -> DogColors.PowerPointTint
    DocKind.PDF -> DogColors.PdfTint
    else -> DogColors.Segment
}

fun typeLabel(name: String) = extensionOf(name).uppercase().ifEmpty { "FILE" }

@Composable
private fun whenOpened(item: DocItem): String {
    if (item.scanned) return stringResource(R.string.scanned)
    val day = Instant.ofEpochMilli(item.openedAt).atZone(ZoneId.systemDefault()).toLocalDate()
    return when (day) {
        LocalDate.now() -> stringResource(R.string.today)
        LocalDate.now().minusDays(1) -> stringResource(R.string.yesterday)
        else -> day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
    }
}

/** One line of the recent list: a small picture of the document, its name, and a menu. */
@Composable
fun DocumentRow(
    item: DocItem, picture: suspend (DocItem) -> ImageBitmap?, onOpen: () -> Unit, onShare: () -> Unit, onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menu by remember { mutableStateOf(false) }
    val image by produceState<ImageBitmap?>(null, item.id, item.openedAt) { value = picture(item) }
    Row(
        modifier.fillMaxWidth().background(DogColors.Surface).combinedClickable(
            role = Role.Button, onClick = onOpen, onLongClick = { menu = true }, onLongClickLabel = stringResource(R.string.show_options),
        ).heightIn(min = 72.dp).padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(48.dp, 56.dp), contentAlignment = Alignment.Center) {
            val shown = image
            if (shown == null) Box(Modifier.fillMaxSize().background(kindTint(item.kind)), contentAlignment = Alignment.Center) {
                DogIcon(R.drawable.ic_file, size = 22.dp, tint = kindColor(item.kind))
            } else {
                val ratio = shown.width.toFloat() / shown.height
                Image(
                    shown, null, Modifier.aspectRatio(ratio, matchHeightConstraintsFirst = ratio < 48f / 56).border(1.dp, DogColors.Line),
                    contentScale = ContentScale.FillBounds,
                )
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                item.name.substringBeforeLast('.').ifEmpty { item.name }, style = MaterialTheme.typography.titleSmall,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(typeLabel(item.name), style = MaterialTheme.typography.bodySmall, color = kindColor(item.kind), maxLines = 1)
                Text(whenOpened(item), style = MaterialTheme.typography.bodySmall, color = DogColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Box {
            IconAction(R.drawable.ic_more, stringResource(R.string.show_options), { menu = true }, tint = DogColors.Muted)
            DropdownMenu(menu, onDismissRequest = { menu = false }, shape = DogShapes.Main) {
                DropdownMenuItem({ Text(stringResource(R.string.share)) }, { menu = false; onShare() })
                DropdownMenuItem({ Text(stringResource(R.string.remove_recent)) }, { menu = false; onRemove() })
            }
        }
    }
}
