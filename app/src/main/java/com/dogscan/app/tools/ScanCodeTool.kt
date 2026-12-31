package com.dogscan.app.tools

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.PersistableBundle
import android.provider.Settings
import android.util.Size
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size as Area
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.dogscan.app.R
import com.dogscan.app.data.open
import com.dogscan.app.ui.DogColors
import com.dogscan.app.ui.DogShapes
import com.dogscan.app.ui.IconAction
import com.dogscan.app.ui.PrimaryButton
import com.dogscan.app.ui.ScreenHeader
import com.dogscan.app.ui.SecondaryButton
import com.dogscan.app.ui.ToolAction
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class FoundCode(val text: String, val format: BarcodeFormat)

private val formats = listOf(
    BarcodeFormat.QR_CODE, BarcodeFormat.DATA_MATRIX, BarcodeFormat.AZTEC, BarcodeFormat.PDF_417, BarcodeFormat.EAN_13,
    BarcodeFormat.EAN_8, BarcodeFormat.UPC_A, BarcodeFormat.UPC_E, BarcodeFormat.CODE_128, BarcodeFormat.CODE_93,
    BarcodeFormat.CODE_39, BarcodeFormat.ITF, BarcodeFormat.CODABAR,
)

/**
 * Reads a code from brightness values, one byte a pixel. Also turned by 90 degrees, as bar codes are only read along
 * rows (both ways), and inverted for light codes on dark. [hard] spends more time, for a still picture.
 */
fun decodeCode(luma: ByteArray, width: Int, height: Int, hard: Boolean): FoundCode? {
    val hints = buildMap<DecodeHintType, Any> {
        put(DecodeHintType.POSSIBLE_FORMATS, formats)
        if (hard) put(DecodeHintType.TRY_HARDER, true)
    }
    val reader = MultiFormatReader().apply { setHints(hints) }
    val turned by lazy { turnedRight(luma, width, height) }
    for (inverted in listOf(false, true)) {
        for (sideways in listOf(false, true)) {
            val across = if (sideways) height else width
            val down = if (sideways) width else height
            val plain = PlanarYUVLuminanceSource(if (sideways) turned else luma, across, down, 0, 0, across, down, false)
            try {
                val result = reader.decodeWithState(BinaryBitmap(HybridBinarizer(if (inverted) plain.invert() else plain)))
                return FoundCode(result.text, result.barcodeFormat)
            } catch (_: ReaderException) {
                // Nothing this way.
            } finally {
                reader.reset()
            }
        }
    }
    return null
}

private fun turnedRight(luma: ByteArray, width: Int, height: Int) = ByteArray(width * height).also {
    for (y in 0 until height) for (x in 0 until width) it[x * height + height - 1 - y] = luma[y * width + x]
}

/** The Y plane of a camera frame without the padding at the ends of its rows. */
fun lumaPlane(plane: ByteBuffer, width: Int, height: Int, rowStride: Int, pixelStride: Int): ByteArray {
    val out = ByteArray(width * height)
    for (y in 0 until height) {
        if (pixelStride == 1) {
            plane.position(y * rowStride)
            plane.get(out, y * width, width)
        } else {
            for (x in 0 until width) out[y * width + x] = plane.get(y * rowStride + x * pixelStride)
        }
    }
    return out
}

/** A code in a picture. What is see-through counts as white, as it is shown. */
fun decodeCode(picture: Bitmap): FoundCode? {
    val width = picture.width
    val pixels = IntArray(width * picture.height)
    picture.getPixels(pixels, 0, width, 0, 0, width, picture.height)
    val luma = ByteArray(pixels.size) {
        val color = pixels[it]
        val alpha = color ushr 24
        val gray = ((color shr 16 and 255) * 77 + (color shr 8 and 255) * 150 + (color and 255) * 29) shr 8
        ((gray * alpha + 255 * (255 - alpha)) / 255).toByte()
    }
    return decodeCode(luma, width, picture.height, hard = true)
}

