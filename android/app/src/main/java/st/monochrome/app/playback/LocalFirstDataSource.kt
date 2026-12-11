package st.monochrome.app.playback

import android.content.Context
import android.net.Uri
import androidx.media3.datasource.ContentDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.FileDataSource
import androidx.media3.datasource.TransferListener
import java.io.File

class LocalFirstDataSource private constructor(
    private val remote: DataSource,
    private val local: DataSource,
    private val content: DataSource,
    private val lookup: (String) -> String?,
) : DataSource {
    private var current: DataSource? = null

    override fun addTransferListener(transferListener: TransferListener) {
        remote.addTransferListener(transferListener)
        local.addTransferListener(transferListener)
        content.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val path = dataSpec.uri.takeIf { it.scheme == SCHEME }?.lastPathSegment?.let(lookup)
        val external = path?.startsWith("content://") == true
        val source = if (path == null) remote else if (external) content else local
        current = source
        return source.open(if (path == null) dataSpec else dataSpec.withUri(if (external) Uri.parse(path) else Uri.fromFile(File(path))))
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int = checkNotNull(current).read(buffer, offset, length)

    override fun getUri(): Uri? = current?.uri

    override fun getResponseHeaders(): Map<String, List<String>> = current?.responseHeaders ?: emptyMap()

    override fun close() {
        try {
            current?.close()
        } finally {
            current = null
        }
    }

    class Factory(private val context: Context, private val remote: DataSource.Factory, private val lookup: (String) -> String?) : DataSource.Factory {
        override fun createDataSource(): DataSource = LocalFirstDataSource(remote.createDataSource(), FileDataSource(), ContentDataSource(context), lookup)
    }
}
