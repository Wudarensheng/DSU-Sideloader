package vegabobo.dsusideloader.service

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import vegabobo.dsusideloader.IPrivilegedService

object PrivilegedProvider {

    private val tag = "PrivilegedProvider"
    private val defaultTimeoutMs = 20000

    var connection = Connection()

    /**
     * Runs [onConnected] over the privileged interface.
     *
     * Insurance layers (previously any of these crashed the app):
     * - if the service interface never becomes available, [onFail] is invoked;
     * - if the binder dies between checks, [onFail] is invoked instead of
     *   dereferencing a null service;
     * - any exception raised inside a privileged call (dead binder, denied
     *   permission, missing system service) is caught and reported through
     *   [onFail] instead of killing the coroutine/app;
     * - [onFinished] always runs at the end (success or failure), on the
     *   same background scope, for follow-up work like permission checks.
     */
    fun run(
        onFail: () -> Unit = {},
        onFinished: () -> Unit = {},
        onConnected: suspend IPrivilegedService.() -> Unit,
    ) {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val service = awaitService()
                if (service == null) {
                    Log.e(tag, "Service unavailable.")
                    onFail()
                    return@launch
                }
                Log.d(tag, "IPrivilegedService available, uid: ${service.uid}")
                onConnected(service)
            } catch (e: Throwable) {
                Log.e(tag, "Privileged service call failed: ${e.stackTraceToString()}")
                onFail()
            } finally {
                runCatching(onFinished).onFailure {
                    Log.w(tag, "onFinished callback failed: ${it.message}")
                }
            }
        }
    }

    private suspend fun awaitService(timeoutMs: Int = defaultTimeoutMs): IPrivilegedService? {
        var timeout = 0
        while (!isConnected()) {
            timeout += 1000
            if (timeout > timeoutMs) {
                return null
            }
            Log.d(tag, "Service unavailable, checking again in 1s.. [${timeout / 1000}s/${timeoutMs / 1000}s]")
            delay(1000)
        }
        return this.connection.SERVICE
    }

    // Blocking, only for background threads; prefer run(onFail, onConnected)
    fun getService(): IPrivilegedService {
        val service = connection.SERVICE
        if (service != null) {
            return service
        }
        var timeout = 0
        while (!isConnected()) {
            timeout += 1000
            if (timeout > defaultTimeoutMs) {
                throw Exception("Service unavailable.")
            }
            Thread.sleep(1000)
        }
        return this.connection.SERVICE ?: throw Exception("Service unavailable.")
    }

    // Blocking
    fun isRoot(): Boolean {
        return this.getService().uid == 0
    }

    fun isConnected(): Boolean {
        return this.connection.SERVICE != null
    }
}
