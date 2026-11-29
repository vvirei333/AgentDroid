package app.agentdroid.plugin

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.RemoteException
import app.agentdroid.core.log.AppLog
import app.agentdroid.core.model.ToolResult
import app.agentdroid.plugin.api.IPluginToolService
import app.agentdroid.plugin.api.PluginProtocol
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Executes one plugin tool call over a short-lived bound service.
 *
 * One bind per call is intentional for v1: it keeps no plugin process alive
 * between calls, makes revocation immediate, and avoids sharing a binder across
 * concurrent agent turns. The cost is one service bind per tool call.
 */
class PluginClient(private val context: Context) {

    suspend fun execute(
        plugin: LoadedPlugin,
        toolName: String,
        argumentsJson: String,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    ): ToolResult {
        if (argumentsJson.length > PluginProtocol.MAX_ARGUMENTS_CHARS) {
            return ToolResult("plugin arguments are too large", isError = true)
        }
        return try {
            withTimeout(timeoutMs) {
                val bound = bind(plugin.packageName)
                try {
                    PluginResultCodec.decode(call(bound.service, toolName, argumentsJson))
                } finally {
                    unbind(bound)
                }
            }
        } catch (e: TimeoutCancellationException) {
            AppLog.w("PluginClient", "plugin ${plugin.packageName} timed out on $toolName")
            ToolResult("plugin timed out", isError = true)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: RemoteException) {
            AppLog.w("PluginClient", "plugin ${plugin.packageName} died during $toolName")
            ToolResult("plugin process died", isError = true)
        } catch (e: SecurityException) {
            AppLog.w("PluginClient", "plugin ${plugin.packageName} denied the bind")
            ToolResult("plugin refused the connection", isError = true)
        } catch (e: Exception) {
            AppLog.w("PluginClient", "plugin ${plugin.packageName} failed on $toolName: ${e.javaClass.simpleName}")
            ToolResult("plugin execution failed", isError = true)
        }
    }

    private suspend fun bind(packageName: String): BoundPlugin =
        withContext(Dispatchers.Main.immediate) {
            suspendCancellableCoroutine { cont ->
                val connection = object : ServiceConnection {
                    override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                        val service = IPluginToolService.Stub.asInterface(binder)
                        if (service == null || name?.packageName != packageName) {
                            runCatching { context.unbindService(this) }
                            if (cont.isActive) {
                                cont.resumeWithException(IllegalStateException("plugin service is unavailable"))
                            }
                            return
                        }
                        if (cont.isActive) {
                            cont.resume(BoundPlugin(service, this))
                        } else {
                            runCatching { context.unbindService(this) }
                        }
                    }

                    override fun onServiceDisconnected(name: ComponentName?) = Unit
                }
                val intent = Intent(PluginProtocol.ACTION_BIND).setPackage(packageName)
                val bound = try {
                    context.bindService(intent, connection, Context.BIND_AUTO_CREATE)
                } catch (e: SecurityException) {
                    cont.resumeWithException(e)
                    return@suspendCancellableCoroutine
                }
                if (!bound) {
                    cont.resumeWithException(IllegalStateException("plugin service is unavailable"))
                    return@suspendCancellableCoroutine
                }
                cont.invokeOnCancellation {
                    runCatching { context.unbindService(connection) }
                }
            }
        }

    /**
     * A Binder call is blocking and cannot be cancelled. Run it on a short-lived
     * daemon thread so [withTimeout] can still return at the deadline; the
     * thread is interrupted but the kernel syscall may finish on its own.
     */
    private suspend fun call(
        service: IPluginToolService,
        toolName: String,
        argumentsJson: String,
    ): String = suspendCancellableCoroutine { cont ->
        val worker = Thread({
            try {
                val raw = service.execute("call-${System.nanoTime()}", toolName, argumentsJson)
                if (cont.isActive) cont.resume(raw ?: "")
            } catch (e: Throwable) {
                if (cont.isActive) cont.resumeWithException(e)
            }
        }, "agentdroid-plugin-call").apply {
            isDaemon = true
            start()
        }
        cont.invokeOnCancellation { worker.interrupt() }
    }

    private fun unbind(bound: BoundPlugin) {
        runCatching { context.unbindService(bound.connection) }
    }

    private class BoundPlugin(
        val service: IPluginToolService,
        val connection: ServiceConnection,
    )

    companion object {
        const val DEFAULT_TIMEOUT_MS = 30_000L
    }
}
