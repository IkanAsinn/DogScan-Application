package com.dogscan.app.tools

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dogscan.app.R
import com.dogscan.app.ui.ActionBar
import com.dogscan.app.ui.DogColors
import com.dogscan.app.ui.DogIcon
import com.dogscan.app.ui.DogShapes
import com.dogscan.app.ui.ScreenHeader
import com.dogscan.app.viewer.PageDocument
import com.dogscan.app.viewer.renderPage
import kotlinx.coroutines.CancellationException

/** The frame of every tool: header, [content] that fills the screen, and a bar with [tools] and the button that does the work. */
@Composable
fun ToolScaffold(
    title: String, subtitle: String?, onBack: () -> Unit, action: String, onAction: () -> Unit,
    actionEnabled: Boolean = true, tools: @Composable RowScope.() -> Unit = {}, content: @Composable (Modifier) -> Unit,
) = Column(Modifier.fillMaxSize().background(DogColors.Background).imePadding()) {
    ScreenHeader(title, subtitle, onBack)
    content(Modifier.weight(1f).fillMaxWidth())
    ActionBar(action, onAction, enabled = actionEnabled, tools = tools)
}

/** A page drawn [width] pixels wide; null while it is being drawn or when it cannot be. */
@Composable
fun rememberPage(pages: PageDocument, page: Int, width: Int): ImageBitmap? {
    val picture by produceState<ImageBitmap?>(null, pages, page, width) {
        value = try {
            pages.renderPage(page, width).asImageBitmap()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }
    return picture
}

/** A white page with a soft shadow in the shape of the real one. Pages never have round corners. */
@Composable
fun PagePicture(pages: PageDocument, page: Int, width: Int, description: String, modifier: Modifier = Modifier) {
    val size = pages.sizes[page]
    val picture = rememberPage(pages, page, width)
    Box(modifier.aspectRatio(size.width.toFloat() / size.height).shadow(4.dp).background(Color.White).semantics { contentDescription = description }) {
        if (picture != null) Image(picture, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
    }
}

/** All pages with check marks. [selected] holds page numbers from 0. */
@Composable
fun PagePicker(pages: PageDocument, selected: Set<Int>, onToggle: (Int) -> Unit, modifier: Modifier = Modifier) = LazyVerticalGrid(
    GridCells.Adaptive(104.dp), modifier, contentPadding = PaddingValues(20.dp),
    horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp),
) {
    items(pages.sizes.size) { page ->
        val on = page in selected
        val label = stringResource(R.string.scan_page_number, page + 1)
        Column(
            Modifier.clip(DogShapes.Small).toggleable(on, role = Role.Checkbox) { onToggle(page) }.padding(4.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(Modifier.fillMaxWidth().aspectRatio(.707f), contentAlignment = Alignment.Center) {
                PagePicture(
                    pages, page, 300, label,
                    if (on) Modifier.border(2.dp, DogColors.Ink) else Modifier,
                )
                Box(
                    Modifier.align(Alignment.TopEnd).padding(6.dp).size(24.dp)
                        .background(if (on) DogColors.Yellow else Color.White, CircleShape)
                        .border(1.5.dp, if (on) DogColors.Ink else DogColors.Muted, CircleShape),
                    contentAlignment = Alignment.Center,
                ) { if (on) DogIcon(R.drawable.ic_check, size = 16.dp, tint = DogColors.Ink) }
            }
            Text("${page + 1}", style = MaterialTheme.typography.labelSmall)
        }
    }
}

/** Icon tiles with names, four in a row on a phone. */
@Composable
fun ToolTiles(tools: List<Tool>, onTool: (Tool) -> Unit, modifier: Modifier = Modifier) =
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        tools.chunked(4).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                row.forEach { tool ->
                    Column(
                        Modifier.weight(1f).clip(DogShapes.Main).clickable(role = Role.Button) { onTool(tool) }.padding(vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            Modifier.size(48.dp).clip(DogShapes.Main).background(Color.White).border(1.dp, DogColors.Line, DogShapes.Main),
                            contentAlignment = Alignment.Center,
                        ) { DogIcon(tool.icon, size = 22.dp, tint = DogColors.Ink) }
                        Text(
                            stringResource(tool.title), style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center,
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                repeat(4 - row.size) { Box(Modifier.weight(1f)) }
            }
        }
    }
