package com.echo.assistant.voice

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream
import javax.inject.Inject
import javax.inject.Singleton

sealed interface WakeWordModelState {
    data object NotDownloaded : WakeWordModelState
    data class Downloading(
        val progressPercent: Int,
        val downloadedMb: Float,
        val totalMb: Float
    ) : WakeWordModelState
    data object Extracting : WakeWordModelState
    data class Ready(val sizeMb: Float) : WakeWordModelState
    data class Error(val message: String) : WakeWordModelState
}

/**
 * Downloads, validates, extracts, and manages the official offline Vosk English
 * wake-word model (~40 MB, Apache 2.0) directly on-device inside app storage.
 */
@Singleton
class WakeWordModelManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var downloadJob: Job? = null

    val modelDir: File
        get() = File(context.filesDir, MODEL_DIR_NAME)

    private val _modelState = MutableStateFlow<WakeWordModelState>(resolveCurrentState())
    val modelState: StateFlow<WakeWordModelState> = _modelState.asStateFlow()

    fun isModelReady(): Boolean = isInstalledIn(context.filesDir)

    fun refreshState() {
        if (downloadJob?.isActive == true) return
        _modelState.value = resolveCurrentState()
    }

    fun startDownload(onReady: (() -> Unit)? = null) {
        if (downloadJob?.isActive == true) return

        val zipFile = File(context.cacheDir, TEMP_ZIP_NAME)
        val tempDir = File(context.filesDir, "$MODEL_DIR_NAME.tmp")

        downloadJob = scope.launch {
            _modelState.value = WakeWordModelState.Downloading(
                progressPercent = 0,
                downloadedMb = 0f,
                totalMb = EXPECTED_APPROX_BYTES / BYTES_PER_MB
            )

            try {
                cleanFileOrDir(zipFile)
                cleanFileOrDir(tempDir)

                // 1. Download zip archive with redirect handling
                val connection = openConnectionWithRedirects(MODEL_URL, MAX_REDIRECTS)
                try {
                    val responseCode = connection.responseCode
                    if (responseCode !in 200..299) {
                        throw IllegalStateException("Server returned HTTP $responseCode.")
                    }

                    val reportedTotal = connection.contentLengthLong
                    val totalBytes: Long = if (reportedTotal > 0L) reportedTotal else EXPECTED_APPROX_BYTES
                    val totalMb = totalBytes / BYTES_PER_MB

                    var downloadedBytes = 0L
                    var lastPercent = -1
                    var lastUpdateAt = 0L
                    val buffer = ByteArray(16 * 1024)

                    BufferedInputStream(connection.inputStream).use { input ->
                        BufferedOutputStream(FileOutputStream(zipFile)).use { output ->
                            while (true) {
                                ensureActive()
                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                                downloadedBytes += read

                                val now = System.currentTimeMillis()
                                val rawPercent = ((downloadedBytes * 100L) / totalBytes).toInt()
                                val clampedPercent = rawPercent.coerceIn(0, 99)
                                if (clampedPercent != lastPercent && (now - lastUpdateAt >= 120L || clampedPercent >= 99)) {
                                    lastPercent = clampedPercent
                                    lastUpdateAt = now
                                    _modelState.value = WakeWordModelState.Downloading(
                                        progressPercent = clampedPercent,
                                        downloadedMb = downloadedBytes / BYTES_PER_MB,
                                        totalMb = totalMb
                                    )
                                }
                            }
                            output.flush()
                        }
                    }
                } finally {
                    connection.disconnect()
                }

                // 2. Extract zip safely into temp folder, stripping top-level archive folder
                ensureActive()
                _modelState.value = WakeWordModelState.Extracting
                if (!tempDir.mkdirs() && !tempDir.isDirectory) {
                    throw IllegalStateException("Could not create temporary model directory.")
                }
                val tempRootCanonical = tempDir.canonicalPath

                ZipInputStream(BufferedInputStream(FileInputStream(zipFile))).use { zis ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        ensureActive()
                        val entry = zis.nextEntry ?: break
                        val rawName = entry.name.replace('\\', '/')
                        val slashIndex = rawName.indexOf('/')
                        val relativePath = if (slashIndex >= 0) rawName.substring(slashIndex + 1) else rawName
                        if (relativePath.isBlank()) {
                            zis.closeEntry()
                            continue
                        }

                        val outFile = File(tempDir, relativePath)
                        val outCanonical = outFile.canonicalPath
                        if (!outCanonical.startsWith(tempRootCanonical + File.separator)) {
                            zis.closeEntry()
                            throw SecurityException("Blocked unsafe path in model archive.")
                        }

                        if (entry.isDirectory) {
                            outFile.mkdirs()
                        } else {
                            outFile.parentFile?.mkdirs()
                            BufferedOutputStream(FileOutputStream(outFile)).use { fos ->
                                while (true) {
                                    ensureActive()
                                    val count = zis.read(buffer)
                                    if (count == -1) break
                                    fos.write(buffer, 0, count)
                                }
                                fos.flush()
                            }
                        }
                        zis.closeEntry()
                    }
                }

                // 3. Validate extracted model contents before replacing live folder
                if (!isValidModelDir(tempDir)) {
                    throw IllegalStateException("Downloaded model is incomplete. Please retry.")
                }

                val liveDir = modelDir
                cleanFileOrDir(liveDir)
                val moved = tempDir.renameTo(liveDir)
                if (!moved) {
                    tempDir.copyRecursively(liveDir, overwrite = true)
                    cleanFileOrDir(tempDir)
                }
                cleanFileOrDir(zipFile)

                val sizeMb = folderSizeBytes(liveDir) / BYTES_PER_MB
                _modelState.value = WakeWordModelState.Ready(sizeMb)

                if (onReady != null) {
                    withContext(Dispatchers.Main) {
                        onReady()
                    }
                }
            } catch (cancelled: CancellationException) {
                cleanFileOrDir(zipFile)
                cleanFileOrDir(tempDir)
                _modelState.value = resolveCurrentState()
                throw cancelled
            } catch (err: Throwable) {
                cleanFileOrDir(zipFile)
                cleanFileOrDir(tempDir)
                val reason = err.localizedMessage?.takeIf { it.isNotBlank() }
                    ?: "Check your internet connection and free storage."
                _modelState.value = WakeWordModelState.Error("Download failed: $reason")
            }
        }
    }

    fun cancelDownload() {
        val job = downloadJob
        downloadJob = null
        job?.cancel()
        cleanFileOrDir(File(context.cacheDir, TEMP_ZIP_NAME))
        cleanFileOrDir(File(context.filesDir, "$MODEL_DIR_NAME.tmp"))
        _modelState.value = resolveCurrentState()
    }

    fun deleteModel() {
        cancelDownload()
        cleanFileOrDir(modelDir)
        _modelState.value = WakeWordModelState.NotDownloaded
    }

    private fun resolveCurrentState(): WakeWordModelState {
        val dir = modelDir
        return if (isValidModelDir(dir)) {
            WakeWordModelState.Ready(folderSizeBytes(dir) / BYTES_PER_MB)
        } else {
            WakeWordModelState.NotDownloaded
        }
    }

    private fun openConnectionWithRedirects(startUrl: String, maxRedirects: Int): HttpURLConnection {
        var currentUrl = startUrl
        var redirects = 0
        while (redirects <= maxRedirects) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 15_000
                readTimeout = 30_000
                requestMethod = "GET"
                setRequestProperty("User-Agent", "EchoAssistant-Android")
            }
            conn.connect()
            val code = conn.responseCode
            val isRedirect = code == HttpURLConnection.HTTP_MOVED_PERM ||
                code == HttpURLConnection.HTTP_MOVED_TEMP ||
                code == HttpURLConnection.HTTP_SEE_OTHER ||
                code == 307 ||
                code == 308
            if (!isRedirect) {
                return conn
            }
            val location = conn.getHeaderField("Location")
            conn.disconnect()
            if (location.isNullOrBlank()) {
                throw IllegalStateException("Redirect missing target URL.")
            }
            currentUrl = URL(URL(currentUrl), location).toString()
            redirects++
        }
        throw IllegalStateException("Too many redirects while downloading wake model.")
    }

    private fun cleanFileOrDir(target: File) {
        runCatching {
            if (target.isDirectory) {
                target.deleteRecursively()
            } else if (target.exists()) {
                target.delete()
            }
        }
    }

    private fun folderSizeBytes(dir: File): Long {
        if (!dir.exists()) return 0L
        if (dir.isFile) return dir.length()
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    companion object {
        const val MODEL_DIR_NAME = "vosk-model-small-en-us"
        const val MODEL_URL = "https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip"
        private const val TEMP_ZIP_NAME = "vosk_model_download.zip"
        private const val MAX_REDIRECTS = 5
        private const val EXPECTED_APPROX_BYTES = 41_205_931L
        private const val BYTES_PER_MB = 1024f * 1024f

        fun isInstalledIn(filesDir: File): Boolean = isValidModelDir(File(filesDir, MODEL_DIR_NAME))

        private fun isValidModelDir(dir: File): Boolean {
            if (!dir.isDirectory) return false
            val amDir = File(dir, "am")
            val confDir = File(dir, "conf")
            val hasAm = amDir.isDirectory && (amDir.list()?.isNotEmpty() == true)
            val hasConf = confDir.isDirectory && (confDir.list()?.isNotEmpty() == true)
            return hasAm && hasConf
        }
    }
}
