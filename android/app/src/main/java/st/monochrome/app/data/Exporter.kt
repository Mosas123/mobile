package st.monochrome.app.data

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.webkit.MimeTypeMap
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import st.monochrome.core.DownloadFormat
import st.monochrome.core.MonoCore

data class ExportRequest(val ids: List<String>, val folders: Boolean)

class Exporter(private val context: Context, private val core: MonoCore) {
    val request = MutableStateFlow<ExportRequest?>(null)

    fun request(ids: List<String>, folders: Boolean) {
        if (ids.isNotEmpty()) request.value = ExportRequest(ids, folders)
    }

    suspend fun export(req: ExportRequest, tree: Uri, progress: suspend (Float) -> Unit): Int = withContext(Dispatchers.IO) {
        val plan = core.exportPlan(req.ids, req.folders, Transcoder.supported)
        val resolver = context.contentResolver
        val root = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val dirs = HashMap<String, Uri>()
        val tmp = File(context.cacheDir, "export").apply { mkdirs() }
        var count = 0
        plan.forEachIndexed { i, f ->
            val remote = f.source.startsWith("content://")
            val src = if (remote) File(tmp, UUID.randomUUID().toString() + "." + f.name.substringAfterLast('.')) else File(f.source)
            val out = File(tmp, UUID.randomUUID().toString() + "." + f.name.substringAfterLast('.'))
            try {
                if (remote) resolver.openInputStream(Uri.parse(f.source))!!.use { i -> src.outputStream().use { i.copyTo(it) } }
                val converted = f.format != DownloadFormat.ORIGINAL && Transcoder.convert(src, out, f.format)
                if (!converted) src.copyTo(out, overwrite = true)
                runCatching { core.tagExport(out.path, f.trackId) }
                val name = if (converted || f.format == DownloadFormat.ORIGINAL) f.name else f.name.substringBeforeLast('.') + "." + src.extension
                val parent = if (f.folder.isEmpty()) root else dirs.getOrPut(f.folder) { resolver.folder(root, f.folder) }
                val doc = DocumentsContract.createDocument(resolver, parent, mimeOf(name), name) ?: error("create")
                resolver.openOutputStream(doc)!!.use { o -> out.inputStream().use { it.copyTo(o) } }
                count++
            } catch (_: Exception) {
            } finally {
                out.delete()
                if (remote) src.delete()
            }
            progress((i + 1f) / plan.size)
        }
        count
    }
}

fun ContentResolver.folder(root: Uri, path: String): Uri = path.split('/').filter { it.isNotEmpty() }.fold(root) { parent, name ->
    child(parent, name) ?: DocumentsContract.createDocument(this, parent, DocumentsContract.Document.MIME_TYPE_DIR, name) ?: error("mkdir")
}

private fun ContentResolver.child(parent: Uri, name: String): Uri? {
    val children = DocumentsContract.buildChildDocumentsUriUsingTree(parent, DocumentsContract.getDocumentId(parent))
    val cols = arrayOf(
        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        DocumentsContract.Document.COLUMN_MIME_TYPE,
    )
    query(children, cols, null, null, null)?.use { c ->
        while (c.moveToNext()) {
            if (c.getString(1) == name && c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR) {
                return DocumentsContract.buildDocumentUriUsingTree(parent, c.getString(0))
            }
        }
    }
    return null
}

fun mimeOf(name: String): String =
    MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase()) ?: "application/octet-stream"
