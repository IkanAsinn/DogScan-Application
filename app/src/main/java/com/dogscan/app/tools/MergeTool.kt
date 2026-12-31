package com.dogscan.app.tools

import androidx.compose.runtime.Composable

class MergeActions(
    val back: () -> Unit = {}, val add: () -> Unit = {}, val move: (from: Int, to: Int) -> Unit = { _, _ -> },
    val remove: (ToolSource) -> Unit = {},
)

/** For [Tool.MERGE] and [Tool.TO_PDF]: both turn the files, in the order shown, into one PDF. */
@Composable
fun MergeScreen(tool: Tool, sources: List<ToolSource>, work: ToolWork, actions: MergeActions) = Unit
