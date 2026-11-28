package io.github.artcraftandroid.pdfcraft.engine

import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** A native inference failure or a low-memory kill can end this service without closing the PDF. */
class OfflineTranslationService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val translator = lazy { OfflineTranslator(assets) }
    private var running: Job? = null
    private val inbox = Messenger(Handler(Looper.getMainLooper(), ::receive))

    override fun onBind(intent: Intent) = inbox.binder

    override fun onUnbind(intent: Intent): Boolean {
        running?.cancel()
        return false
    }

    override fun onDestroy() {
        scope.cancel()
        if (translator.isInitialized()) translator.value.close()
        super.onDestroy()
    }

    private fun receive(message: Message): Boolean {
        if (message.what != TRANSLATE) return false
        val reply = message.replyTo ?: return true
        val text = message.data.getString(TEXT) ?: return true
        running?.cancel()
        running = scope.launch {
            val response = try {
                val translated = translator.value.translate(text)
                Message.obtain(null, SUCCESS).apply { data = Bundle().apply { putString(TEXT, translated) } }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                Message.obtain(null, FAILURE)
            } catch (_: LinkageError) {
                Message.obtain(null, FAILURE)
            } catch (_: OutOfMemoryError) {
                Message.obtain(null, FAILURE)
            }
            try {
                reply.send(response)
            } catch (_: RemoteException) {
                // The reader has already dismissed this request.
            }
        }
        return true
    }

    companion object {
        private const val TRANSLATE = 1
        internal const val SUCCESS = 2
        private const val FAILURE = 3
        internal const val TEXT = "text"

        internal fun request(text: String, reply: Messenger): Message = Message.obtain(null, TRANSLATE).apply {
            replyTo = reply
            data = Bundle().apply { putString(TEXT, text) }
        }
    }
}
