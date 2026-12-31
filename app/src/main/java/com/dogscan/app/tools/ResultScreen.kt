package com.dogscan.app.tools

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.dogscan.app.R
import com.dogscan.app.ui.ActionBar
import com.dogscan.app.ui.DogColors
import com.dogscan.app.ui.DogShapes
import com.dogscan.app.ui.ScreenHeader
import com.dogscan.app.ui.ToolAction

class ResultActions(
    val back: () -> Unit = {}, val name: (String) -> Unit = {}, val save: () -> Unit = {}, val share: () -> Unit = {},
)

/** What a tool made, to be named and then saved or shared. */
@Composable
fun ResultScreen(result: ToolResult, name: String, actions: ResultActions, preview: @Composable (Modifier) -> Unit) =
    Column(Modifier.fillMaxSize().background(DogColors.Background).imePadding()) {
        ScreenHeader(stringResource(R.string.tool_ready), result.note, actions.back)
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            preview(Modifier.heightIn(max = 360.dp))
            if (result is ToolResult.Pictures && result.files.size > 1) {
                Text(pluralStringResource(R.plurals.tool_picture_count, result.files.size, result.files.size), color = DogColors.Muted)
            }
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val label = stringResource(R.string.scan_file_name)
                Text(label, style = MaterialTheme.typography.titleSmall)
                OutlinedTextField(
                    name, actions.name, Modifier.fillMaxWidth().semantics { contentDescription = label },
                    singleLine = true, shape = DogShapes.Main,
                    suffix = {
                        Text("." + when (result) {
                            is ToolResult.Document -> result.file.extension
                            is ToolResult.Pictures -> result.type.extension
                        })
                    },
                )
            }
        }
        ActionBar(
            stringResource(if (result is ToolResult.Pictures) R.string.tool_save_gallery else R.string.tool_save),
            actions.save, icon = R.drawable.ic_check,
        ) { ToolAction(R.drawable.ic_share, stringResource(R.string.share), actions.share) }
    }
