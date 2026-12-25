package com.jackma.driveplayer.data.playback

import com.jackma.driveplayer.data.model.DriveFile

/**
 * Pure splice plan describing how to align an active player's queue to [fullEpisodes]
 * strictly before and after the currently playing item without interrupting playback.
 */
data class QueueSplicePlan(
    val activePosInFull: Int,
    val removeAfterStart: Int,
    val removeAfterEndExclusive: Int,
    val addAfter: List<DriveFile>,
    val removeBeforeEndExclusive: Int,
    val addBefore: List<DriveFile>
)

object QueueSplicer {
    /**
     * Computes a non-disruptive splice plan to transform [currentIds] (currently playing at
     * [currentIndex]) into [fullEpisodes] while keeping the active item untouched in place.
     *
     * Returns `null` if [currentIndex] is out of bounds, the active item is not in
     * [fullEpisodes], or the queue is already identical to [fullEpisodes].
     */
    fun computeSplice(
        currentIds: List<String>,
        currentIndex: Int,
        fullEpisodes: List<DriveFile>
    ): QueueSplicePlan? {
        if (currentIndex !in currentIds.indices || fullEpisodes.isEmpty()) return null
        val activeId = currentIds[currentIndex]
        if (activeId.isBlank()) return null

        val fullIds = fullEpisodes.map { it.id }
        if (currentIds == fullIds) return null

        val activePosInFull = fullIds.indexOf(activeId)
        if (activePosInFull < 0) return null

        return QueueSplicePlan(
            activePosInFull = activePosInFull,
            removeAfterStart = currentIndex + 1,
            removeAfterEndExclusive = currentIds.size,
            addAfter = fullEpisodes.subList(activePosInFull + 1, fullEpisodes.size),
            removeBeforeEndExclusive = currentIndex,
            addBefore = fullEpisodes.subList(0, activePosInFull)
        )
    }

    /**
     * Applies [plan] to a mutable list in-place using the exact same remove/add order as
     * `AudioPlaybackService` applies to ExoPlayer, returning the updated index of the active item.
     */
    fun <T> applySplice(
        items: MutableList<T>,
        currentIndex: Int,
        plan: QueueSplicePlan,
        transform: (DriveFile) -> T
    ): Int {
        var idx = currentIndex
        if (plan.removeAfterStart < plan.removeAfterEndExclusive) {
            items.subList(plan.removeAfterStart, plan.removeAfterEndExclusive).clear()
        }
        if (plan.addAfter.isNotEmpty()) {
            items.addAll(plan.removeAfterStart, plan.addAfter.map(transform))
        }
        if (plan.removeBeforeEndExclusive > 0) {
            items.subList(0, plan.removeBeforeEndExclusive).clear()
            idx = 0
        }
        if (plan.addBefore.isNotEmpty()) {
            items.addAll(0, plan.addBefore.map(transform))
            idx += plan.addBefore.size
        }
        return idx
    }
}
