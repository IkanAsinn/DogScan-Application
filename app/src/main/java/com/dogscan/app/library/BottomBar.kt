package com.dogscan.app.library

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dogscan.app.R
import com.dogscan.app.ui.DogColors
import com.dogscan.app.ui.DogIcon
import com.dogscan.app.ui.DogShapes

private val BarHeight = 64.dp
/** Room above the bar for the hump and the Scan button. */
private val Rise = 36.dp

@Composable
private fun bottomInset() = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding().coerceAtLeast(12.dp)

/** How much of the screen bottom the bar covers, without the hump. */
@Composable
fun libraryBarHeight() = BarHeight + bottomInset()

@Composable
fun LibraryBottomBar(tab: Tab, onTab: (Tab) -> Unit, onScan: () -> Unit, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    // The bar has a fixed shape, so very large system fonts stop growing at 130 %.
    CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(1.3f))) {
        Box(modifier.fillMaxWidth().height(Rise + libraryBarHeight())) {
            Canvas(Modifier.fillMaxWidth().height(Rise + libraryBarHeight())) {
                val top = Rise.toPx()
                val edge = humpEdge(size.width, top, 1.dp.toPx())
                val fill = Path().apply {
                    addPath(edge)
                    lineTo(size.width, size.height)
                    lineTo(0f, size.height)
                    close()
                }
                drawPath(fill, Color.White)
                drawPath(edge, Color(0xFFC3CAD2), style = Stroke(1.5.dp.toPx()))
            }
            Row(Modifier.padding(top = Rise + 12.dp).fillMaxWidth().padding(horizontal = 8.dp).height(52.dp)) {
                TabButton(R.drawable.ic_home, stringResource(R.string.tab_home), tab == Tab.HOME) { onTab(Tab.HOME) }
                TabButton(R.drawable.ic_folder, stringResource(R.string.tab_files), tab == Tab.FILES) { onTab(Tab.FILES) }
                Box(Modifier.width(84.dp))
                TabButton(R.drawable.ic_tools, stringResource(R.string.tab_tools), tab == Tab.TOOLS) { onTab(Tab.TOOLS) }
                TabButton(R.drawable.ic_settings, stringResource(R.string.tab_settings), tab == Tab.SETTINGS) { onTab(Tab.SETTINGS) }
            }
            ScanButton(onScan, Modifier.align(Alignment.TopCenter).offset(y = Rise - 20.dp))
        }
    }
}

/** The top edge of the bar: flat, with a round hump around the Scan button. */
private fun humpEdge(width: Float, top: Float, dp: Float): Path {
    val center = width / 2
    fun circle(x: Float, y: Float, radius: Float) =
        Rect(center + (x - radius) * dp, top + (y - radius) * dp, center + (x + radius) * dp, top + (y + radius) * dp)
    return Path().apply {
        moveTo(0f, top)
        arcTo(circle(-42.33f, -12f, 12f), 90f, -66.94f, false)
        arcTo(circle(0f, 6f, 34f), 203.03f, 133.94f, false)
        arcTo(circle(42.33f, -12f, 12f), 156.94f, -66.94f, false)
        lineTo(width, top)
    }
}

@Composable
private fun ScanButton(onClick: () -> Unit, modifier: Modifier) {
    val label = stringResource(R.string.scan_document)
    Column(
        modifier.width(68.dp).clip(DogShapes.Main).clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = label },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Box(Modifier.size(52.dp).background(DogColors.Yellow, CircleShape), contentAlignment = Alignment.Center) {
            DogIcon(R.drawable.ic_scan, size = 26.dp, tint = DogColors.Ink)
        }
        Text(stringResource(R.string.scan), color = DogColors.Ink, fontSize = 14.sp, lineHeight = 18.sp,
            fontWeight = FontWeight.ExtraBold)
    }
}

@Composable
private fun RowScope.TabButton(@DrawableRes icon: Int, text: String, selected: Boolean, onClick: () -> Unit) = Column(
    Modifier.weight(1f).height(52.dp).clip(DogShapes.Small).selectable(selected, role = Role.Tab, onClick = onClick),
    verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally,
) {
    val color = if (selected) DogColors.Ink else DogColors.Muted
    DogIcon(icon, size = 22.dp, tint = color)
    Text(text, color = color, fontSize = 12.sp, lineHeight = 16.sp,
        fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold)
}
