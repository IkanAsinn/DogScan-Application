package com.dogscan.app.library

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.dogscan.app.container
import com.dogscan.app.data.DocItem
import com.dogscan.app.data.DocKind
import com.dogscan.app.data.Folder
import com.dogscan.app.data.FolderEntry
import com.dogscan.app.data.FolderStore
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class Tab { HOME, FILES, TOOLS, SETTINGS }

/** One level of the folder the user is browsing. */
data class Level(val tree: Uri, val documentId: String, val name: String)

sealed interface Listing {
    data object Loading : Listing
    data object Unreadable : Listing
    data class Entries(val entries: List<FolderEntry>) : Listing
}

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryViewModel(application: Application) : AndroidViewModel(application) {
    val documents = application.container.documents
    private val folderStore = FolderStore(application)
    val folders = folderStore.folders

    var tab by mutableStateOf(Tab.HOME)
    var showAbout by mutableStateOf(false)

    val query = MutableStateFlow("")
    val filter = MutableStateFlow<DocKind?>(null)

    val shown = combine(documents.recent, query, filter) { _, words, kind -> words to kind }
        .mapLatest { (words, kind) -> documents.search(words).filter { kind == null || it.kind == kind } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, documents.recent.value)

    val path = mutableStateListOf<Level>()
    var listing by mutableStateOf<Listing>(Listing.Loading)
        private set

    private val opened = Channel<DocItem>(Channel.BUFFERED)
    private val failures = Channel<Unit>(Channel.BUFFERED)

    /** Documents that are ready to be shown. */
    val toShow = opened.receiveAsFlow()
    val failed = failures.receiveAsFlow()

    fun open(uri: Uri, scanned: Boolean = false) {
        viewModelScope.launch {
            runCatching { documents.open(uri, scanned) }
                .onSuccess { opened.send(it) }
                .onFailure { failures.send(Unit) }
        }
    }

    fun remove(item: DocItem) {
        viewModelScope.launch { documents.forget(item) }
    }

    fun addFolder(tree: Uri) {
        runCatching { folderStore.add(tree) }.onFailure { failures.trySend(Unit) }
    }

    fun removeFolder(folder: Folder) = folderStore.remove(folder)

    fun enter(level: Level) {
        path.add(level)
        load()
    }

    fun leaveFolder() {
        path.removeAt(path.lastIndex)
        load()
    }

    private fun load() {
        val level = path.lastOrNull() ?: return
        listing = Listing.Loading
        viewModelScope.launch {
            val entries = folderStore.children(level.tree, level.documentId)
            if (path.lastOrNull() == level) listing = entries?.let(Listing::Entries) ?: Listing.Unreadable
        }
    }
}
