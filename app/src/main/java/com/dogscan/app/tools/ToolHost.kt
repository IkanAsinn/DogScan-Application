package com.dogscan.app.tools

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.dogscan.app.R
import com.dogscan.app.container
import com.dogscan.app.data.DocItem
import com.dogscan.app.data.mimeTypeOf
import com.dogscan.app.data.open
import com.dogscan.app.data.supportedMimeTypes
import com.dogscan.app.scan.export.Exporter
import com.dogscan.app.scan.export.MlKitTextReader
import com.dogscan.app.scan.export.safeName
import com.dogscan.app.scan.imaging.decodeTop
import com.dogscan.app.scan.screens.BusyOverlay
import com.dogscan.app.scan.screens.rememberPicture
import com.dogscan.app.scan.session.newId
import com.dogscan.app.ui.DogColors
import com.dogscan.app.ui.DogIcon
import com.dogscan.app.ui.Motion
import com.dogscan.app.ui.PrimaryButton
import com.dogscan.app.ui.ScreenHeader
import com.dogscan.app.viewer.Loading
import com.dogscan.app.viewer.PageDocument
import com.dogscan.app.viewer.PasswordDialog
import com.dogscan.app.viewer.PdfPageDocument
import com.dogscan.app.viewer.ViewerDeps
import java.io.File
import kotlinx.coroutines.launch

/** Asks for files, shows the screen of [tool], then its result. [documentId] is set when it starts from an open document. */
@Composable
fun ToolHost(tool: Tool, documentId: String?, onBack: () -> Unit, onOpen: (DocItem) -> Unit) {
    val context = LocalContext.current
    val model = viewModel {
        val app = context.applicationContext
        val deps = ViewerDeps.of(app)
        val folder = File(app.cacheDir, "tools/${newId()}")
        val reader = MlKitTextReader()
        ToolViewModel(
            tool, documentId, deps.documents, Inputs(app, deps, folder), Exporter(app, reader), folder, reader, app.container.scope,
        )
    }

    var asked by rememberSaveable { mutableStateOf(documentId != null) }
    val pickOne = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) model.add(listOf(uri)) else if (model.sources.isEmpty()) onBack()
    }
    val pickSeveral = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) model.add(uris) else if (model.sources.isEmpty()) onBack()
    }
    val pick = { if (tool.needs == Needs.DOCUMENTS) pickSeveral.open(context, supportedMimeTypes) else pickOne.open(context, supportedMimeTypes) }
    LaunchedEffect(Unit) {
        if (!asked && tool.needs != Needs.NOTHING) {
            asked = true
            pick()
        }
    }
    Outcomes(model, onBack, onOpen)

    // Keeps the settings of the tool while its result is on screen.
    val screens = rememberSaveableStateHolder()
    AnimatedContent(
        model.result,
        transitionSpec = {
            if (targetState != null) Motion.open togetherWith Motion.cover
            else (Motion.uncover togetherWith Motion.close).apply { targetContentZIndex = -1f }
        },
        label = "result",
    ) { result -> when {
        result != null -> Result(model, result)
        tool.needs == Needs.NOTHING -> screens.SaveableStateProvider("tool") { StandaloneScreen(tool, model, onBack) }
        model.sources.isNotEmpty() -> screens.SaveableStateProvider("tool") {
            if (tool.needs == Needs.DOCUMENTS) {
                MergeScreen(tool, model.sources, model, MergeActions(onBack, pick, model::move, model::remove))
            } else {
                DocumentScreen(tool, model.sources.first(), model, onBack)
            }
        }
        else -> Column(Modifier.fillMaxSize().background(DogColors.Background)) {
            ScreenHeader(stringResource(tool.title), null, onBack)
            if (model.opening) Loading() else ChooseFile(tool, pick)
        }
    } }
    model.askPassword?.let { wrong -> PasswordDialog(wrong, model::password, model::skipLocked) }
    if (model.busy || model.opening && model.sources.isNotEmpty()) {
        val progress = model.progress
        BusyOverlay(
            if (progress == null || progress.second < 2) stringResource(R.string.tool_working)
            else stringResource(R.string.tool_working_step, progress.first, progress.second),
        )
    }
}

