package io.github.artcraftandroid.pdfcraft.engine

import android.content.res.AssetManager
import io.github.artcraftandroid.pdfcraft.core.LookupTokenizer
import io.github.artcraftandroid.pdfcraft.core.defineSelection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.util.concurrent.Executors

data class LookupResult(val text: String, val credit: String? = null)

/** One lazily loaded translator per reader. Serial execution keeps memory and cancellation bounded. */
class OfflineLookup(private val assets: AssetManager) : AutoCloseable {
    private val worker = Executors.newSingleThreadExecutor { task -> Thread(task, "PdfCraft translation") }
    private val dispatcher = worker.asCoroutineDispatcher()

    // Owned by the translation worker.
    private var loaded: Model? = null

    suspend fun define(text: String): LookupResult? = withContext(Dispatchers.Default) {
        defineSelection(text)?.let { LookupResult(it.text, it.credit) }
    }

    suspend fun translate(text: String): LookupResult = withContext(dispatcher) {
        val model = loaded ?: load().also { loaded = it }
        val tokenizer = model.tokenizer
        val runContext = coroutineContext
        val result = tokenizer.encode(text).joinToString(" ") { chunk ->
            runContext.ensureActive()
            val tokens = model.runtime.translate(chunk.toIntArray(), tokenizer.decoderStart(), tokenizer.eos()) {
                !runContext.isActive
            }
            tokenizer.decode(tokens.toList()).trim()
        }
        runContext.ensureActive()
        if (result.isBlank()) throw IOException("The translation model returned no text.")
        LookupResult(result.trim())
    }

    override fun close() {
        worker.execute {
            val model = loaded ?: return@execute
            try {
                model.runtime.close()
            } catch (_: ai.onnxruntime.OrtException) {
                // Closing the reader also discards the inference sessions.
            } finally {
                model.tokenizer.destroy()
                loaded = null
            }
        }
        dispatcher.close()
    }

    private fun load(): Model {
        val tokenizer = LookupTokenizer(
            read("source.spm"), read("target.spm"),
            read("vocab.json").decodeToString(), read("config.json").decodeToString(),
        )
        try {
            return Model(tokenizer, LocalTranslation(::map))
        } catch (failure: Throwable) {
            tokenizer.destroy()
            throw failure
        }
    }

    private fun read(name: String): ByteArray = assets.open("translation/$name").use { it.readBytes() }

    private fun map(name: String): ByteBuffer {
        val asset = assets.openFd("translation/$name")
        return asset.createInputStream().use { input ->
            input.channel.map(FileChannel.MapMode.READ_ONLY, asset.startOffset, asset.length)
        }
    }

    private data class Model(val tokenizer: LookupTokenizer, val runtime: LocalTranslation)
}
