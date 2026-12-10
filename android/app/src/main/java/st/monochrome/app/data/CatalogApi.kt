package st.monochrome.app.data

import st.monochrome.core.Catalog
import st.monochrome.core.defaultApiRoot
import st.monochrome.core.normalizeApiRoot

class CatalogApi internal constructor(private val core: Catalog) {
    suspend fun search(query: String): SearchResults = core.search(query)

    suspend fun album(id: String): AlbumPage = core.album(id)

    suspend fun artist(id: String): ArtistPage = core.artist(id)

    companion object {
        val DEFAULT_API_ROOT: String = defaultApiRoot()

        fun normalizeRoot(input: String): String? = normalizeApiRoot(input)
    }
}
