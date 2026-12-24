package com.litebrowser.ar.translate

import android.util.LruCache
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Offline on-device English -> Arabic translator powered by Google ML Kit.
 * - Uses zero ongoing mobile data once the ~30MB model is downloaded.
 * - Mutex ensures downloadModelIfNeeded() only runs once concurrently.
 * - LRU cache of 500 cues makes repeated subtitles instantaneous.
 */
class OfflineTranslator {

    private val options = TranslatorOptions.Builder()
        .setSourceLanguage(TranslateLanguage.ENGLISH)
        .setTargetLanguage(TranslateLanguage.ARABIC)
        .build()

    private val translator: Translator = Translation.getClient(options)
    private val modelManager: RemoteModelManager = RemoteModelManager.getInstance()
    private val arabicModel = TranslateRemoteModel.Builder(TranslateLanguage.ARABIC).build()
    private val downloadMutex = Mutex()
    private val cache = LruCache<String, String>(500)

    @Volatile
    private var modelReady = false

    suspend fun isModelReady(): Boolean = suspendCancellableCoroutine { cont ->
        if (modelReady) {
            cont.resume(true)
            return@suspendCancellableCoroutine
        }
        modelManager.isModelDownloaded(arabicModel)
            .addOnSuccessListener { ready ->
                modelReady = ready
                cont.resume(ready)
            }
            .addOnFailureListener {
                cont.resume(false)
            }
    }

    suspend fun ensureModelDownloaded(): Result<Unit> = downloadMutex.withLock {
        if (modelReady) return@withLock Result.success(Unit)
        runCatching {
            val conditions = DownloadConditions.Builder().build()
            suspendCancellableCoroutine<Unit> { cont ->
                translator.downloadModelIfNeeded(conditions)
                    .addOnSuccessListener {
                        modelReady = true
                        cont.resume(Unit)
                    }
                    .addOnFailureListener { e ->
                        cont.resumeWithException(e)
                    }
            }
        }
    }

    suspend fun translate(cleanEnglish: String): Result<String> {
        cache.get(cleanEnglish)?.let { return Result.success(it) }

        if (!modelReady) {
            val dl = ensureModelDownloaded()
            if (dl.isFailure) {
                return Result.failure(dl.exceptionOrNull() ?: IllegalStateException("Model download failed"))
            }
        }

        return runCatching {
            val translated = suspendCancellableCoroutine<String> { cont ->
                translator.translate(cleanEnglish)
                    .addOnSuccessListener { res -> cont.resume(res) }
                    .addOnFailureListener { e -> cont.resumeWithException(e) }
            }
            if (translated.isNotBlank()) {
                cache.put(cleanEnglish, translated)
            }
            translated
        }
    }

    fun close() {
        translator.close()
    }
}
