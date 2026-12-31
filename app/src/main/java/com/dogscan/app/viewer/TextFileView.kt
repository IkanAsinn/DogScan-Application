package com.dogscan.app.viewer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dogscan.app.R
import com.dogscan.app.ui.DogColors

@Composable
fun TextFileView(content: Content.PlainText, search: Search, modifier: Modifier = Modifier) {
    val list = rememberLazyListState()
    val current = search.hit?.page
    LaunchedEffect(current) { if (current != null) list.scrollToItem(current) }
    SelectionContainer(modifier) {
        LazyColumn(Modifier.fillMaxSize().background(DogColors.Surface), list, contentPadding = PaddingValues(16.dp)) {
            itemsIndexed(content.rows.list) { index, row ->
                Text(row, Modifier.fillMaxWidth().background(if (index == current) Color(0x66FFD12E) else Color.Transparent),
                    style = MaterialTheme.typography.bodyLarge)
            }
            if (content.truncated) item { Text(stringResource(R.string.text_truncated), color = DogColors.Muted) }
        }
    }
}