private fun decodePicture(context: Context, uri: Uri): FoundCode? {
    fun open() = checkNotNull(context.contentResolver.openInputStream(uri))
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    open().use { BitmapFactory.decodeStream(it, null, bounds) }
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 2000) sample *= 2
    // A noisy photo often reads better smaller.
    for (size in listOf(sample, sample * 2, sample * 4)) {
        val picture = open().use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = size }) }
            ?: return null
        val found = decodeCode(picture)
        picture.recycle()
        if (found != null) return found
    }
    return null
}

enum class CodeKind(@param:StringRes val title: Int) {
    LINK(R.string.code_link), WIFI(R.string.code_wifi), CONTACT(R.string.code_contact), PHONE(R.string.code_phone),
    EMAIL(R.string.code_email), TEXT(R.string.code_text), PRODUCT(R.string.code_product),
}

/** [text] is what is shown and copied. [address] is what "Open" asks the system for: http, https, tel or mailto only. */
data class CodeContent(
    val kind: CodeKind, val text: String, val address: String? = null, val network: String = "", val password: String = "",
)

private val web = Regex("(?i)https?://\\S+")
private val mail = Regex("[^@\\s:]+@[^@\\s]+\\.[^@\\s]+")

/** "KEY:value;" pairs as in Wi-Fi, MECARD and MATMSG codes, where a backslash takes the next character as it is. */
private fun codeFields(body: String): List<Pair<String, String>> {
    val fields = mutableListOf<String>()
    val field = StringBuilder()
    var escaped = false
    for (char in body) {
        when {
            escaped -> field.append(char).also { escaped = false }
            char == '\\' -> escaped = true
            char == ';' -> fields.add(field.toString()).also { field.clear() }
            else -> field.append(char)
        }
    }
    fields.add(field.toString())
    return fields.filter { ':' in it }.map { it.substringBefore(':').uppercase() to it.substringAfter(':') }
}

private fun phoneAddress(number: String) =
    number.takeIf { it.matches(Regex("[0-9+*#() .\\-]+")) }?.let { "tel:" + it.replace(" ", "").replace("#", "%23") }

fun parseCode(raw: String, format: BarcodeFormat): CodeContent {
    val text = raw.trim()
    fun starts(prefix: String) = text.startsWith(prefix, ignoreCase = true)
    val product = format in listOf(BarcodeFormat.EAN_13, BarcodeFormat.EAN_8, BarcodeFormat.UPC_A, BarcodeFormat.UPC_E)
    return when {
        product -> CodeContent(CodeKind.PRODUCT, text)
        starts("WIFI:") -> {
            val fields = codeFields(text.substring(5)).toMap()
            fun value(key: String) = fields[key].orEmpty().let {
                if (it.length > 1 && it.startsWith('"') && it.endsWith('"')) it.substring(1, it.length - 1) else it
            }
            CodeContent(CodeKind.WIFI, raw, network = value("S"), password = value("P"))
        }
        text.matches(web) -> CodeContent(CodeKind.LINK, text, text)
        starts("www.") && text.none { it.isWhitespace() } -> CodeContent(CodeKind.LINK, text, "https://$text")
        starts("tel:") -> CodeContent(CodeKind.PHONE, text.substring(4), phoneAddress(text.substring(4)))
        starts("mailto:") -> CodeContent(CodeKind.EMAIL, text.substring(7).substringBefore('?'), text)
        starts("MATMSG:") -> {
            val fields = codeFields(text.substring(7)).toMap()
            val to = fields["TO"].orEmpty()
            val shown = listOfNotNull(to, fields["SUB"], fields["BODY"]).filter { it.isNotEmpty() }.joinToString("\n")
            CodeContent(CodeKind.EMAIL, shown, to.takeIf { it.matches(mail) }?.let { "mailto:$it" })
        }
        text.matches(mail) -> CodeContent(CodeKind.EMAIL, text, "mailto:$text")
        starts("MECARD:") -> CodeContent(CodeKind.CONTACT, codeFields(text.substring(7)).joinToString("\n") { it.second })
        starts("BEGIN:VCARD") -> CodeContent(
            CodeKind.CONTACT,
            text.lines().filterNot { line -> listOf("BEGIN:", "END:", "VERSION:").any { line.startsWith(it, true) } }
                .joinToString("\n"),
        )
        else -> CodeContent(CodeKind.TEXT, raw)
    }
}

