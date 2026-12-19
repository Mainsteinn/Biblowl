package dev.mainstein.biblowl.sync

import android.content.Context
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Google Drive access with the two narrow scopes the app needs: files it created itself
 * (the "Biblowl" folder) and its hidden app-data folder for sync documents.
 */
object DriveAuth {
    private const val SCOPE_FILE = "https://www.googleapis.com/auth/drive.file"
    private const val SCOPE_APPDATA = "https://www.googleapis.com/auth/drive.appdata"

    val request: AuthorizationRequest = AuthorizationRequest.builder()
        .setRequestedScopes(listOf(Scope(SCOPE_FILE), Scope(SCOPE_APPDATA)))
        .build()

    class NeedsSignIn : Exception("Sign in to Google again to keep syncing.")

    suspend fun authorize(context: Context): AuthorizationResult = suspendCancellableCoroutine { cont ->
        Identity.getAuthorizationClient(context).authorize(request)
            .addOnSuccessListener { cont.resume(it) }
            .addOnFailureListener { cont.resumeWithException(it) }
    }

    /** An access token if the user already granted access; never shows UI. */
    suspend fun token(context: Context): String {
        val r = authorize(context)
        if (r.hasResolution()) throw NeedsSignIn()
        return r.accessToken ?: throw NeedsSignIn()
    }
}

class DriveFile(val id: String, val name: String, val modified: String, val size: Long, val props: Map<String, String>)

class Drive(private val token: String) {
    private val api = "https://www.googleapis.com/drive/v3"
    private val upload = "https://www.googleapis.com/upload/drive/v3"
    private val json = Json { ignoreUnknownKeys = true }

    class HttpError(val code: Int, msg: String) : IOException("Drive $code: $msg")

