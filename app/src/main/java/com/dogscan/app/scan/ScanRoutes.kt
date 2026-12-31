package com.dogscan.app.scan

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dogscan.app.R
import com.dogscan.app.data.open
import com.dogscan.app.scan.camera.CameraController
import com.dogscan.app.scan.camera.Flash
import com.dogscan.app.scan.camera.isUnevenlyLit
import com.dogscan.app.scan.camera.smooth
import com.dogscan.app.scan.export.ExportOptions
import com.dogscan.app.scan.imaging.sizeOf
import com.dogscan.app.scan.screens.CameraAccess
import com.dogscan.app.scan.screens.CameraActions
import com.dogscan.app.scan.screens.CameraScreen
import com.dogscan.app.scan.screens.CameraUi
import com.dogscan.app.scan.screens.ChoiceDialog
import com.dogscan.app.scan.screens.CropActions
import com.dogscan.app.scan.screens.CropScreen
import com.dogscan.app.scan.screens.ExportActions
import com.dogscan.app.scan.screens.ExportScreen
import com.dogscan.app.scan.screens.LightActions
import com.dogscan.app.scan.screens.LightScreen
import com.dogscan.app.scan.screens.PagesActions
import com.dogscan.app.scan.screens.PagesScreen
import com.dogscan.app.scan.screens.TwoShotScreen
import com.dogscan.app.scan.screens.rememberPageFile
import com.dogscan.app.scan.screens.rememberPicture
import com.dogscan.app.scan.session.ScanMode
import com.dogscan.scan.FoundPage
import com.dogscan.scan.Look
import com.dogscan.scan.Quad
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

@Composable
fun Messages(vm: ScanViewModel) {
    val context = LocalContext.current
    LaunchedEffect(vm.message) {
        val message = vm.message ?: return@LaunchedEffect
        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        vm.messageShown()
    }
}