/** The camera with its preview, giving the brightness of its frames to a reader. */
private class CodeCamera(private val context: Context) {
    val view = PreviewView(context).apply {
        scaleType = PreviewView.ScaleType.FILL_CENTER
        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
    }
    private val thread = Executors.newSingleThreadExecutor()
    private var provider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var released = false

    /** Set while a result is shown. */
    @Volatile var paused = false

    fun bind(owner: LifecycleOwner, found: (FoundCode) -> Unit, ready: (hasTorch: Boolean) -> Unit, failed: () -> Unit) {
        val future = ProcessCameraProvider.getInstance(context)
        val main = ContextCompat.getMainExecutor(context)
        future.addListener({
            if (released) return@addListener
            runCatching {
                val cameras = future.get()
                val preview = Preview.Builder().build().also { it.surfaceProvider = view.surfaceProvider }
                val strategy = ResolutionStrategy(Size(1280, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)
                val analysis = ImageAnalysis.Builder()
                    .setResolutionSelector(ResolutionSelector.Builder().setResolutionStrategy(strategy).build())
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                analysis.setAnalyzer(thread) { image ->
                    image.use {
                        if (paused) return@use
                        val plane = it.planes[0]
                        val code = runCatching {
                            val luma = lumaPlane(plane.buffer, it.width, it.height, plane.rowStride, plane.pixelStride)
                            decodeCode(luma, it.width, it.height, hard = false)
                        }.getOrNull() ?: return@use
                        paused = true
                        main.execute { found(code) }
                    }
                }
                cameras.unbindAll()
                val selector = if (cameras.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) CameraSelector.DEFAULT_BACK_CAMERA
                else CameraSelector.DEFAULT_FRONT_CAMERA
                val bound = cameras.bindToLifecycle(owner, selector, preview, analysis)
                provider = cameras
                camera = bound
                ready(bound.cameraInfo.hasFlashUnit())
            }.onFailure { failed() }
        }, main)
    }

    fun torch(on: Boolean) {
        camera?.cameraControl?.enableTorch(on)
    }

    fun release() {
        released = true
        provider?.unbindAll()
        thread.shutdown()
    }
}

enum class CodeAccess { GRANTED, ASK, DENIED, BROKEN }

class CodeActions(
    val back: () -> Unit = {}, val torch: () -> Unit = {}, val allow: () -> Unit = {}, val picture: () -> Unit = {},
    val again: () -> Unit = {}, val copy: (text: String, secret: Boolean) -> Unit = { _, _ -> },
    val share: (String) -> Unit = {}, val open: (String) -> Unit = {},
)

@Composable
fun ScanCodeScreen(work: ToolWork, onBack: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    fun granted() = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    var allowed by remember { mutableStateOf(granted()) }
    var refused by rememberSaveable { mutableStateOf(false) }
    var asked by rememberSaveable { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        allowed = it
        refused = !it
    }
    LaunchedEffect(Unit) {
        if (!allowed && !asked) {
            asked = true
            permission.launch(Manifest.permission.CAMERA)
        }
    }
    // The user may have changed it in the settings.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { allowed = granted() }

    var text by rememberSaveable { mutableStateOf<String?>(null) }
    var format by rememberSaveable { mutableStateOf(BarcodeFormat.QR_CODE) }
    var broken by remember { mutableStateOf(false) }
    var hasTorch by remember { mutableStateOf(false) }
    var torch by remember { mutableStateOf(false) }
    var opening by rememberSaveable { mutableStateOf<String?>(null) }
    val camera = remember { CodeCamera(context) }
    DisposableEffect(Unit) { onDispose { camera.release() } }
    // The camera turns the light off by itself when the app is left.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { torch = false }

    fun show(code: FoundCode) {
        format = code.format
        text = code.text
    }
    SideEffect { camera.paused = text != null }
    LaunchedEffect(allowed) {
        if (allowed) camera.bind(owner, ::show, { hasTorch = it }, { broken = true })
    }

    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val found = withContext(Dispatchers.IO) {
                try {
                    decodePicture(context.applicationContext, uri)
                } catch (e: Exception) {
                    null
                } catch (e: OutOfMemoryError) {
                    null
                }
            }
            if (found != null) show(found) else work.say(R.string.code_none)
        }
    }

    LightSystemBarIcons()
    val content = text?.let { parseCode(it, format) }
    CodeLayout(
        when {
            !allowed -> if (refused) CodeAccess.DENIED else CodeAccess.ASK
            broken -> CodeAccess.BROKEN
            else -> CodeAccess.GRANTED
        },
        hasTorch, torch, content,
        CodeActions(
            back = onBack,
            torch = {
                torch = !torch
                camera.torch(torch)
            },
            allow = {
                if (!refused) permission.launch(Manifest.permission.CAMERA)
                else context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
                )
            },
            picture = { gallery.open(context, PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            again = { text = null },
            copy = { value, secret ->
                copy(context, value, secret)
                // Android 13 and newer confirm it themselves.
                if (Build.VERSION.SDK_INT < 33) work.say(R.string.code_copied)
            },
            share = {
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, it)
                context.startActivity(Intent.createChooser(send, null))
            },
            open = { opening = it },
        ),
    ) { modifier -> AndroidView({ camera.view }, modifier) }

    opening?.let { address ->
        AlertDialog(
            onDismissRequest = { opening = null },
            title = { Text(stringResource(R.string.code_open_title)) },
            text = { Text(address, Modifier.heightIn(max = 240.dp).verticalScroll(rememberScrollState())) },
            confirmButton = {
                TextButton(onClick = {
                    opening = null
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(address).normalizeScheme()))
                    } catch (e: ActivityNotFoundException) {
                        work.say(R.string.code_no_app)
                    }
                }) { Text(stringResource(R.string.open_action)) }
            },
            dismissButton = { TextButton(onClick = { opening = null }) { Text(stringResource(R.string.cancel)) } },
            shape = DogShapes.Dialog,
        )
    }
}

