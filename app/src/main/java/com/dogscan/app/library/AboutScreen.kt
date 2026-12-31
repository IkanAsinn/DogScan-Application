package com.dogscan.app.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dogscan.app.R
import com.dogscan.app.ui.DogColors
import com.dogscan.app.ui.DogShapes
import com.dogscan.app.ui.ScreenHeader

private class Component(val name: String, val license: String, val source: String)

// Names, licenses and addresses are not translated.
private val components = listOf(
    Component("LibreOffice", "Mozilla Public License 2.0. Unmodified build from F-Droid.", "https://www.libreoffice.org/download/source-code/"),
    Component("OpenCV", "Apache License 2.0", "https://github.com/opencv/opencv"),
    Component("ONNX Runtime", "MIT License", "https://github.com/microsoft/onnxruntime"),
    Component("DocAligner (document corner model)", "Apache License 2.0", "https://github.com/DocsaidLab/DocAligner"),
    Component("PP-LCNet (page orientation model)", "Apache License 2.0", "https://github.com/PaddlePaddle/PaddleOCR"),
    Component("UVDoc (page unwarping model)", "MIT License", "https://github.com/tanguymagne/UVDoc"),
    Component("PdfBox-Android", "Apache License 2.0", "https://github.com/TomRoush/PdfBox-Android"),
    Component("ZXing", "Apache License 2.0", "https://github.com/zxing/zxing"),
    Component("AndroidX and Jetpack Compose", "Apache License 2.0", "https://android.googlesource.com/platform/frameworks/support/"),
    Component("Inter (font)", "SIL Open Font License 1.1", "https://github.com/rsms/inter"),
    Component("Material Symbols (icons)", "Apache License 2.0", "https://github.com/google/material-design-icons"),
    Component("ML Kit text recognition", "ML Kit Terms of Service (not open source)", "https://developers.google.com/ml-kit/terms"),
)

@Composable
fun AboutScreen(onBack: () -> Unit) = Column(Modifier.fillMaxSize().background(DogColors.Background)) {
    ScreenHeader(stringResource(R.string.about), null, onBack)
    LazyColumn(
        contentPadding = PaddingValues(
            start = 20.dp, end = 20.dp, top = 8.dp,
            bottom = 20.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
        ),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item { Text(stringResource(R.string.about_intro), color = DogColors.Muted) }
        items(components) { component ->
            // Selectable rather than clickable: the app has no network access, the user copies the address.
            SelectionContainer {
                Column(Modifier.fillMaxWidth().clip(DogShapes.Main).background(DogColors.Surface).padding(14.dp)) {
                    Text(component.name, style = MaterialTheme.typography.titleSmall)
                    Text(component.license, style = MaterialTheme.typography.bodySmall)
                    Text(component.source, color = DogColors.Word, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
