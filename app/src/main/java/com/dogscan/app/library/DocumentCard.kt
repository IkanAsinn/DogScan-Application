package com.dogscan.app.library

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dogscan.app.R
import com.dogscan.app.data.DocItem
import com.dogscan.app.data.DocKind
import com.dogscan.app.data.extensionOf
import com.dogscan.app.ui.DogColors
import com.dogscan.app.ui.DogShapes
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DocumentCard(
    item: DocItem, picture: suspend (DocItem) -> ImageBitmap?, onOpen: () -> Unit, onShare: () -> Unit, onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menu by remember { mutableStateOf(false) }
    val image by produceState<ImageBitmap?>(null, item.id, item.openedAt) { value = picture(item) }
    Box(modifier) {
        Column(
            Modifier.fillMaxWidth().clip(DogShapes.Main).combinedClickable(
                role = Role.Button, onClick = onOpen, onLongClick = { menu = true },
                onLongClickLabel = stringResource(R.string.show_options),
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                Modifier.fillMaxWidth().height(146.dp).clip(DogShapes.Main).background(kindTint(item.kind)),
                contentAlignment = Alignment.Center,
            ) {
                val shown = image
                if (shown == null) PaperPlaceholder(item.kind)
                else {
                    val ratio = shown.width.toFloat() / shown.height
                    val width = if (ratio > 136f / 112) 136.dp else (112 * ratio).dp
                    Image(shown, null, Modifier.size(width, width / ratio).shadow(2.dp), contentScale = ContentScale.FillBounds)
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(item.name.substringBeforeLast('.').ifEmpty { item.name }, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(typeLabel(item.name), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = kindColor(item.kind), maxLines = 1)
                    Text(whenOpened(item), fontSize = 12.sp, color = DogColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        DropdownMenu(menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem({ Text(stringResource(R.string.share)) }, { menu = false; onShare() })
            DropdownMenuItem({ Text(stringResource(R.string.remove_recent)) }, { menu = false; onRemove() })
        }
    }
}

private val TextLine = Color(0xFFAEB6C0)

/** A small drawn page that stands in until there is a real picture of the document. */
@Composable
private fun PaperPlaceholder(kind: DocKind) {
    val (width, height) = when (kind) {
        DocKind.EXCEL -> 128.dp to 96.dp
        DocKind.POWERPOINT -> 136.dp to 78.dp
        else -> 92.dp to 112.dp
    }
    Canvas(Modifier.size(width, height).shadow(2.dp).background(Color.White)) {
        when (kind) {
            DocKind.EXCEL -> table()
            DocKind.POWERPOINT -> slide()
            else -> {
                var y = 12f
                fun bar(part: Float, thickness: Float = 3f, color: Color = TextLine) {
                    rect(10f, y, 72f * part, thickness, color)
                    y += thickness + 5f
                }
                bar(.7f, 5f, DogColors.Ink)
                listOf(1f, 1f, .84f).forEach { bar(it) }
                if (kind == DocKind.WORD) bar(1f, 24f, Color(0xFFD5E2F5))
                listOf(1f, .92f, 1f, .6f).forEach { bar(it) }
            }
        }
    }
}

private fun DrawScope.rect(x: Float, y: Float, width: Float, height: Float, color: Color) =
    drawRect(color, Offset(x.dp.toPx(), y.dp.toPx()), Size(width.dp.toPx(), height.dp.toPx()))

private fun DrawScope.table() {
    rect(0f, 0f, 128f, 96f, Color(0xFFB9C6BE))
    for (row in 0..5) for (column in 0..3) {
        val color = when (row) { 0 -> Color(0xFF1B7A47); 4 -> Color(0xFFDDEFE4); else -> Color.White }
        rect(1f + column * 31.75f, 1f + row * 15.8f, 30.75f, 14.8f, color)
    }
}

private fun DrawScope.slide() {
    rect(12f, 12f, 52f, 6f, DogColors.Ink)
    rect(12f, 24f, 44f, 3f, TextLine)
    rect(12f, 33f, 36f, 3f, TextLine)
    listOf(18f, 28f, 40f).forEachIndexed { index, tall ->
        rect(83f + index * 15f, 66f - tall, 11f, tall, if (index == 2) Color(0xFFC2500F) else Color(0xFFF0C3A8))
    }
}
