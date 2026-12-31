package com.dogscan.app.viewer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.dogscan.app.R
import com.dogscan.app.ui.DogColors
import com.dogscan.app.ui.DogIcon
import com.dogscan.app.ui.DogShapes
import com.dogscan.app.ui.IconAction
import com.dogscan.app.ui.PrimaryButton
import kotlinx.coroutines.flow.drop

/** White bar at the bottom of a viewer. Fixed height, so very large system fonts stop growing at 130 %. */
@Composable
fun ViewerBar(actions: @Composable RowScope.() -> Unit) = Column(Modifier.fillMaxWidth().background(DogColors.Surface)) {
    HorizontalDivider(color = DogColors.Line)
    val density = LocalDensity.current
    val inset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(1.3f))) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = maxOf(inset, 12.dp)), content = actions)
    }
}

/** The header turned into a search field with the number of matches and arrows. */
@Composable
fun SearchHeader(
    query: String, status: String, hasMatches: Boolean,
    onQuery: (String) -> Unit, onStep: (Int) -> Unit, onClose: () -> Unit,
) = Column(Modifier.fillMaxWidth().background(DogColors.Surface)) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Row(
        Modifier.statusBarsPadding().padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        IconAction(R.drawable.ic_close, stringResource(R.string.close), onClose)
        val style = MaterialTheme.typography.bodyLarge.copy(color = DogColors.Ink)
        Column(Modifier.weight(1f)) {
            val text = rememberTextFieldState(query)
            val report by rememberUpdatedState(onQuery)
            LaunchedEffect(text) {
                // Only changes are reported: the first value is already being searched.
                snapshotFlow { text.text.toString() }.drop(1).collect { report(it) }
            }
            BasicTextField(
                text, Modifier.fillMaxWidth().focusRequester(focus), textStyle = style,
                cursorBrush = SolidColor(DogColors.Ink), lineLimits = TextFieldLineLimits.SingleLine,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                onKeyboardAction = { onStep(1) },
                decorator = { field ->
                    if (text.text.isEmpty()) Text(stringResource(R.string.search_document), style = style, color = DogColors.Muted, maxLines = 1)
                    field()
                },
            )
            if (status.isNotEmpty()) Text(status, style = MaterialTheme.typography.bodySmall, color = DogColors.Muted)
        }
        IconAction(R.drawable.ic_chevron_up, stringResource(R.string.previous_match), { onStep(-1) }, enabled = hasMatches)
        IconAction(R.drawable.ic_chevron_down, stringResource(R.string.next_match), { onStep(1) }, enabled = hasMatches)
    }
    HorizontalDivider(color = DogColors.Line)
}

@Composable
fun Loading() = Column(
    Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    horizontalAlignment = Alignment.CenterHorizontally,
) {
    CircularProgressIndicator(color = DogColors.Ink)
    Text(stringResource(R.string.opening), color = DogColors.Muted)
}

@Composable
fun Problem(message: String, onRetry: (() -> Unit)?, onBack: () -> Unit) = Column(
    Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    horizontalAlignment = Alignment.CenterHorizontally,
) {
    DogIcon(R.drawable.ic_info, size = 40.dp, tint = DogColors.Pdf)
    Text(message, textAlign = TextAlign.Center)
    if (onRetry != null) PrimaryButton(stringResource(R.string.try_again), onRetry)
    TextButton(onBack) { Text(stringResource(R.string.back)) }
}

@Composable
fun PasswordDialog(wrong: Boolean, onSubmit: (String) -> Unit, onCancel: () -> Unit) {
    val password = remember { TextFieldState() } // never kept in the saved state
    val submit = { if (password.text.isNotEmpty()) onSubmit(password.text.toString()) }
    AlertDialog(
        onDismissRequest = onCancel,
        shape = DogShapes.Dialog,
        title = { Text(stringResource(R.string.password_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.password_text))
                OutlinedSecureTextField(
                    password, isError = wrong,
                    label = { Text(stringResource(R.string.password)) },
                    supportingText = if (wrong) ({ Text(stringResource(R.string.wrong_password)) }) else null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
                    onKeyboardAction = { submit() },
                )
            }
        },
        confirmButton = { TextButton({ submit() }, enabled = password.text.isNotEmpty()) { Text(stringResource(R.string.open_action)) } },
        dismissButton = { TextButton(onCancel) { Text(stringResource(R.string.cancel)) } },
    )
}
