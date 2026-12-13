package ephyra.domain.reader.service

/**
 * Schedules the durable, constraint-gated warm of an adjacent chapter's first page images.
 *
 * The reader's speculative prefetch used to run as in-process coroutines, which Doze
 * interrupts — the reason the app requested `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`. This seam
 * moves that speculative network warm onto WorkManager constraints (connected + battery-not-low)
 * so it runs when the device is available instead of keeping the CPU awake to finish an in-flight
 * fetch. That retires the battery-optimization exemption (SEC-003 / `ManifestPrivilegeTest`).
 *
 * Implemented in the app module (`WorkSchedulerImpl` → `ChapterPrefetchWorker`); feature modules
 * depend only on this interface, never on `app`.
 */
interface ChapterPrefetchScheduler {
    /** Enqueues a one-shot warm of the first [limit] pages of the given chapter. */
    fun scheduleAdjacent(
        sourceId: Long,
        chapterUrl: String,
        chapterName: String,
        chapterScanlator: String?,
        limit: Int,
    )

    /** Cancels any in-flight adjacent prefetch (called when the reader closes). */
    fun cancel()
}
