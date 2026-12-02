package io.github.artcraftandroid.pdfcraft.engine

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Messenger
import android.os.RemoteException
import android.util.LruCache
import io.github.artcraftandroid.pdfcraft.core.defineSelection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class LookupResult(val text: String, val credit: String? = null)

class OfflineLookup(context: Context) {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val translator = Mutex()
    private val recent = LruCache<String, LookupResult>(32)
    private var idleConnection: ServiceConnection? = null
    private val releaseIdle = Runnable { releaseIdleConnection() }

    suspend fun define(text: String): LookupResult? = withContext(Dispatchers.Default) {
        defineSelection(text)?.let { LookupResult(it.text, it.credit) }
    }

    suspend fun translate(text: String): LookupResult = withContext(Dispatchers.Main.immediate) {
        translator.withLock {
            recent.get(text)?.let { return@withLock it }
            val result = withTimeoutOrNull(45_000) { requestTranslation(text) }
                ?: throw IOException("The offline translation timed out.")
            LookupResult(result).also { recent.put(text, it) }
        }
    }

    private suspend fun requestTranslation(text: String): String {
        var registration: ServiceConnection? = null
        var completed = false
        try {
            val result = suspendCancellableCoroutine<String> { pending ->
                fun interrupted() {
                    if (pending.isActive) pending.resumeWithException(IOException("The offline translator stopped."))
                }

                val reply = Messenger(Handler(main.looper) { message ->
                    if (pending.isActive) {
                        val translated = message.data.getString(OfflineTranslationService.TEXT)
                        if (message.what == OfflineTranslationService.SUCCESS && !translated.isNullOrBlank()) {
                            pending.resume(translated)
                        } else {
                            interrupted()
                        }
                    }
                    true
                })
                val connection = object : ServiceConnection {
                    override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                        if (!pending.isActive) return
                        try {
                            Messenger(binder).send(OfflineTranslationService.request(text, reply))
                        } catch (_: RemoteException) {
                            interrupted()
                        }
                    }

                    private fun disconnected() {
                        if (idleConnection === this) releaseIdleConnection()
                        interrupted()
                    }

                    override fun onServiceDisconnected(name: ComponentName) = disconnected()
                    override fun onBindingDied(name: ComponentName) = disconnected()
                    override fun onNullBinding(name: ComponentName) = disconnected()
                }
                val intent = Intent(app, OfflineTranslationService::class.java)
                registration = connection
                if (!app.bindService(intent, connection, Context.BIND_AUTO_CREATE or Context.BIND_NOT_PERCEPTIBLE)) interrupted()
            }
            completed = true
            return result
        } finally {
            // Keep the model warm across lookups, including when the consultation sheet closes.
            // On cancellation or failure both bindings are released, so onUnbind stops inference.
            releaseIdleConnection()
            if (completed) {
                idleConnection = registration
                main.postDelayed(releaseIdle, 30_000)
            } else {
                registration?.let(app::unbindService)
            }
        }
    }

    private fun releaseIdleConnection() {
        main.removeCallbacks(releaseIdle)
        val connection = idleConnection
        idleConnection = null
        connection?.let(app::unbindService)
    }
}
