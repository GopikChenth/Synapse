package com.arcadelabs.synapse.service

import android.content.Context
import android.util.Log
import kotlinx.coroutines.*
import java.io.BufferedReader
import java.io.File
import java.io.IOException
import java.io.InputStreamReader
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

class EngineRunnable(
    private val context: Context,
    private val commandType: CommandType
) {
    enum class CommandType {
        SERVE,
        GENERATE,
        DEVICE_ID
    }

    private val stopped = AtomicBoolean(false)
    private val processRef = AtomicReference<Process?>()
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    fun start(onExit: (exitCode: Int) -> Unit) {
        scope.launch {
            val binary = File(context.applicationInfo.nativeLibraryDir, "libsynapse.so").let {
                if (it.exists()) it else File(context.applicationInfo.nativeLibraryDir, "libsyncthingnative.so")
            }
            if (!binary.exists()) {
                Log.e(TAG, "Synapse core binary missing at ${binary.absolutePath}")
                onExit(-1)
                return@launch
            }

            val isSynapseCore = binary.name.contains("libsynapse")
            val command = if (isSynapseCore) {
                when (commandType) {
                    CommandType.SERVE -> listOf(
                        binary.absolutePath,
                        "-H", context.filesDir.absolutePath,
                        "-p", "8384",
                        "--token", "synapse-managed-api-key-2025",
                        "--device-name", android.os.Build.MODEL,
                        "run"
                    )
                    CommandType.GENERATE -> listOf(binary.absolutePath, "--version")
                    CommandType.DEVICE_ID -> listOf(binary.absolutePath, "status")
                }
            } else {
                when (commandType) {
                    CommandType.SERVE -> listOf(binary.absolutePath, "serve", "--no-browser", "--no-restart")
                    CommandType.GENERATE -> listOf(binary.absolutePath, "generate")
                    CommandType.DEVICE_ID -> listOf(binary.absolutePath, "device-id")
                }
            }

            val pb = ProcessBuilder(command)
            val env = pb.environment()
            env["HOME"] = context.filesDir.absolutePath
            env["STHOMEDIR"] = context.filesDir.absolutePath
            env["SYNAPSE_HOME"] = context.filesDir.absolutePath
            env["SYNAPSE_TOKEN"] = "synapse-managed-api-key-2025"
            env["STMONITORED"] = "1"
            env["STNOUPGRADE"] = "1"
            env["SQLITE_TMPDIR"] = context.cacheDir.absolutePath

            try {
                Log.i(TAG, "Launching Synapse daemon...")
                val process = pb.start()
                processRef.set(process)
                if (stopped.get()) {
                    stopProcess()
                    return@launch
                }

                // Read output streams asynchronously using Coroutines
                launch {
                    try {
                        val reader = BufferedReader(InputStreamReader(process.inputStream))
                        var line: String?
                        while (reader.readLine().also { line = it } != null) {
                            Log.d(TAG_NATIVE, line ?: "")
                        }
                    } catch (e: IOException) {
                        Log.e(TAG, "Error reading stdout", e)
                    }
                }

                launch {
                    try {
                        val reader = BufferedReader(InputStreamReader(process.errorStream))
                        var line: String?
                        while (reader.readLine().also { line = it } != null) {
                            Log.e(TAG_NATIVE, line ?: "")
                        }
                    } catch (e: IOException) {
                        Log.e(TAG, "Error reading stderr", e)
                    }
                }

                val exitCode = process.waitFor()
                Log.i(TAG, "Synapse process exited with code $exitCode")
                processRef.set(null)
                onExit(exitCode)

            } catch (e: Exception) {
                Log.e(TAG, "Failed to execute Synapse", e)
                onExit(-2)
            }
        }
    }

    fun stop() {
        stopped.set(true)
        stopProcess()
        scope.cancel()
    }

    private fun stopProcess() {
        val process = processRef.getAndSet(null) ?: return
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            process.destroyForcibly()
        } else {
            process.destroy()
        }
    }

    companion object {
        private const val TAG = "EngineRunnable"
        private const val TAG_NATIVE = "EngineDaemon"
    }
}
