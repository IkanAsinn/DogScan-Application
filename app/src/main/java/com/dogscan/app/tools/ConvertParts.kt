package com.dogscan.app.tools

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dogscan.app.R
import com.dogscan.app.ui.DogColors

/** The pages below each other, at most [limit] of them. */
@Composable
internal fun FirstPages(source: ToolSource, modifier: Modifier = Modifier, limit: Int = 3, gap: Dp = 16.dp) = LazyColumn(
    modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 40.dp, vertical = 12.dp),
    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(gap),
) {
    items(minOf(limit, source.pages.sizes.size)) { page ->
        PagePicture(source.pages, page, 700, stringResource(R.string.scan_page_number, page + 1), Modifier.fillMaxWidth())
    }
}

/** Settings and a line about the result, directly above the bottom bar. */
@Composable
internal fun Panel(note: String?, settings: @Composable ColumnScope.() -> Unit = {}) = Column(
    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
) {
    settings()
    if (note != null) Text(note, color = DogColors.Muted, style = MaterialTheme.typography.bodySmall)
}
