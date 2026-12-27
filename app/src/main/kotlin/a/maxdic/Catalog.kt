package a.maxdic

import android.content.Context
import org.json.JSONException
import org.json.JSONObject
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import javax.net.ssl.HttpsURLConnection

/** A dictionary that can be downloaded. */
internal class Offer(json: JSONObject) {
    val source: String = json.getString("source")
    val target: String = json.getString("target")
    val entries = json.getInt("entries")
    val built: String = json.getString("built")
    val file: String = json.getString("file").also { require(FILE.matches(it)) }
    val size = json.getLong("size")
    val sha256: String = json.getString("sha256")

    private companion object {
        val FILE = Regex("[a-z0-9.-]+")
    }
}

/** The only code in the app that uses the network. All calls block, so keep them off the main thread. */
internal object Catalog {

    /** Null if the list cannot be loaded. */
    fun load(): List<Offer>? = try {
        val text = connect("index.json").use { it.readBytes().decodeToString() }
        val list = JSONObject(text).getJSONArray("dictionaries")
        List(list.length()) { Offer(list.getJSONObject(it)) }
    } catch (_: IOException) {
        null
    } catch (_: JSONException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    /** Downloads, checks and installs. [progress] gets percents on the calling thread. */
    fun install(context: Context, offer: Offer, progress: (Int) -> Unit): Boolean = Dictionaries.install(context) { draft ->
        val digest = MessageDigest.getInstance("SHA-256")
        val source = DigestInputStream(Counter(connect(offer.file), offer.size, progress), digest)
        source.use { packed ->
            val unpacked = GZIPInputStream(packed)
            draft.outputStream().use { unpacked.copyTo(it) }
            // The checksum covers the whole file, so read whatever the unpacker left.
            while (packed.read() >= 0) Unit
        }
        if (digest.digest().toHexString() != offer.sha256) throw IOException("Wrong checksum")
    }

    private fun connect(file: String): InputStream {
        val connection = URI("$BASE$file").toURL().openConnection() as HttpsURLConnection
        connection.connectTimeout = TIMEOUT_MS
        connection.readTimeout = TIMEOUT_MS
        return connection.inputStream
    }

    /** Reports how much has been read. */
    private class Counter(input: InputStream, private val size: Long, private val progress: (Int) -> Unit) :
        FilterInputStream(input) {
        private var count = 0L
        private var shown = -1

        override fun read(): Int = super.read().also { if (it >= 0) add(1) }

        override fun read(bytes: ByteArray, offset: Int, length: Int): Int =
            super.read(bytes, offset, length).also { if (it > 0) add(it) }

        private fun add(read: Int) {
            count += read
            val percent = (count * 100 / size.coerceAtLeast(1)).toInt().coerceAtMost(100)
            if (percent != shown) progress(percent)
            shown = percent
        }
    }

    private const val BASE = "https://github.com/ageev/MaxDic/releases/download/dictionaries/"
    private const val TIMEOUT_MS = 20_000
}
