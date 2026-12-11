package st.monochrome.app.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import st.monochrome.core.MonoCore

class DownloadFolder(private val context: Context, private val core: MonoCore, private val downloads: Downloads) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val skipped = HashSet<String>()

    val folder: StateFlow<String?> = downloads.state.map { it.settings.folder }.stateIn(scope, SharingStarted.Eagerly, downloads.state.value.settings.folder)

    init {
        scope.launch { downloads.state.collect { if (it.settings.folder != null && pending(it).isNotEmpty()) wake.trySend(Unit) } }
        scope.launch { for (u in wake) drain() }
    }

    fun choose(tree: Uri) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
        skipped.clear()
        downloads.setFolder(tree.toString())
    }

    fun reset() = downloads.setFolder(null)

    fun label(tree: String): String {
        val uri = Uri.parse(tree)
        val root = runCatching { DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri)) }.getOrNull()
        val name = root?.let {
            runCatching {
                context.contentResolver.query(it, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                }
            }.getOrNull()
        }
        return name ?: runCatching { DocumentsContract.getTreeDocumentId(uri).substringAfter(':') }.getOrNull()?.ifEmpty { null } ?: "Selected folder"
    }

    private fun pending(s: DownloadsState) = s.items.filter { it.done && it.uri == null && it.track.id !in skipped }

    private suspend fun drain() {
        while (true) {
            val tree = downloads.state.value.settings.folder?.let(Uri::parse) ?: return
            val next = pending(downloads.state.value).firstOrNull() ?: return
            if (!move(tree, next.track.id)) skipped += next.track.id
        }
    }

    private suspend fun move(tree: Uri, id: String): Boolean {
        val resolver = context.contentResolver
        val f = core.exportPlan(listOf(id), true, emptyList()).firstOrNull() ?: return false
        val src = File(f.source)
        if (!src.isFile) return false
        var doc: Uri? = null
        return try {
            runCatching { core.tagExport(src.path, id) }
            val root = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            val parent = if (f.folder.isEmpty()) root else resolver.folder(root, f.folder)
            doc = DocumentsContract.createDocument(resolver, parent, mimeOf(f.name), f.name) ?: return false
            resolver.openOutputStream(doc)!!.use { o -> src.inputStream().use { it.copyTo(o) } }
            if (downloads.relocate(id, doc.toString())) true else {
                runCatching { DocumentsContract.deleteDocument(resolver, doc) }
                true
            }
        } catch (_: Exception) {
            doc?.let { runCatching { DocumentsContract.deleteDocument(resolver, it) } }
            false
        }
    }
}
