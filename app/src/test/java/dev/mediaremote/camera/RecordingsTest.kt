package dev.mediaremote.camera

import org.junit.Assert.assertEquals
import org.junit.Test

class RecordingsTest {
    private val gb = 1_000_000_000L
    private fun deleted(count: Int, free: Long): List<Long> =
        recordingsToDelete((1..count).map { Recording(it.toLong(), gb) }, free).map { it.id }

    @Test fun nothingIsDeletedWhileThereIsRoom() = assertEquals(emptyList<Long>(), deleted(count = 10, free = 5 * gb))

    @Test fun theOldestGoOnceTheLimitIsReached() = assertEquals(listOf(11L, 12L), deleted(count = 12, free = 5 * gb))

    @Test fun theOldestGoWhenStorageIsLow() = assertEquals(listOf(4L), deleted(count = 4, free = gb))

    @Test fun onlyAsManyAsNeededAreDeleted() = assertEquals(listOf(3L, 2L), deleted(count = 3, free = 0))
}
