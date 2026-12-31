package com.dogscan.app.tools

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.dogscan.app.R
import com.dogscan.app.scan.export.safeName
import com.dogscan.app.ui.DogColors
import com.dogscan.app.ui.DogShapes
import com.dogscan.app.ui.ToolAction
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import java.io.File
import java.security.SecureRandom

/** Writes [source] to [out], encrypted with AES-256 and opened only with [password]. */
fun lockPdf(source: File, password: String, out: File) {
    // Nobody needs the owner password, so it is random and forgotten.
    val owner = ByteArray(24).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }
    PDDocument.load(source, MemoryUsageSetting.setupTempFileOnly()).use { document ->
        document.protect(StandardProtectionPolicy(owner, password, AccessPermission()).apply { encryptionKeyLength = 256 })
        document.save(out)
    }
}

@Composable
fun LockScreen(source: ToolSource, work: ToolWork, onBack: () -> Unit) {
    // Not rememberTextFieldState: that one would put the password into the saved state.
    val password = remember { TextFieldState() }
    val again = remember { TextFieldState() }
    val typed = password.text.toString()
    val differ = again.text.isNotEmpty() && typed != again.text.toString()
    val ready = typed.isNotEmpty() && typed == again.text.toString()
    val lockedName = stringResource(R.string.lock_name, source.name)
    val unlockedName = stringResource(R.string.lock_name_removed, source.name)
    fun lock() {
        if (!ready) return
        work.run { _ ->
            val out = File(work.folder, "${safeName(lockedName, "Locked")}.pdf")
            lockPdf(source.pdf, typed, out)
            ToolResult.Document(out)
        }
    }
    ToolScaffold(
        stringResource(R.string.tool_lock), source.name, onBack, stringResource(R.string.lock_action), ::lock,
        actionEnabled = ready,
        tools = {
            if (source.wasLocked) ToolAction(R.drawable.ic_unlock, stringResource(R.string.lock_remove), {
                work.run { _ ->
                    // The source of a tool never has protection.
                    ToolResult.Document(source.pdf.copyTo(File(work.folder, "${safeName(unlockedName, "Unlocked")}.pdf"), true))
                }
            })
        },
    ) { modifier ->
        Column(modifier) {
            Box(Modifier.weight(1f).fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                PagePicture(source.pages, 0, 600, stringResource(R.string.scan_page_number, 1))
            }
            Column(
                Modifier.fillMaxWidth().background(DogColors.Surface).verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                OutlinedSecureTextField(
                    password, Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.password)) }, shape = DogShapes.Main,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Next),
                )
                OutlinedSecureTextField(
                    again, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.lock_again)) }, shape = DogShapes.Main,
                    isError = differ, supportingText = if (differ) ({ Text(stringResource(R.string.lock_differ)) }) else null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
                    onKeyboardAction = { lock() },
                )
                Text(stringResource(R.string.lock_warning), color = DogColors.Muted, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