@Composable
private fun DocumentScreen(tool: Tool, source: ToolSource, work: ToolWork, onBack: () -> Unit) = when (tool) {
    Tool.EXTRACT_TEXT -> ExtractTextScreen(source, work, onBack)
    Tool.TO_WORD -> ToWordScreen(source, work, onBack)
    Tool.TO_POWERPOINT -> ToPowerPointScreen(source, work, onBack)
    Tool.TO_IMAGES -> ToImagesScreen(source, work, onBack)
    Tool.LONG_IMAGE -> LongImageScreen(source, work, onBack)
    Tool.SIGN -> SignScreen(source, work, onBack)
    Tool.WATERMARK -> WatermarkScreen(source, work, onBack)
    Tool.EXTRACT_PAGES -> ExtractPagesScreen(source, work, onBack)
    Tool.REORDER -> ReorderScreen(source, work, onBack)
    Tool.LOCK -> LockScreen(source, work, onBack)
    Tool.COMPRESS -> CompressScreen(source, work, onBack)
    Tool.PRINT -> PrintScreen(source, work, onBack)
    else -> error("$tool does not start from one document")
}

@Composable
private fun StandaloneScreen(tool: Tool, work: ToolWork, onBack: () -> Unit) = when (tool) {
    Tool.ID_PHOTO -> IdPhotoScreen(work, onBack)
    Tool.TIMESTAMP -> TimestampScreen(work, onBack)
    Tool.SCAN_CODE -> ScanCodeScreen(work, onBack)
    else -> error("$tool is not a screen of its own")
}

/** Messages, sharing, and what happens after saving. */
@Composable
private fun Outcomes(model: ToolViewModel, onBack: () -> Unit, onOpen: (DocItem) -> Unit) {
    val context = LocalContext.current
    LaunchedEffect(model.message) {
        val text = model.message ?: return@LaunchedEffect
        model.message = null
        Toast.makeText(context, text, Toast.LENGTH_LONG).show()
    }
    LaunchedEffect(model.share) {
        val intent = model.share ?: return@LaunchedEffect
        model.share = null
        context.startActivity(intent)
    }
    LaunchedEffect(model.saved) {
        val saved = model.saved ?: return@LaunchedEffect
        model.saved = null
        Toast.makeText(context, R.string.scan_saved, Toast.LENGTH_SHORT).show()
        if (saved.item != null) onOpen(saved.item) else onBack()
    }
}

@Composable
private fun Result(model: ToolViewModel, result: ToolResult) {
    val context = LocalContext.current
    BackHandler(onBack = model::dropResult)
    val create = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { answer ->
        val uri = answer.data?.data
        if (answer.resultCode == Activity.RESULT_OK && uri != null) model.save(uri)
    }
    // Only Android 9 and older need a permission to add pictures to the gallery.
    val storage = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) model.save(null) else model.say(R.string.scan_storage_denied)
    }
    val save: () -> Unit = {
        when (result) {
            is ToolResult.Document -> {
                val file = "${safeName(model.name, "DogScan")}.${result.file.extension}"
                create.open(
                    context,
                    Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(mimeTypeOf(file))
                        .putExtra(Intent.EXTRA_TITLE, file),
                )
            }
            is ToolResult.Pictures -> {
                val allowed = Build.VERSION.SDK_INT >= 29 ||
                    ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
                if (allowed) model.save(null) else storage.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            }
        }
    }
    ResultScreen(result, model.name, ResultActions(model::dropResult, { model.name = it }, save, model::shareResult)) { modifier ->
        val name = stringResource(R.string.scan_page_number, 1)
        when {
            result is ToolResult.Pictures -> rememberPicture(result.files.first(), decode = ::decodeTop)?.let { Image(it, name, modifier) }
            result is ToolResult.Document && result.file.extension == "pdf" -> {
                val pages = rememberPdf(result.file)
                if (pages != null) PagePicture(pages, 0, 700, name, modifier)
                else DogIcon(R.drawable.ic_lock, Modifier.padding(40.dp), size = 72.dp, tint = DogColors.Muted)
            }
            else -> DogIcon(model.tool.icon, Modifier.padding(40.dp), size = 72.dp, tint = DogColors.Muted)
        }
    }
}

/** Null while it opens, and for a file that needs a password. */
@Composable
fun rememberPdf(file: File, open: suspend (File) -> PageDocument = PdfPageDocument::open): PageDocument? {
    val pages by produceState<PageDocument?>(null, file) { value = runCatching { open(file) }.getOrNull() }
    val scope = LocalContext.current.container.scope
    // The value of this moment: when a new file arrives, the old effect ends and must not close the new one.
    val opened = pages
    DisposableEffect(opened) { onDispose { opened?.let { scope.launch { it.close() } } } }
    return opened
}

@Composable
private fun ChooseFile(tool: Tool, pick: () -> Unit) = Column(
    Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
) {
    DogIcon(tool.icon, size = 48.dp, tint = DogColors.Muted)
    Text(stringResource(R.string.tool_choose_text), color = DogColors.Muted, textAlign = TextAlign.Center)
    PrimaryButton(stringResource(R.string.open_file), pick, icon = R.drawable.ic_folder)
}