private fun copy(context: Context, text: String, secret: Boolean) {
    val clip = ClipData.newPlainText("code", text)
    // Keeps a password out of the preview the system shows.
    if (secret) {
        val key = if (Build.VERSION.SDK_INT >= 33) ClipDescription.EXTRA_IS_SENSITIVE else "android.content.extra.IS_SENSITIVE"
        clip.description.extras = PersistableBundle().apply { putBoolean(key, true) }
    }
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
}

/** This screen is dark, which the app only knows for routes of its own. */
@Composable
private fun LightSystemBarIcons() {
    val view = LocalView.current
    val window = LocalActivity.current?.window ?: return
    val controller = remember(window, view) { WindowCompat.getInsetsController(window, view) }
    SideEffect {
        controller.isAppearanceLightStatusBars = false
        controller.isAppearanceLightNavigationBars = false
    }
    DisposableEffect(controller) {
        onDispose {
            controller.isAppearanceLightStatusBars = !DogColors.night
            controller.isAppearanceLightNavigationBars = !DogColors.night
        }
    }
}

@Composable
internal fun CodeLayout(
    access: CodeAccess, hasTorch: Boolean, torch: Boolean, found: CodeContent?, actions: CodeActions,
    camera: @Composable (Modifier) -> Unit,
) = Column(Modifier.fillMaxSize().background(DogColors.Dark)) {
    ScreenHeader(stringResource(R.string.tool_scan_code), null, actions.back, dark = true) {
        if (access == CodeAccess.GRANTED && hasTorch) {
            IconAction(
                if (torch) R.drawable.ic_flash else R.drawable.ic_flash_off,
                stringResource(if (torch) R.string.code_torch_off else R.string.code_torch_on), actions.torch, tint = Color.White,
            )
        }
    }
    Box(Modifier.weight(1f).fillMaxWidth().clipToBounds(), contentAlignment = Alignment.Center) {
        if (access == CodeAccess.GRANTED) {
            camera(Modifier.fillMaxSize())
            if (found == null) Frame()
        } else {
            NoCamera(access, actions.allow)
        }
    }
    if (found != null) {
        FoundPanel(found, actions)
    } else {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (access == CodeAccess.GRANTED) {
                Text(stringResource(R.string.code_hint), color = DogColors.DarkMuted, style = MaterialTheme.typography.bodySmall)
            }
            SecondaryButton(
                stringResource(R.string.code_from_picture), actions.picture, icon = R.drawable.ic_image,
            )
        }
    }
}

