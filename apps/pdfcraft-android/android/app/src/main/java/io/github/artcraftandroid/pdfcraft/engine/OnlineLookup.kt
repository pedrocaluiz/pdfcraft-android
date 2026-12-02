package io.github.artcraftandroid.pdfcraft.engine

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.text.Html
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.URI
import java.net.URLEncoder
import javax.net.ssl.HttpsURLConnection
import kotlin.coroutines.resume

/** Optional MyMemory lookup for one English segment, translated into Brazilian Portuguese. */
class OnlineLookup(context: Context) {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val recent = LruCache<String, LookupResult>(32)

    suspend fun translate(text: String): LookupResult? {
        if (!canSendOnline(text)) return null
        recent.get(text)?.let { return it }
        val network = connectivity?.activeNetwork ?: return null
        val capabilities = connectivity.getNetworkCapabilities(network) ?: return null
        if (!capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return null

        // Return to the caller by the deadline even if Android is still resolving DNS.
        val translated = withTimeoutOrNull(2_000) {
            suspendCancellableCoroutine { reply ->
                Dispatchers.IO.dispatch(reply.context, Runnable {
                    if (!reply.isActive) return@Runnable
                    val result = try {
                        fetch(text)
                    } catch (_: IOException) {
                        null
                    } catch (_: JSONException) {
                        null
                    }
                    if (reply.isActive) reply.resume(result)
                })
            }
        }
        return translated?.let { LookupResult(it, "MyMemory").also { result -> recent.put(text, result) } }
    }

    private fun fetch(text: String): String? {
        val query = URLEncoder.encode(text, Charsets.UTF_8.name())
        val url = URI.create("https://api.mymemory.translated.net/get?langpair=en%7Cpt-BR&q=$query").toURL()
        val request = url.openConnection() as HttpsURLConnection
        return try {
            request.connectTimeout = 1_800
            request.readTimeout = 1_800
            request.instanceFollowRedirects = false
            request.useCaches = false
            request.setRequestProperty("Accept", "application/json")
            if (request.responseCode != HttpsURLConnection.HTTP_OK) return null

            val payload = request.inputStream.use { stream ->
                val bytes = ByteArray(128 * 1024)
                var used = 0
                while (used < bytes.size) {
                    val read = stream.read(bytes, used, bytes.size - used)
                    if (read < 0) break
                    used += read
                }
                if (used == bytes.size) return null
                bytes.decodeToString(0, used)
            }
            val response = JSONObject(payload)
            if (response.optInt("responseStatus") != 200 || response.optBoolean("quotaFinished")) return null
            val raw = response.optJSONObject("responseData")?.optString("translatedText").orEmpty()
            Html.fromHtml(raw, Html.FROM_HTML_MODE_LEGACY).toString().trim().takeIf { it.isNotBlank() }
        } finally {
            request.disconnect()
        }
    }
}

private val paragraphBreak = Regex("[\\r\\n\\u2028][\\p{Z}\\t]*[\\r\\n\\u2028]|\\u2029")

/** MyMemory's GET takes one segment of at most 500 UTF-8 bytes. */
internal fun canSendOnline(text: String): Boolean =
    text.isNotBlank() && text.encodeToByteArray().size <= 500 &&
        !paragraphBreak.containsMatchIn(text.replace("\r\n", "\n"))
