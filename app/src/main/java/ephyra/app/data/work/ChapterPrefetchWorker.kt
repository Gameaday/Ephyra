package ephyra.app.data.work

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkerParameters
import ephyra.core.common.util.lang.withIOContext
import ephyra.core.common.util.system.logcat
import ephyra.core.common.util.system.workManager
import ephyra.domain.chapter.model.Chapter
import ephyra.domain.chapter.service.ChapterCache
import ephyra.domain.source.service.SourceManager
import ephyra.presentation.core.util.system.asHttpSource
import ephyra.source.bridge.toSChapter
import kotlinx.coroutines.CancellationException
import logcat.LogPriority

/**
 * Durable, constraint-gated warm of an adjacent chapter's first page images.
 *
 * The reader's speculative prefetch used to run as in-process coroutines, which Doze
 * interrupts — the reason the app requested `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`. This worker
 * moves that speculative network warm onto WorkManager constraints (connected + battery-not-low),
 * so it runs when the device is available instead of keeping the CPU awake to finish an in-flight
 * fetch. That retires the battery-optimization exemption (SEC-003 / `ManifestPrivilegeTest`).
 *
 * It only warms the shared chapter disk cache ([ChapterCache]); it never touches a live reader
 * session's `PageResource`, so it is safe to run detached and is cancelled when the reader closes.
 */
class ChapterPrefetchWorker(
    appContext: Context,
    workerParams: WorkerParameters,
    private val sourceManager: SourceManager,
    private val chapterCache: ChapterCache,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        if (isStopped) return Result.success()
        val sourceId = inputData.getLong(KEY_SOURCE_ID, -1L)
        val chapterUrl = inputData.getString(KEY_CHAPTER_URL)?.takeIf { it.isNotEmpty() }
            ?: return Result.success()
        val limit = inputData.getInt(KEY_LIMIT, 0)
        if (sourceId <= 0L || limit <= 0) return Result.success()

        val source = sourceManager.getOrStub(sourceId).asHttpSource()
        if (source == null) {
            logcat(LogPriority.WARN) { "ChapterPrefetch: source $sourceId is not online; skipping" }
            return Result.success()
        }

        val pages = try {
            withIOContext {
                source.getPageList(
                    Chapter.create().copy(
                        url = chapterUrl,
                        name = inputData.getString(KEY_CHAPTER_NAME) ?: chapterUrl,
                        scanlator = inputData.getString(KEY_CHAPTER_SCANLATOR),
                    ).toSChapter(),
                ).take(limit)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.WARN, e) { "ChapterPrefetch: could not fetch page list; will retry" }
            return Result.retry()
        }

        withIOContext {
            for (page in pages) {
                if (isStopped) return@withIOContext
                val imageUrl = page.imageUrl
                if (imageUrl.isNullOrEmpty()) continue
                if (chapterCache.isImageInCache(imageUrl)) continue
                try {
                    chapterCache.fetchAndCacheImage(imageUrl) { source.getImage(page) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logcat(LogPriority.WARN, e) { "ChapterPrefetch: failed to warm a page; continuing" }
                }
            }
        }
        return Result.success()
    }

    companion object {
        const val TAG = "ChapterPrefetch"
        private const val KEY_SOURCE_ID = "sourceId"
        private const val KEY_CHAPTER_URL = "chapterUrl"
        private const val KEY_CHAPTER_NAME = "chapterName"
        private const val KEY_CHAPTER_SCANLATOR = "chapterScanlator"
        private const val KEY_LIMIT = "limit"

        /** Constraints every prefetch runs under: online, and not on a low battery. */
        internal fun buildConstraints(): Constraints =
            Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .setRequiresBatteryNotLow(true)
                .build()

        /** Builds the one-shot request (exposed for the constraints/input test). */
        internal fun buildRequest(
            sourceId: Long,
            chapterUrl: String,
            chapterName: String,
            chapterScanlator: String?,
            limit: Int,
        ): OneTimeWorkRequest {
            val data = Data.Builder()
                .putLong(KEY_SOURCE_ID, sourceId)
                .putString(KEY_CHAPTER_URL, chapterUrl)
                .putString(KEY_CHAPTER_NAME, chapterName)
                .putString(KEY_CHAPTER_SCANLATOR, chapterScanlator ?: "")
                .putInt(KEY_LIMIT, limit)
                .build()
            return OneTimeWorkRequestBuilder<ChapterPrefetchWorker>()
                .setConstraints(buildConstraints())
                .addTag(TAG)
                .setInputData(data)
                .build()
        }

        /**
         * Enqueues a one-shot warm of the first [limit] pages of a chapter. Replaces any
         * in-flight prefetch so only the most recently adjacent chapter is warmed.
         */
        fun enqueue(
            context: Context,
            sourceId: Long,
            chapterUrl: String,
            chapterName: String,
            chapterScanlator: String?,
            limit: Int,
        ) {
            if (sourceId <= 0L || chapterUrl.isEmpty() || limit <= 0) return
            context.workManager.enqueueUniqueWork(
                TAG,
                ExistingWorkPolicy.REPLACE,
                buildRequest(sourceId, chapterUrl, chapterName, chapterScanlator, limit),
            )
        }

        /** Cancels any in-flight prefetch (called when the reader closes). */
        fun cancel(context: Context) {
            context.workManager.cancelUniqueWork(TAG)
        }
    }
}
