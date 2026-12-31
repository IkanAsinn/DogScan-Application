package com.dogscan.app.tools

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.dogscan.app.R
import com.dogscan.app.ui.DogColors
import com.dogscan.app.ui.DogShapes

/** All tools in groups, the third tab of the home screen. */
@Composable
fun ToolsTab(onTool: (Tool) -> Unit, bottomSpace: PaddingValues) = LazyColumn(
    Modifier.fillMaxSize().statusBarsPadding(),
    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 20.dp, bottom = bottomSpace.calculateBottomPadding()),
    verticalArrangement = Arrangement.spacedBy(22.dp),
) {
    item {
        Text(
            stringResource(R.string.tab_tools), Modifier.padding(horizontal = 4.dp).semantics { heading() },
            style = MaterialTheme.typography.headlineMedium,
        )
    }
    items(ToolGroup.entries) { group ->
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                stringResource(group.title), Modifier.padding(horizontal = 4.dp).semantics { heading() },
                style = MaterialTheme.typography.titleMedium,
            )
            ToolTiles(
                Tool.entries.filter { it.group == group }, onTool,
                Modifier.background(DogColors.Surface, DogShapes.Main).padding(horizontal = 4.dp, vertical = 6.dp),
            )
        }
    }
}
