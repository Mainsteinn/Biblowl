package dev.mainstein.openshelf.reader

import android.content.Context
import org.readium.adapter.pdfium.document.PdfiumDocumentFactory
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.util.asset.AssetRetriever
import org.readium.r2.shared.util.getOrElse
import org.readium.r2.shared.util.http.DefaultHttpClient
import org.readium.r2.shared.util.toUrl
import org.readium.r2.streamer.PublicationOpener
import org.readium.r2.streamer.parser.DefaultPublicationParser
import java.io.File

/** Opens EPUB, PDF and comic files with Readium. */
class Publications(context: Context) {
    val http = DefaultHttpClient()
    val assets = AssetRetriever(context.contentResolver, http)
    private val opener = PublicationOpener(
        publicationParser = DefaultPublicationParser(context, http, assets, PdfiumDocumentFactory(context)),
    )

    suspend fun open(file: File): Publication {
        val asset = assets.retrieve(file.toUrl(isDirectory = false)).getOrElse { error("Cannot read ${file.name}: ${it.message}") }
        return opener.open(asset, allowUserInteraction = false).getOrElse { error("Cannot open ${file.name}: ${it.message}") }
    }
}
