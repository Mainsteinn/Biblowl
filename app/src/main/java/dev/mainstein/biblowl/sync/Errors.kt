package dev.mainstein.biblowl.sync

import com.google.android.gms.common.api.ApiException
import dev.mainstein.biblowl.S
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/** Turns a sign-in or sync failure into a sentence for people, never a stack trace or a server's reply. */
object Errors {
    // CommonStatusCodes and ConnectionResult: Google Play services missing, too old, turned off, broken or not connected.
    private val noPlayServices = setOf(1, 2, 3, 9, 17)

    fun explain(e: Throwable): String = when {
        e is ApiException && e.statusCode in noPlayServices -> S.needsPlayServices
        e is ApiException && e.statusCode == 7 -> S.offline
        e is ApiException && e.statusCode == 16 -> S.signInCancelled
        e is DriveAuth.NeedsSignIn -> S.signInExpired
        e is Drive.HttpError && e.code == 401 -> S.signInExpired
        e is Drive.HttpError && (e.code == 403 || e.code == 429 || e.code >= 500) -> S.driveBusy
        e is UnknownHostException || e is ConnectException || e is SocketTimeoutException || e is SSLException -> S.offline
        e is IOException && e.cause != null -> explain(e.cause!!)
        else -> S.somethingWentWrong
    }

    /** Why a book could not be added. Converter messages are for developers, so only their kind is shown. */
    fun explainImport(e: Throwable): String = when {
        e is dev.mainstein.biblowl.convert.Mobi.DrmException -> S.drmProtected
        e is dev.mainstein.biblowl.data.Importer.Unsupported -> S.unsupportedFile
        e is OutOfMemoryError || e.message?.contains("too large", ignoreCase = true) == true -> S.fileTooLarge
        e is UnknownHostException || e is ConnectException || e is SocketTimeoutException || e is SSLException -> S.offline
        else -> S.fileDamaged
    }
}
