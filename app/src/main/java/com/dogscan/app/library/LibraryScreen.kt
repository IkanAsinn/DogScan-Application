package com.dogscan.app.library

import android.net.Uri
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.dogscan.app.R
import com.dogscan.app.container
import com.dogscan.app.data.DocItem
import com.dogscan.app.data.decodeImage
import com.dogscan.app.data.open
import com.dogscan.app.data.shareDocument
import com.dogscan.app.data.supportedMimeTypes
import com.dogscan.app.tools.Tool
import com.dogscan.app.tools.ToolsTab
import com.dogscan.app.ui.DogColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The four tabs with the bottom bar. */
@Composable
fun LibraryScreen(onOpen: (DocItem) -> Unit, onScan: () -> Unit, onTool: (Tool) -> Unit) {
    val model: LibraryViewModel = viewModel()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val show by rememberUpdatedState(onOpen)

    val shown by model.shown.collectAsStateWithLifecycle()
    val recent by model.documents.recent.collectAsStateWithLifecycle()
    val query by model.query.collectAsStateWithLifecycle()
    val filter by model.filter.collectAsStateWithLifecycle()
    val folders by model.folders.collectAsStateWithLifecycle()

    val openFile = rememberLauncherForActivityResult(OpenDocument()) { uri -> uri?.let(model::open) }
    val addFolder = rememberLauncherForActivityResult(OpenDocumentTree()) { uri -> uri?.let(model::addFolder) }
    val pickFile = { openFile.open(context, supportedMimeTypes) }

    LaunchedEffect(model) { model.toShow.collect { show(it) } }
    LaunchedEffect(model) { model.failed.collect { Toast.makeText(context, R.string.cannot_open, Toast.LENGTH_LONG).show() } }

    if (model.showAbout) {
        BackHandler { model.showAbout = false }
        AboutScreen { model.showAbout = false }
        return
    }
    BackHandler(model.tab == Tab.TOOLS || model.tab == Tab.SETTINGS) { model.tab = Tab.HOME }
    BackHandler(model.tab == Tab.FILES) { if (model.path.isEmpty()) model.tab = Tab.HOME else model.leaveFolder() }

    LibraryScaffold(model.tab, { model.tab = it }, onScan) { space ->
        when (model.tab) {
            Tab.HOME -> HomeTab(
                HomeState(shown, query, filter, recent.isNotEmpty()),
                HomeActions(
                    onQuery = { model.query.value = it },
                    onFilter = { model.filter.value = it },
                    onOpen = { model.open(Uri.parse(it.uri), it.scanned) },
                    onShare = { item ->
                        scope.launch {
                            runCatching { shareDocument(context, model.documents, item) }
                                .onFailure { Toast.makeText(context, R.string.cannot_open, Toast.LENGTH_LONG).show() }
                        }
                    },
                    onRemove = model::remove,
                    onOpenFile = pickFile,
                ),
                picture = { item ->
                    val file = model.documents.thumbnail(item)
                    withContext(Dispatchers.IO) { file?.let { decodeImage(it, 768)?.asImageBitmap() } }
                },
                bottomSpace = space,
            )
            Tab.FILES -> FilesTab(
                folders, model.path.lastOrNull()?.name, model.listing,
                FilesActions(
                    onOpenFile = pickFile,
                    onAddFolder = { addFolder.open(context, null) },
                    onRemoveFolder = model::removeFolder,
                    onEnterFolder = { folder ->
                        val tree = Uri.parse(folder.uri)
                        model.enter(Level(tree, DocumentsContract.getTreeDocumentId(tree), folder.name))
                    },
                    onEntry = { entry ->
                        if (entry.isFolder) model.enter(Level(model.path.last().tree, entry.documentId, entry.name))
                        else model.open(entry.uri)
                    },
                    onLeave = model::leaveFolder,
                ),
                bottomSpace = space,
            )
            Tab.TOOLS -> ToolsTab({ if (it == Tool.IMPORT_FILES) pickFile() else onTool(it) }, space)
            Tab.SETTINGS -> SettingsTab(context.container.settings, { model.showAbout = true }, space)
        }
    }
}

/** The page behind the tabs: [content] scrolls under the bottom bar and gets the space to leave free. */
@Composable
fun LibraryScaffold(tab: Tab, onTab: (Tab) -> Unit, onScan: () -> Unit, content: @Composable (PaddingValues) -> Unit) =
    Box(Modifier.fillMaxSize().background(DogColors.Background)) {
        content(PaddingValues(bottom = libraryBarHeight() + 32.dp))
        LibraryBottomBar(tab, onTab, onScan, Modifier.align(Alignment.BottomCenter))
    }
