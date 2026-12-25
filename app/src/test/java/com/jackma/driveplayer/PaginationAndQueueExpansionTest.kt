package com.jackma.driveplayer

import com.jackma.driveplayer.data.drive.DriveRepository
import com.jackma.driveplayer.data.model.DriveFile
import com.jackma.driveplayer.data.model.DriveFilePage
import com.jackma.driveplayer.data.playback.ChapterUtils
import com.jackma.driveplayer.data.playback.QueueSplicer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests real production helpers ([DriveRepository.paginateAll], [DriveRepository.isExpandableBookFolder],
 * [ChapterUtils.sortNaturally], [QueueSplicer.computeSplice], and [QueueSplicer.applySplice])
 * to guarantee >50-episode pagination, natural chapter order, non-disruptive queue expansion
 * across episode 50 -> 51 -> 120, and strict exclusion of Google Drive's real root folder ID.
 */
class PaginationAndQueueExpansionTest {

    private fun makeEpisodes(count: Int, parentId: String = "book_folder_1"): List<DriveFile> =
        (1..count).map { ch ->
            DriveFile(
                id = "ep_$ch",
                name = "第${ch}章 凡人修仙传.mp3",
                mimeType = "audio/mpeg",
                size = 8_000_000L,
                parentId = parentId
            )
        }

    @Test
    fun paginateAllDrains120EpisodesAcrossMultiPagesAndDeduplicates() = runBlocking {
        val serverItems = makeEpisodes(120).reversed()
        var pageCalls = 0
        val drained = DriveRepository.paginateAll(maxPages = 10) { token ->
            pageCalls++
            val offset = token?.toIntOrNull() ?: 0
            val slice = if (offset == 50) {
                listOf(serverItems[49]) + serverItems.drop(offset).take(50)
            } else {
                serverItems.drop(offset).take(50)
            }
            val nextOffset = offset + 50
            val nextToken = if (nextOffset < serverItems.size) nextOffset.toString() else null
            DriveFilePage(files = slice, nextPageToken = nextToken)
        }

        assertEquals(3, pageCalls)
        assertEquals(120, drained.size)

        val sorted = ChapterUtils.sortNaturally(drained)
        assertEquals("ep_1", sorted.first().id)
        assertEquals("ep_50", sorted[49].id)
        assertEquals("ep_51", sorted[50].id)
        assertEquals("ep_120", sorted.last().id)
    }

    @Test
    fun queueSplicerExpandsStale50ItemQueueAcrossEpisode50To120WithoutInterruptingActive() {
        val fullEpisodes = makeEpisodes(120)
        val liveQueue = fullEpisodes.take(50).toMutableList()
        val initialIndex = liveQueue.indexOfFirst { it.id == "ep_50" }

        val plan = QueueSplicer.computeSplice(
            currentIds = liveQueue.map { it.id },
            currentIndex = initialIndex,
            fullEpisodes = fullEpisodes
        )
        assertNotNull(plan)
        val newIndex = QueueSplicer.applySplice(liveQueue, initialIndex, plan!!) { it }

        assertEquals(120, liveQueue.size)
        assertEquals(49, newIndex)
        assertEquals("ep_50", liveQueue[newIndex].id)
        assertTrue(newIndex + 1 < liveQueue.size)
        assertEquals("ep_51", liveQueue[newIndex + 1].id)
        assertEquals("ep_120", liveQueue.last().id)
    }

    @Test
    fun queueSplicerExpandsSingleSearchHitToFull120EpisodeBook() {
        val fullEpisodes = makeEpisodes(120)
        val liveQueue = mutableListOf(fullEpisodes[49])

        val plan = QueueSplicer.computeSplice(
            currentIds = liveQueue.map { it.id },
            currentIndex = 0,
            fullEpisodes = fullEpisodes
        )
        assertNotNull(plan)
        val newIndex = QueueSplicer.applySplice(liveQueue, 0, plan!!) { it }

        assertEquals(120, liveQueue.size)
        assertEquals(49, newIndex)
        assertEquals("ep_50", liveQueue[newIndex].id)
        assertEquals("ep_51", liveQueue[newIndex + 1].id)
    }

    @Test
    fun queueSplicerReturnsNullWhenAlreadyAlignedOrActiveMissing() {
        val fullEpisodes = makeEpisodes(10)
        assertNull(
            QueueSplicer.computeSplice(
                currentIds = fullEpisodes.map { it.id },
                currentIndex = 3,
                fullEpisodes = fullEpisodes
            )
        )
        assertNull(
            QueueSplicer.computeSplice(
                currentIds = listOf("unrelated_track"),
                currentIndex = 0,
                fullEpisodes = fullEpisodes
            )
        )
    }

    @Test
    fun isExpandableBookFolderRejectsLiteralRootOpaqueRootIdAndParentlessRootFolder() {
        val realRootId = "0AL_real_my_drive_root_id"

        // Literal "root" alias must be rejected
        assertFalse(DriveRepository.isExpandableBookFolder("root", listOf("any"), realRootId))
        assertFalse(DriveRepository.isExpandableBookFolder("ROOT", null, realRootId))
        assertFalse(DriveRepository.isExpandableBookFolder("", null, realRootId))

        // Opaque real rootFolderId returned by Drive API `parents` must be rejected
        assertFalse(DriveRepository.isExpandableBookFolder(realRootId, emptyList(), realRootId))
        assertFalse(DriveRepository.isExpandableBookFolder(realRootId, null, realRootId))

        // Even if realRootFolderId wasn't cached yet, Drive root has empty `parents` -> rejected
        assertFalse(DriveRepository.isExpandableBookFolder(realRootId, emptyList(), null))

        // Normal book subfolder inside My Drive has non-empty `parents = [realRootId]` -> accepted
        assertTrue(
            DriveRepository.isExpandableBookFolder(
                folderId = "1BookSubfolderId",
                folderParents = listOf(realRootId),
                realRootFolderId = realRootId
            )
        )
    }
}
