package com.itantra.offline.stt

import android.content.Context
import com.itantra.offline.model.Language
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.vosk.Model
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

/**
 * Downloads Vosk models on first launch to internal storage.
 * After download, works fully offline.
 */
object VoskModelManager {

    // Small models (~40-50 MB each) from the official Vosk CDN
    private val modelUrls = mapOf(
        Language.ENGLISH to "https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip",
        Language.HINDI to "https://alphacephei.com/vosk/models/vosk-model-small-hi-0.22.zip",
        Language.MALAYALAM to "https://alphacephei.com/vosk/models/vosk-model-ml-IN-ANN-0.1.zip"
    )

    private val modelDirNames = mapOf(
        Language.ENGLISH to "vosk-model-small-en-us-0.15",
        Language.HINDI to "vosk-model-small-hi-0.22",
        Language.MALAYALAM to "vosk-model-ml-IN-ANN-0.1"
    )

    // Cache of loaded Model instances to avoid reloading from disk
    private val loadedModels = mutableMapOf<Language, Model>()

    fun isModelDownloaded(context: Context, language: Language): Boolean {
        val dirName = modelDirNames[language] ?: return false
        val modelDir = File(context.filesDir, "vosk_models/$dirName")
        return modelDir.exists() && modelDir.list()?.isNotEmpty() == true
    }

    /**
     * Returns a ready-to-use Vosk Model for the given language.
     * Downloads + unzips on first call for that language.
     * Subsequent calls return the cached in-memory model.
     *
     * @param onProgress called with (bytesDownloaded, totalBytes) during download
     */
    suspend fun getModel(
        context: Context,
        language: Language,
        onProgress: ((Long, Long) -> Unit)? = null
    ): Model? = withContext(Dispatchers.IO) {
        // Return cached model if already loaded
        loadedModels[language]?.let { return@withContext it }

        val dirName = modelDirNames[language] ?: return@withContext null
        val modelDir = File(context.filesDir, "vosk_models/$dirName")

        if (!isModelDownloaded(context, language)) {
            val url = modelUrls[language] ?: return@withContext null
            try {
                downloadAndUnzip(url, File(context.filesDir, "vosk_models"), onProgress)
            } catch (e: Exception) {
                e.printStackTrace()
                return@withContext null
            }
        }

        return@withContext try {
            val model = Model(modelDir.absolutePath)
            loadedModels[language] = model
            model
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    fun releaseModel(language: Language) {
        loadedModels.remove(language)?.close()
    }

    fun releaseAll() {
        loadedModels.values.forEach { it.close() }
        loadedModels.clear()
    }

    private fun downloadAndUnzip(
        urlStr: String,
        destParentDir: File,
        onProgress: ((Long, Long) -> Unit)?
    ) {
        destParentDir.mkdirs()

        val url = URL(urlStr)
        val connection = url.openConnection() as HttpURLConnection
        connection.connect()
        val totalBytes = connection.contentLengthLong

        var downloaded = 0L
        ZipInputStream(connection.inputStream.buffered()).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                val outFile = File(destParentDir, entry.name)
                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    outFile.parentFile?.mkdirs()
                    outFile.outputStream().use { out ->
                        val buffer = ByteArray(8192)
                        var len: Int
                        while (zis.read(buffer).also { len = it } != -1) {
                            out.write(buffer, 0, len)
                            downloaded += len
                            onProgress?.invoke(downloaded, totalBytes)
                        }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        connection.disconnect()
    }
}
