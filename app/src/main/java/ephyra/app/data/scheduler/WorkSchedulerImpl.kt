package ephyra.app.data.scheduler

import android.content.Context
import androidx.core.net.toUri
import ephyra.app.data.backup.create.BackupCreateJob
import ephyra.app.data.backup.restore.BackupRestoreJob
import ephyra.app.data.library.LibraryUpdateJob
import ephyra.app.data.library.MetadataUpdateJob
import ephyra.app.data.work.ChapterPrefetchWorker
import ephyra.domain.backup.service.BackupScheduler
import ephyra.domain.backup.service.RestoreScheduler
import ephyra.domain.category.model.Category
import ephyra.domain.library.service.LibraryPreferences
import ephyra.domain.library.service.LibraryUpdateScheduler
import ephyra.domain.library.service.MetadataUpdateScheduler
import ephyra.domain.reader.service.ChapterPrefetchScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class WorkSchedulerImpl(
    private val context: Context,
    private val libraryPreferences: LibraryPreferences,
) :
    BackupScheduler,
    RestoreScheduler,
    LibraryUpdateScheduler,
    MetadataUpdateScheduler,
    ChapterPrefetchScheduler {

    // ── BackupScheduler ────────────────────────────────────────────────────
    override fun setupBackupTask(interval: Int) {
        BackupCreateJob.setupTask(context, interval)
    }

    override fun startBackupNow(uriString: String?, optionsArray: BooleanArray?) {
        BackupCreateJob.startNow(context, uriString?.toUri(), optionsArray)
    }

    override fun isBackupRunning(): Boolean {
        return BackupCreateJob.isManualJobRunning(context)
    }

    override fun getBackupFilename(): String {
        return BackupCreateJob.getFilename()
    }

    // ── RestoreScheduler ───────────────────────────────────────────────────
    override fun startRestoreNow(uriString: String, optionsArray: BooleanArray?) {
        BackupRestoreJob.start(context, uriString.toUri(), optionsArray)
    }

    override fun isRestoreRunning(): Boolean {
        return BackupRestoreJob.isRunning(context)
    }

    // ── LibraryUpdateScheduler ─────────────────────────────────────────────
    override fun setupLibraryUpdateTask() {
        CoroutineScope(Dispatchers.Default).launch {
            LibraryUpdateJob.setupTask(context, libraryPreferences)
        }
    }

    override fun startNow(category: Category?): Boolean {
        return LibraryUpdateJob.startNow(context, category)
    }

    // ── MetadataUpdateScheduler ────────────────────────────────────────────
    override fun startMetadataUpdateNow(): Boolean {
        return MetadataUpdateJob.startNow(context)
    }

    // ── ChapterPrefetchScheduler ───────────────────────────────────────────
    override fun scheduleAdjacent(
        sourceId: Long,
        chapterUrl: String,
        chapterName: String,
        chapterScanlator: String?,
        limit: Int,
    ) {
        ChapterPrefetchWorker.enqueue(context, sourceId, chapterUrl, chapterName, chapterScanlator, limit)
    }

    override fun cancel() {
        ChapterPrefetchWorker.cancel(context)
    }
}
