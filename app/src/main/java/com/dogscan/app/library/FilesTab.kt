package com.dogscan.app.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dogscan.app.R
import com.dogscan.app.data.Folder
import com.dogscan.app.data.FolderEntry
import com.dogscan.app.ui.DogColors
import com.dogscan.app.ui.DogIcon
import com.dogscan.app.ui.DogShapes
import com.dogscan.app.ui.IconAction
import com.dogscan.app.ui.OutlineButton
import com.dogscan.app.ui.PrimaryButton
import com.dogscan.app.ui.ScreenHeader

class FilesActions(
    val onOpenFile: () -> Unit = {},
    val onAddFolder: () -> Unit = {},
    val onRemoveFolder: (Folder) -> Unit = {},
    val onEnterFolder: (Folder) -> Unit = {},
    val onEntry: (FolderEntry) -> Unit = {},
    val onLeave: () -> Unit = {},
)

/** The added folders, or the content of the one being browsed when [folderName] is set. */
@Composable
fun FilesTab(folders: List<Folder>, folderName: String?, listing: Listing, actions: FilesActions, bottomSpace: PaddingValues) {
    Column(Modifier.fillMaxSize()) {
        if (folderName != null) ScreenHeader(folderName, null, actions.onLeave)
        else Text(
            stringResource(R.string.tab_files), Modifier.statusBarsPadding().padding(20.dp, 20.dp, 20.dp, 8.dp).semantics { heading() },
            style = MaterialTheme.typography.headlineMedium,
        )
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = bottomSpace.calculateBottomPadding()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (folderName == null) {
                item {
                    PrimaryButton(stringResource(R.string.open_file), actions.onOpenFile, Modifier.fillMaxWidth(), icon = R.drawable.ic_file)
                }
                item { OutlineButton(stringResource(R.string.add_folder), actions.onAddFolder, Modifier.fillMaxWidth(), icon = R.drawable.ic_plus) }
                item {
                    Text(stringResource(R.string.folders), Modifier.padding(top = 12.dp).semantics { heading() },
                        style = MaterialTheme.typography.titleMedium)
                }
                if (folders.isEmpty()) item { Note(stringResource(R.string.folders_empty)) }
                items(folders, key = { it.uri }) { folder ->
                    FileRow(R.drawable.ic_folder, DogColors.Ink, folder.name, null, { actions.onEnterFolder(folder) }) {
                        IconAction(R.drawable.ic_close, stringResource(R.string.remove_folder), { actions.onRemoveFolder(folder) }, tint = DogColors.Muted)
                    }
                }
            } else when (listing) {
                Listing.Loading -> item { Note(stringResource(R.string.opening)) }
                Listing.Unreadable -> item { Note(stringResource(R.string.folder_unreadable)) }
                is Listing.Entries -> {
                    if (listing.entries.isEmpty()) item { Note(stringResource(R.string.folder_empty)) }
                    items(listing.entries, key = { it.documentId }) { entry ->
                        if (entry.isFolder) FileRow(R.drawable.ic_folder, DogColors.Ink, entry.name, null, { actions.onEntry(entry) }) {
                            DogIcon(R.drawable.ic_chevron_right, Modifier.padding(end = 12.dp), tint = DogColors.Muted)
                        } else FileRow(R.drawable.ic_file, kindColor(entry.kind), entry.name, typeLabel(entry.name), { actions.onEntry(entry) })
                    }
                }
            }
        }
    }
}

@Composable
private fun Note(text: String) = Text(text, color = DogColors.Muted)

@Composable
private fun FileRow(
    icon: Int, tint: Color, name: String, type: String?, onClick: () -> Unit, trailing: @Composable () -> Unit = {},
) = Row(
    Modifier.fillMaxWidth().clip(DogShapes.Main).background(Color.White).clickable(role = Role.Button, onClick = onClick)
        .heightIn(min = 60.dp).padding(start = 14.dp, end = 4.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
    DogIcon(icon, tint = tint)
    Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
        Text(name, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (type != null) Text(type, color = tint, fontWeight = FontWeight.Bold, fontSize = 12.sp)
    }
    trailing()
}
