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
import io.github.artcraftandroid.pdfcraft.core.defineSelection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class LookupResult(val text: String, val credit: String? = null)

class OfflineLookup(context: Context) {
    private val app = context.applicationContext

    suspend fun define(text: String): LookupResult? = withContext(Dispatchers.Default) {
        defineSelection(text)?.let { LookupResult(it.text, it.credit) }
    }

    suspend fun translate(text: String): LookupResult = withContext(Dispatchers.Main.immediate) {
        val result = withTimeoutOrNull(45_000) { requestTranslation(text) }
            ?: throw IOException("The offline translation timed out.")
        LookupResult(result)
    }

    private suspend fun requestTranslation(text: String): String {
        var registration: ServiceConnection? = null
        try {
            return suspendCancellableCoroutine { pending ->
                fun interrupted() {
                    if (pending.isActive) pending.resumeWithException(IOException("The offline translator stopped."))
                }

                val reply = Messenger(Handler(Looper.getMainLooper()) { message ->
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

                    override fun onServiceDisconnected(name: ComponentName) = interrupted()
                    override fun onBindingDied(name: ComponentName) = interrupted()
                    override fun onNullBinding(name: ComponentName) = interrupted()
                }
                registration = connection
                val intent = Intent(app, OfflineTranslationService::class.java)
                if (!app.bindService(intent, connection, Context.BIND_AUTO_CREATE or Context.BIND_NOT_PERCEPTIBLE)) interrupted()
            }
        } finally {
            registration?.let(app::unbindService)
        }
    }
}