@Composable
fun CameraRoute(vm: ScanViewModel, onTwoShots: () -> Unit, onPages: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val session by vm.session.collectAsStateWithLifecycle()
    val mode = ScanMode.valueOf(vm.mode)
    val flash = Flash.valueOf(vm.flashName)

    fun granted() = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    var allowed by remember { mutableStateOf(granted()) }
    var refused by rememberSaveable { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        allowed = it
        refused = !it
    }
    // The user may have changed it in the settings.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { allowed = granted() }

    var ready by remember { mutableStateOf(false) }
    var broken by remember { mutableStateOf(false) }
    var hasFlash by remember { mutableStateOf(false) }
    var outline by remember { mutableStateOf<Quad?>(null) }
    var frame by remember { mutableStateOf(IntSize(3, 4)) }
    var unevenFrames by remember { mutableIntStateOf(0) }
    var capturing by remember { mutableStateOf(false) }
    var closing by rememberSaveable { mutableStateOf(false) }
    val controller = remember { CameraController(context) }
    DisposableEffect(Unit) { onDispose { controller.release() } }

    fun shoot(found: Quad?) {
        if (capturing || vm.busy || !ready) return
        capturing = true
        vm.autoCapture.captured(found)
        scope.launch {
            runCatching { controller.takePicture(vm.captureFile()) }
                .onSuccess { vm.captured(it, mode) }
                .onFailure { Toast.makeText(context, R.string.scan_capture_failed, Toast.LENGTH_LONG).show() }
            capturing = false
        }
    }

    fun shootTwice() {
        if (capturing || !ready) return
        capturing = true
        scope.launch {
            runCatching {
                controller.setFlash(Flash.OFF)
                val off = controller.takePicture(vm.captureFile())
                controller.setFlash(Flash.ON)
                off to controller.takePicture(vm.captureFile())
            }.onSuccess { (off, on) ->
                vm.takeTwoShots(off, on)
                onTwoShots()
            }.onFailure { Toast.makeText(context, R.string.scan_capture_failed, Toast.LENGTH_LONG).show() }
            controller.setFlash(flash)
            capturing = false
        }
    }

    // Frames arrive on the analysis thread; the engine runs there and only the result moves to the screen.
    val onFrame = rememberUpdatedState<(FoundPage?, Int, Int, Boolean) -> Unit> { found, width, height, uneven ->
        frame = IntSize(width, height)
        val sure = found?.takeIf { it.confidence >= FoundPage.SURE }
        outline = sure?.let { smooth(outline, it.quad) }
        unevenFrames = if (uneven) (unevenFrames + 1).coerceAtMost(12) else (unevenFrames - 1).coerceAtLeast(0)
        val idle = !capturing && !vm.busy && !closing && vm.unfinished == null
        if (vm.autoOn && idle && vm.autoCapture.feed(found, System.currentTimeMillis())) shoot(found?.quad)
    }
    LaunchedEffect(allowed) {
        if (!allowed) return@LaunchedEffect
        val imaging = vm.liveImaging
        controller.bind(
            owner,
            onFrame = { bitmap ->
                val found = imaging.findPageFast(bitmap)?.let {
                    it.copy(quad = it.quad.scaled(1f / bitmap.width, 1f / bitmap.height))
                }
                val uneven = found != null && found.confidence >= FoundPage.SURE && run {
                    val pixels = IntArray(bitmap.width * bitmap.height)
                    bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                    isUnevenlyLit(pixels, bitmap.width, bitmap.height, found.quad)
                }
                val width = bitmap.width
                val height = bitmap.height
                ContextCompat.getMainExecutor(context).execute { onFrame.value(found, width, height, uneven) }
            },
            onReady = {
                ready = true
                hasFlash = it
                controller.setFlash(Flash.valueOf(vm.flashName))
            },
            onError = { broken = true },
        )
    }

    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris: List<Uri> ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        val resolver = context.applicationContext.contentResolver
        vm.import(uris.map { uri -> { checkNotNull(resolver.openInputStream(uri)) } }, ScanMode.valueOf(vm.mode))
    }

    val pickPictures = { gallery.open(context, PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    LaunchedEffect(Unit) {
        if (vm.startWithImport) {
            vm.startWithImport = false
            pickPictures()
        }
    }

    fun leave() {
        if (vm.hasWork || capturing) {
            closing = true
        } else {
            vm.discard()
            onClose()
        }
    }
    BackHandler { leave() }

    val lastPage = session.pages.lastOrNull()
    CameraScreen(
        CameraUi(
            access = when {
                !allowed -> if (refused) CameraAccess.DENIED else CameraAccess.ASK
                broken -> CameraAccess.BROKEN
                else -> CameraAccess.GRANTED
            },
            mode = mode, auto = vm.autoOn, flash = flash, hasFlash = hasFlash,
            outline = outline, frameWidth = frame.width, frameHeight = frame.height,
            shadowHint = hasFlash && unevenFrames >= 6 && outline != null && !capturing,
            capturing = capturing || !ready, pageCount = session.pages.size, cardBack = vm.frontPhoto != null,
        ),
        CameraActions(
            close = ::leave,
            toggleAuto = { vm.autoOn = !vm.autoOn },
            flash = {
                vm.flashName = it.name
                controller.setFlash(it)
            },
            mode = { vm.mode = it.name },
            capture = { shoot(outline) },
            twoShots = ::shootTwice,
            import = pickPictures,
            pages = onPages,
            allow = {
                if (!refused) permission.launch(Manifest.permission.CAMERA)
                else context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
                )
            },
            focus = controller::focus,
        ),
        rememberPicture(rememberPageFile(lastPage) { vm.preview(it.id) }, 200),
    ) { modifier -> AndroidView({ controller.view }, modifier) }

    if (vm.unfinished != null) UnfinishedDialog(vm, onClose)
    if (closing) {
        ChoiceDialog(
            stringResource(R.string.scan_leave_title), stringResource(R.string.scan_leave_text),
            confirm = stringResource(R.string.scan_keep),
            onConfirm = {
                closing = false
                scope.launch {
                    // A photo being taken right now belongs to it too, unless the camera hangs.
                    withTimeoutOrNull(5_000) { snapshotFlow { capturing }.first { !it } }
                    vm.keepForLater()
                }
            },
            dismiss = stringResource(R.string.scan_discard),
            onDismiss = { closing = false; vm.discard(); onClose() },
            onCancel = { closing = false },
        )
    }
}

@Composable
private fun UnfinishedDialog(vm: ScanViewModel, onClose: () -> Unit) {
    var confirming by rememberSaveable { mutableStateOf(false) }
    if (!confirming) {
        ChoiceDialog(
            stringResource(R.string.scan_unfinished_title), stringResource(R.string.scan_unfinished_text),
            confirm = stringResource(R.string.scan_continue), onConfirm = vm::continueUnfinished,
            dismiss = stringResource(R.string.scan_discard), onDismiss = { confirming = true },
            onCancel = onClose,
        )
    } else {
        ChoiceDialog(
            stringResource(R.string.scan_discard_title), stringResource(R.string.scan_discard_text),
            confirm = stringResource(R.string.scan_discard), onConfirm = vm::discardUnfinished,
            dismiss = stringResource(R.string.cancel), onDismiss = { confirming = false },
        )
    }
}

/** [value], or the one before it was thrown away, so that a screen does not go empty while it slides off. */
@Composable
private fun <T : Any> lastKnown(value: T?): T? {
    var known by remember { mutableStateOf(value) }
    if (value != null) known = value
    return known
}

@Composable
fun TwoShotRoute(vm: ScanViewModel, onBack: () -> Unit) {
    val shots = lastKnown(vm.twoShots)
    val retake = {
        vm.dropTwoShots()
        onBack()
    }
    BackHandler(onBack = retake)
    // The pictures are gone after the process was killed; there is nothing to show then.
    LaunchedEffect(Unit) { if (vm.twoShots == null) onBack() }
    TwoShotScreen(
        rememberPicture(shots?.off, 700), rememberPicture(shots?.on, 700), rememberPicture(shots?.merged, 700),
        failed = shots?.failed == true, usable = shots?.usable == true, onRetake = retake, onUse = vm::useTwoShots,
    )
}

