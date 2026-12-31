package com.dogscan.app.tools

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.dogscan.app.R
import com.dogscan.app.scan.export.safeName
import java.io.File

@Composable
fun ToPowerPointScreen(source: ToolSource, work: ToolWork, onBack: () -> Unit) = ToolScaffold(
    stringResource(R.string.tool_to_powerpoint), source.name, onBack, stringResource(R.string.convert_action),
    onAction = {
        work.run { progress ->
            val out = File(work.folder, "${safeName(source.name, "DogScan")}.pptx")
            work.folder.mkdirs()
            writePptx(source.pages, work.folder, out, progress)
            ToolResult.Document(out)
        }
    },
) { modifier ->
    Column(modifier) {
        FirstPages(source, Modifier.weight(1f))
        Panel(stringResource(R.string.convert_slides_note))
    }
}