/** A square window with marked corners; the rest of the view is dimmed. The whole view is read all the same. */
@Composable
private fun Frame() = Canvas(Modifier.fillMaxSize()) {
    val side = minOf(size.width, size.height) * .72f
    val left = (size.width - side) / 2
    val top = (size.height - side) / 2
    val dim = Color(0x80000000)
    drawRect(dim, size = Area(size.width, top))
    drawRect(dim, Offset(0f, top + side), Area(size.width, size.height - top - side))
    drawRect(dim, Offset(0f, top), Area(left, side))
    drawRect(dim, Offset(left + side, top), Area(left, side))
    val arm = side * .1f
    val thick = 2.dp.toPx()
    for (x in listOf(left, left + side)) {
        for (y in listOf(top, top + side)) {
            val across = if (x == left) arm else -arm
            val down = if (y == top) arm else -arm
            drawLine(Color.White, Offset(x, y), Offset(x + across, y), thick)
            drawLine(Color.White, Offset(x, y), Offset(x, y + down), thick)
        }
    }
}

@Composable
private fun NoCamera(access: CodeAccess, allow: () -> Unit) = Column(
    Modifier.padding(32.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
) {
    val message = when (access) {
        CodeAccess.ASK -> R.string.code_permission_ask
        CodeAccess.BROKEN -> R.string.code_camera_broken
        else -> R.string.code_permission_denied
    }
    Text(stringResource(message), color = Color.White, textAlign = TextAlign.Center)
    if (access != CodeAccess.BROKEN) {
        // The primary button is ink, which would not show on this screen.
        val label = if (access == CodeAccess.ASK) R.string.scan_permission_allow else R.string.scan_permission_settings
        SecondaryButton(
            stringResource(label), allow,
            container = Color.White, content = DogColors.OnPaper,
        )
    }
}

@Composable
private fun FoundPanel(found: CodeContent, actions: CodeActions) = Column(
    Modifier.fillMaxWidth().clip(DogShapes.Sheet).background(DogColors.Surface).navigationBarsPadding()
        .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 10.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
) {
    Text(stringResource(found.kind.title), color = DogColors.Muted, style = MaterialTheme.typography.labelMedium)
    Column(Modifier.heightIn(max = 200.dp).verticalScroll(rememberScrollState())) {
        if (found.kind == CodeKind.WIFI) {
            WifiRow(R.string.code_network, found.network, R.string.code_copy_network) { actions.copy(found.network, false) }
            if (found.password.isNotEmpty()) {
                WifiRow(R.string.code_password, found.password, R.string.code_copy_password) {
                    actions.copy(found.password, true)
                }
            }
        } else {
            SelectionContainer { Text(found.text) }
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f)) {
            if (found.kind != CodeKind.WIFI) {
                ToolAction(R.drawable.ic_copy, stringResource(R.string.code_copy), { actions.copy(found.text, false) })
            }
            val shared = if (found.kind == CodeKind.WIFI) {
                listOf(found.network, found.password).filter { it.isNotEmpty() }.joinToString("\n")
            } else {
                found.text
            }
            ToolAction(R.drawable.ic_share, stringResource(R.string.share), { actions.share(shared) })
            found.address?.let { address ->
                ToolAction(R.drawable.ic_chevron_right, stringResource(R.string.open_action), { actions.open(address) })
            }
        }
        PrimaryButton(stringResource(R.string.code_again), actions.again)
    }
}

@Composable
private fun WifiRow(@StringRes name: Int, value: String, @StringRes copyLabel: Int, copy: () -> Unit) =
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(name), color = DogColors.Muted, style = MaterialTheme.typography.bodySmall)
            SelectionContainer { Text(value, style = MaterialTheme.typography.titleSmall) }
        }
        IconAction(R.drawable.ic_copy, stringResource(copyLabel), copy)
    }