@Composable
fun CropRoute(vm: ScanViewModel, pageId: String, shotIndex: Int, fresh: Boolean, onBack: () -> Unit, onNext: (lastShot: Boolean) -> Unit) {
    val session by vm.session.collectAsStateWithLifecycle()
    val page = lastKnown(session.pages.find { it.id == pageId })
    val shot = page?.shots?.getOrNull(shotIndex)
    var showFlat by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(pageId) { vm.prepare(pageId) }
    // Otherwise the navigation goes back by itself, with its gesture.
    BackHandler(fresh, onBack)

    val file = shot?.let(vm::photo)
    val size by produceState(IntSize.Zero, file) { if (file != null) value = sizeOf(file).let { IntSize(it.first, it.second) } }
    val flatPage = page?.takeIf { showFlat && shot?.corners != null }?.copy(shots = listOfNotNull(shot))
    CropScreen(
        rememberPicture(file, 1600), size, shot?.quad,
        rememberPicture(rememberPageFile(flatPage, vm::plain)), showFlat,
        CropActions(
            back = onBack,
            showFlat = { showFlat = it },
            corners = { quad -> if (shot != null) vm.setShot(shot.with(quad)) },
            auto = { vm.findAgain(pageId, shotIndex) },
            rotate = {
                vm.rotate(pageId)
                showFlat = true
            },
            full = { if (shot != null && size != IntSize.Zero) vm.setShot(shot.with(Quad.whole(size.width, size.height), flatten = false)) },
            next = { onNext(page == null || shotIndex >= page.shots.lastIndex) },
        ),
    )
}

@Composable
fun LightRoute(vm: ScanViewModel, pageId: String, onBack: () -> Unit, onDone: () -> Unit) {
    val session by vm.session.collectAsStateWithLifecycle()
    val page = session.pages.find { it.id == pageId } ?: return
    val context = LocalContext.current
    // Lighting changes do not alter the picture before, so it is keyed on the geometry only.
    val geometry = page.copy(look = Look.CLEAN, strength = 1f, keepInk = true)
    val before = rememberPicture(rememberPageFile(geometry, vm::plain))
    val shown = rememberPageFile(page) { vm.preview(it.id) }
    // One at a time and after the first preview, so that a new preview never waits for more than one of them.
    val choice = page.copy(look = Look.CLEAN)
    val small by produceState(emptyMap<Look, File>(), choice, shown != null) {
        if (shown != null) Look.entries.forEach { look -> vm.thumbnail(choice, look)?.let { value = value + (look to it) } }
    }
    LightScreen(
        before, rememberPicture(shown), page.look, page.strength, page.keepInk, session.pages.size,
        Look.entries.associateWith { rememberPicture(small[it], 240) },
        LightActions(
            back = onBack,
            change = { look, strength, keepInk -> vm.setLook(pageId, look, strength, keepInk) },
            rotate = { vm.rotate(pageId) },
            applyAll = {
                vm.setLook(pageId, page.look, page.strength, page.keepInk, allPages = true)
                Toast.makeText(context, R.string.scan_applied_all, Toast.LENGTH_SHORT).show()
            },
            done = onDone,
        ),
    )
}

@Composable
fun PagesRoute(vm: ScanViewModel, onBack: () -> Unit, onOpen: (String) -> Unit, onExport: () -> Unit) {
    val session by vm.session.collectAsStateWithLifecycle()
    PagesScreen(
        vm.options.name, session.pages, { vm.preview(it.id) },
        PagesActions(
            back = onBack, open = { onOpen(it.id) }, move = vm::move, delete = { vm.delete(it.id) },
            undo = vm::undoDelete, add = onBack, export = onExport,
        ),
    )
}

@Composable
fun ExportRoute(vm: ScanViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val session by vm.session.collectAsStateWithLifecycle()
    val options = vm.options

    val create = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = result.data?.data
        if (result.resultCode == Activity.RESULT_OK && uri != null) vm.save(uri)
    }
    // Only Android 9 and older need a permission to add pictures to the gallery.
    val storage = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) vm.save(null) else Toast.makeText(context, R.string.scan_storage_denied, Toast.LENGTH_LONG).show()
    }
    ExportScreen(
        session.pages, { vm.preview(it.id) }, options,
        ExportActions(
            back = onBack,
            change = { vm.options = it },
            save = {
                if (options.format != ExportOptions.Format.IMAGES) {
                    create.open(
                        context,
                        Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(options.format.mime)
                            .putExtra(Intent.EXTRA_TITLE, "${options.name}.${options.format.extension}"),
                    )
                } else if (Build.VERSION.SDK_INT >= 29 || ContextCompat.checkSelfPermission(
                        context, Manifest.permission.WRITE_EXTERNAL_STORAGE,
                    ) == PackageManager.PERMISSION_GRANTED
                ) {
                    vm.save(null)
                } else {
                    storage.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                }
            },
            share = vm::share,
        ),
    )
}
