package com.dogscan.app.viewer

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.dogscan.app.R
import com.dogscan.app.ui.DogColors
import com.dogscan.app.ui.IconAction
import com.dogscan.app.ui.SecondaryButton
import kotlin.math.abs
import kotlinx.coroutines.launch

/** Positions of the list items that the bottom bar jumps to. */
const val NOTES_ITEM = 2
fun slidesItem(hasNotes: Boolean) = if (hasNotes) 3 else 2

@Composable
private fun SlideImage(model: ViewerViewModel, content: Content.Pages, page: Int, modifier: Modifier = Modifier, search: Search = Search()) {
    val size = content.layout.sizes[page]
    val description = stringResource(R.string.slide_number, page + 1)
    BoxWithConstraints(modifier.aspectRatio(size.width.toFloat() / size.height).background(Color.White)) {
        val width = constraints.maxWidth
        val image by produceState<ImageBitmap?>(null, page, width) { value = model.slideImage(page, width) }
        image?.let { Image(it, description, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
        Canvas(Modifier.fillMaxSize()) {
            val scale = this.size.width / size.width
            search.hits.forEachIndexed { index, hit ->
                if (hit.page == page) hit.rects.forEach {
                    drawRect(
                        if (index == search.current) Color(0x99FF8A00) else Color(0x66FFD12E),
                        Offset(it.left * scale, it.top * scale), Size(it.width() * scale, it.height() * scale),
                    )
                }
            }
        }
    }
}

/** The current slide large, its notes, and all slides below. */
@Composable
fun SlidesView(model: ViewerViewModel, content: Content.Pages, list: LazyGridState, modifier: Modifier = Modifier) {
    val count = content.layout.sizes.size
    val current = model.slide.coerceIn(0, count - 1)
    val notes = model.notes
    // Brings the chosen slide into view after a tap in the grid or a search step.
    var shown by rememberSaveable { mutableIntStateOf(current) }
    LaunchedEffect(current) {
        if (current != shown) list.animateScrollToItem(0)
        shown = current
    }
    LazyVerticalGrid(
        GridCells.Fixed(2), modifier.fillMaxSize(), list, contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            SlideImage(model, content, current, Modifier.fillMaxWidth().shadow(4.dp).pointerInput(count) {
                var dragged = 0f
                detectHorizontalDragGestures(
                    onDragStart = { dragged = 0f },
                    onDragEnd = {
                        if (abs(dragged) > 40.dp.toPx()) {
                            model.slide = (model.slide + if (dragged < 0) 1 else -1).coerceIn(0, count - 1)
                        }
                    },
                ) { _, amount -> dragged += amount }
            }, model.search)
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            SecondaryButton(stringResource(R.string.play_slideshow), { model.playing = true }, Modifier.fillMaxWidth(), R.drawable.ic_play)
        }
        if (notes != null) item(span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Heading(stringResource(R.string.speaker_notes))
                val note = notes.getOrNull(current).orEmpty()
                Text(note.ifEmpty { stringResource(R.string.no_notes) }, color = DogColors.Muted, fontSize = 14.sp, lineHeight = 22.sp)
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) { Heading(stringResource(R.string.all_slides)) }
        items(count) { page ->
            Column(
                Modifier.clickable(role = Role.Button) { model.slide = page }, verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val outline = if (page == current) Modifier.border(3.dp, Color(0xFFC2500F)) else Modifier.border(1.dp, DogColors.Line)
                SlideImage(model, content, page, Modifier.fillMaxWidth().then(outline))
                Text(stringResource(R.string.slide_number, page + 1), color = DogColors.Muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun Heading(text: String) =
    Text(text, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)

/** Full screen with swipe; a tap goes to the next slide. */
@Composable
fun Slideshow(model: ViewerViewModel, content: Content.Pages) {
    val count = content.layout.sizes.size
    val pager = rememberPagerState(model.slide.coerceIn(0, count - 1)) { count }
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    DisposableEffect(view) {
        val window = (view.context as? Activity)?.window
        val bars = window?.let { WindowCompat.getInsetsController(it, view) }
        bars?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars?.hide(WindowInsetsCompat.Type.systemBars())
        view.keepScreenOn = true
        onDispose {
            bars?.show(WindowInsetsCompat.Type.systemBars())
            view.keepScreenOn = false
        }
    }
    LaunchedEffect(pager.currentPage) { model.slide = pager.currentPage }
    BackHandler { model.playing = false }
    val next = stringResource(R.string.next_slide)
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(pager, Modifier.fillMaxSize()) { page ->
            BoxWithConstraints(
                Modifier.fillMaxSize().clickable(onClickLabel = next) { scope.launch { pager.animateScrollToPage(page + 1) } },
                contentAlignment = Alignment.Center,
            ) {
                val size = content.layout.sizes[page]
                val wide = size.width.toFloat() / size.height > constraints.maxWidth.toFloat() / constraints.maxHeight
                SlideImage(model, content, page, if (wide) Modifier.fillMaxWidth() else Modifier.aspectRatio(
                    size.width.toFloat() / size.height, matchHeightConstraintsFirst = true,
                ), model.search)
            }
        }
        IconAction(
            R.drawable.ic_close, stringResource(R.string.exit_slideshow), { model.playing = false },
            Modifier.align(Alignment.TopEnd).safeDrawingPadding().padding(8.dp).background(Color(0x99000000), CircleShape),
            tint = Color.White,
        )
    }
}
