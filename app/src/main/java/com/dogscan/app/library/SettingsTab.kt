package com.dogscan.app.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.dogscan.app.BuildConfig
import com.dogscan.app.R
import com.dogscan.app.data.Appearance
import com.dogscan.app.data.Settings
import com.dogscan.app.scan.screens.nameOf
import com.dogscan.app.ui.DogColors
import com.dogscan.app.ui.DogIcon
import com.dogscan.app.ui.DogShapes
import com.dogscan.app.ui.SegmentedChoice
import com.dogscan.scan.Look

@Composable
fun SettingsTab(settings: Settings, onAbout: () -> Unit, bottomSpace: PaddingValues) = Column(
    Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState())
        .padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = bottomSpace.calculateBottomPadding()),
    verticalArrangement = Arrangement.spacedBy(20.dp),
) {
    Text(stringResource(R.string.tab_settings), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
    Section(stringResource(R.string.settings_filter), stringResource(R.string.settings_filter_note)) {
        Column(Modifier.selectableGroup()) {
            Look.entries.forEach { look ->
                val on = settings.look == look
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(on, role = Role.RadioButton) { settings.look = look }
                        .padding(horizontal = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(on, null)
                    Text(stringResource(nameOf(look)))
                }
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.settings_appearance), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
        SegmentedChoice(
            listOf(R.string.settings_system, R.string.settings_light, R.string.settings_dark).map { stringResource(it) },
            settings.appearance.ordinal, { settings.appearance = Appearance.entries[it] },
        )
    }
    Section(stringResource(R.string.settings_camera), null) {
        Row(
            Modifier.fillMaxWidth().toggleable(settings.autoCapture, role = Role.Switch) { settings.autoCapture = it }.padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.settings_auto))
                Text(stringResource(R.string.settings_auto_note), color = DogColors.Muted, style = MaterialTheme.typography.bodySmall)
            }
            Switch(settings.autoCapture, null)
        }
    }
    Section(stringResource(R.string.settings_app), null) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(role = Role.Button, onClick = onAbout).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.about), Modifier.weight(1f))
            DogIcon(R.drawable.ic_chevron_right, size = 20.dp, tint = DogColors.Muted)
        }
        HorizontalDivider(color = DogColors.Line)
        Text(stringResource(R.string.settings_version, BuildConfig.VERSION_NAME), Modifier.padding(14.dp), color = DogColors.Muted)
    }
}

@Composable
private fun Section(title: String, note: String?, content: @Composable ColumnScope.() -> Unit) =
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
        if (note != null) Text(note, color = DogColors.Muted, style = MaterialTheme.typography.bodySmall)
        Column(Modifier.fillMaxWidth().clip(DogShapes.Main).background(DogColors.Surface), content = content)
    }
