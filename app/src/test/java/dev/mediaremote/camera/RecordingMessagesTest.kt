package dev.mediaremote.camera

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RecordingMessagesTest {
    @Test fun requestsSurviveTheTrip() {
        val requests = listOf(
            RecordingRequest.ListAll(1),
            RecordingRequest.Read(2, recording = 9_000_000_000, from = 5_000_000_000, length = MOST_READ_BYTES),
            RecordingRequest.Delete(3, recording = 9_000_000_000),
        )
        assertEquals(requests, requests.map { RecordingRequest.decode(it.encode()) })
    }

    @Test fun badRequestsAreIgnored() {
        assertNull(RecordingRequest.decode(ByteArray(3)))
        assertNull(RecordingRequest.decode(RecordingRequest.Read(1, 1, from = -1, length = 10).encode()))
        assertNull(RecordingRequest.decode(RecordingRequest.Read(1, 1, from = 0, length = MOST_READ_BYTES + 1).encode()))
        assertNull(RecordingRequest.decode(RecordingRequest.Read(1, 1, from = 0, length = 10).encode().copyOf(12)))
    }

    @Test fun repliesSurviveTheTrip() {
        val reply = RecordingReply.decode(RecordingReply(7, ReplyKind.DATA, byteArrayOf(1, 2, 3)).encode())!!
        assertEquals(7, reply.id)
        assertEquals(ReplyKind.DATA, reply.kind)
        assertArrayEquals(byteArrayOf(1, 2, 3), reply.data)
    }

    @Test fun listsSurviveTheTrip() {
        val recordings = listOf(Recording(3, 110_000_000, "Farhand 2026-12-28 14.04.19.mp4", 600_000, 1_798_000_000_000))
        assertEquals(recordings, decodeRecordings(encodeRecordings(recordings)))
        assertEquals(emptyList<Recording>(), decodeRecordings(encodeRecordings(emptyList())))
    }

    @Test fun savingTheSameRecordingTwiceQueuesItOnce() {
        val save = Save("tablet", Recording(3, 200))
        val queue = emptyList<Save>().adding(save).adding(save)
        assertEquals(1, queue.size)
        val failed = queue.changing(save) { it.copy(written = 100, state = SaveState.FAILED) }
        assertEquals(50, failed.single().percent)
        assertEquals(listOf(save), failed.adding(save))
        assertEquals(emptyList<Save>(), queue.without(save))
    }
}
