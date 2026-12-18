package dev.mainstein.openshelf.reader

import android.content.Context
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.util.DebugError
import org.readium.r2.shared.util.Try
import org.readium.r2.shared.util.Url
import org.readium.r2.shared.util.asset.AssetRetriever
import org.readium.r2.shared.util.format.Specification
import org.readium.r2.shared.util.getOrElse
import org.readium.r2.shared.util.http.HttpClient
import org.readium.r2.shared.util.http.HttpError
import org.readium.r2.shared.util.http.HttpRequest
import org.readium.r2.shared.util.http.HttpStreamResponse
import org.readium.r2.shared.util.resource.Resource
import org.readium.r2.shared.util.resource.TransformingContainer
import org.readium.r2.shared.util.resource.TransformingResource
import org.readium.r2.shared.util.toUrl
import org.readium.r2.streamer.PublicationOpener
import org.readium.r2.streamer.parser.DefaultPublicationParser
import java.io.File

/** Opens EPUB and comic files with Readium. Books never reach the network, and their markup is sanitized. */
class Publications(context: Context) {
    /** Books are local files: any request a parser would make to the network is refused. */
    private object NoNetwork : HttpClient {
        override suspend fun stream(request: HttpRequest): Try<HttpStreamResponse, HttpError> =
            Try.failure(HttpError.Unreachable(DebugError("Network access is disabled for books")))
    }

    private val assets = AssetRetriever(context.contentResolver, NoNetwork)
    private val opener = PublicationOpener(
        publicationParser = DefaultPublicationParser(context, NoNetwork, assets, null),
    )

    suspend fun open(file: File): Publication {
        val asset = assets.retrieve(file.toUrl(isDirectory = false)).getOrElse { error("Cannot read ${file.name}: ${it.message}") }
        if (!asset.format.conformsToAny(listOf(Specification.Epub, Specification.InformalComic))) {
            asset.close()
            error("Unsupported content in ${file.name}")
        }
        return opener.open(asset, allowUserInteraction = false, onCreatePublication = {
            val manifest = manifest
            container = TransformingContainer(container) { url, resource -> sanitized(url, manifest.linkWithHref(url)?.mediaType?.toString(), resource) }
        }).getOrElse { error("Cannot open ${file.name}: ${it.message}") }
    }

    private fun sanitized(url: Url, mediaType: String?, resource: Resource): Resource {
        val ext = url.path?.substringAfterLast('.', "")?.lowercase().orEmpty()
        val type = mediaType?.substringBefore(';')?.trim()?.lowercase().orEmpty()
        val kind = when {
            type == "application/xhtml+xml" || type == "image/svg+xml" || ext in setOf("xhtml", "xht", "svg") -> Kind.Xml
            type == "text/html" || ext in setOf("html", "htm") -> Kind.Html
            type == "text/css" || ext == "css" -> Kind.Css
            else -> return resource
        }
        return TransformingResource(resource) { bytes ->
            Try.success(
                runCatching {
                    when (kind) {
                        Kind.Xml -> Sanitizer.markup(bytes, xml = true)
                        Kind.Html -> Sanitizer.markup(bytes, xml = false)
                        Kind.Css -> {
                            val text = bytes.toString(Charsets.UTF_8)
                            val safe = Sanitizer.css(text)
                            if (safe == text) bytes else safe.toByteArray(Charsets.UTF_8)
                        }
                    }
                }.getOrElse { ByteArray(0) },
            )
        }
    }

    private enum class Kind { Xml, Html, Css }
}