    private fun open(url: String, method: String = "GET", type: String? = null): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = if (method == "PATCH") "POST" else method
            if (method == "PATCH") setRequestProperty("X-HTTP-Method-Override", "PATCH")
            setRequestProperty("Authorization", "Bearer $token")
            connectTimeout = 20_000
            readTimeout = 60_000
            if (type != null) { doOutput = true; setRequestProperty("Content-Type", type) }
        }

    private fun HttpURLConnection.check(): HttpURLConnection {
        if (responseCode !in 200..299) {
            val body = errorStream?.bufferedReader()?.readText().orEmpty()
            disconnect()
            throw HttpError(responseCode, body.take(300))
        }
        return this
    }

    private fun HttpURLConnection.readJson(): JsonObject = check().inputStream.use { json.parseToJsonElement(it.bufferedReader().readText()).jsonObject }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    fun user(): String = open("$api/about?fields=user(emailAddress,displayName)").readJson()["user"]?.jsonObject
        ?.get("emailAddress")?.jsonPrimitive?.content.orEmpty()

    fun list(query: String, appData: Boolean): List<DriveFile> {
        val out = mutableListOf<DriveFile>()
        var page: String? = null
        do {
            val url = "$api/files?pageSize=1000&q=${enc(query)}" +
                (if (appData) "&spaces=appDataFolder" else "") +
                "&fields=${enc("nextPageToken,files(id,name,modifiedTime,size,appProperties)")}" +
                (page?.let { "&pageToken=${enc(it)}" } ?: "")
            val o = open(url).readJson()
            o["files"]?.jsonArray?.forEach { f ->
                val m = f.jsonObject
                out += DriveFile(
                    id = m["id"]!!.jsonPrimitive.content,
                    name = m["name"]?.jsonPrimitive?.content.orEmpty(),
                    modified = m["modifiedTime"]?.jsonPrimitive?.content.orEmpty(),
                    size = m["size"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0,
                    props = m["appProperties"]?.jsonObject?.mapValues { it.value.jsonPrimitive.content }.orEmpty(),
                )
            }
            page = o["nextPageToken"]?.jsonPrimitive?.content
        } while (page != null)
        return out
    }

    /** Sync documents are small; anything bigger is not ours. */
    fun download(id: String): ByteArray =
        open("$api/files/${checkId(id)}?alt=media").check().inputStream.use { dev.mainstein.biblowl.convert.Limits.read(it, 32L * 1024 * 1024) }

    fun downloadTo(id: String, target: File) = open("$api/files/${checkId(id)}?alt=media").check().inputStream.use { inp ->
        target.outputStream().use { dev.mainstein.biblowl.convert.Limits.copy(inp, it, dev.mainstein.biblowl.convert.Limits.FILE) }
    }

    /** Finds the books folder by [name], else by any of the [older] names it had, else creates it. */
    fun folder(name: String, vararg older: String): String {
        for (n in listOf(name, *older)) {
            val q = "name = '${n.replace("'", "\\'")}' and mimeType = 'application/vnd.google-apps.folder' and trashed = false and 'root' in parents"
            list(q, appData = false).firstOrNull()?.let { return it.id }
        }
        val meta = buildJsonObject { put("name", name); put("mimeType", "application/vnd.google-apps.folder") }
        val c = open("$api/files?fields=id", "POST", "application/json; charset=UTF-8")
        c.outputStream.use { it.write(meta.toString().toByteArray()) }
        return c.readJson()["id"]!!.jsonPrimitive.content
    }

    /** Creates a file (resumable upload, so large books work on slow links) and returns its id and time. */
    fun create(name: String, mime: String, parent: String, props: Map<String, String>, size: Long, data: () -> InputStream): DriveFile {
        val meta = buildJsonObject {
            put("name", name)
            putJsonArray("parents") { add(kotlinx.serialization.json.JsonPrimitive(parent)) }
            if (props.isNotEmpty()) putJsonObject("appProperties") { props.forEach { (k, v) -> put(k, v) } }
        }
        val start = open("$upload/files?uploadType=resumable&fields=id,name,modifiedTime,size", "POST", "application/json; charset=UTF-8")
        start.setRequestProperty("X-Upload-Content-Type", mime)
        start.setRequestProperty("X-Upload-Content-Length", size.toString())
        start.outputStream.use { it.write(meta.toString().toByteArray()) }
        val location = start.check().getHeaderField("Location") ?: throw IOException("Drive gave no upload address")
        start.disconnect()
        return put(location, mime, size, data)
    }

    /** Replaces a file's content. */
    fun update(id: String, mime: String, size: Long, data: () -> InputStream): DriveFile {
        val start = open("$upload/files/${checkId(id)}?uploadType=resumable&fields=id,name,modifiedTime,size", "PATCH", "application/json; charset=UTF-8")
        start.setRequestProperty("X-Upload-Content-Type", mime)
        start.outputStream.use { it.write("{}".toByteArray()) }
        val location = start.check().getHeaderField("Location") ?: throw IOException("Drive gave no upload address")
        start.disconnect()
        return put(location, mime, size, data)
    }

    private fun put(location: String, mime: String, size: Long, data: () -> InputStream): DriveFile {
        val target = URL(location)
        if (target.protocol != "https" || !target.host.endsWith(".googleapis.com")) throw IOException("Unexpected upload address")
        val c = (target.openConnection() as HttpURLConnection).apply {
            requestMethod = "PUT"; doOutput = true
            setRequestProperty("Content-Type", mime)
            setFixedLengthStreamingMode(size)
            connectTimeout = 20_000; readTimeout = 120_000
        }
        data().use { inp -> c.outputStream.use { inp.copyTo(it) } }
        val o = c.readJson()
        return DriveFile(o["id"]!!.jsonPrimitive.content, o["name"]?.jsonPrimitive?.content.orEmpty(),
            o["modifiedTime"]?.jsonPrimitive?.content.orEmpty(), size, emptyMap())
    }

    fun createAppData(name: String, bytes: ByteArray, mime: String = "application/json"): DriveFile =
        create(name, mime, "appDataFolder", emptyMap(), bytes.size.toLong()) { bytes.inputStream() }

    fun updateBytes(id: String, bytes: ByteArray, mime: String = "application/json"): DriveFile =
        update(id, mime, bytes.size.toLong()) { bytes.inputStream() }

    fun trash(id: String) {
        val c = open("$api/files/${checkId(id)}", "PATCH", "application/json; charset=UTF-8")
        c.outputStream.use { it.write("{\"trashed\":true}".toByteArray()) }
        try { c.check() } catch (e: HttpError) { if (e.code != 404) throw e }
        c.disconnect()
    }

    companion object {
        /** Drive file ids are URL-safe tokens; anything else (from a tampered sync file) is refused. */
        fun validId(id: String) = id.length in 1..200 && id.all { it.isLetterOrDigit() && it.code < 128 || it == '-' || it == '_' }

        fun checkId(id: String): String { if (!validId(id)) throw IOException("Bad Drive file id"); return id }
    }
}
