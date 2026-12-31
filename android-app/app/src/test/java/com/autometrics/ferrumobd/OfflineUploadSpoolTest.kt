package com.autometrics.ferrumobd

import com.autometrics.ferrumobd.service.InMemoryUploadSpool
import com.autometrics.ferrumobd.service.SpoolFlusher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineUploadSpoolTest {

    @Test
    fun preservesFifoOrderAndResumesAfterOfflineFailure() {
        val spool = InMemoryUploadSpool(maxRows = 10)
        spool.enqueue("https://node0.jerffmar.com", "/OBDLog/upload?time=1000&kc=2100", 1000L)
        spool.enqueue("https://node0.jerffmar.com", "/OBDLog/upload?time=2000&kc=2400", 2000L)
        spool.enqueue("https://node0.jerffmar.com", "/OBDLog/upload?time=3000&kc=2800", 3000L)
        assertEquals(3, spool.count())

        // Simulate internet dropping on the 2nd sample
        val delivered = mutableListOf<String>()
        val firstPass = SpoolFlusher.drainBatch(spool, batchSize = 10) { item ->
            if (item.createdMs == 1000L) {
                delivered.add(item.query)
                true
            } else {
                false
            }
        }
        assertEquals(1, firstPass.sent)
        assertTrue(firstPass.failed)
        assertEquals(2, spool.count())

        // Internet returns: remaining 2 samples are drained in chronological order
        val secondPass = SpoolFlusher.drainBatch(spool, batchSize = 10) { item ->
            delivered.add(item.query)
            true
        }
        assertEquals(2, secondPass.sent)
        assertFalse(secondPass.failed)
        assertEquals(0, spool.count())
        assertEquals(
            listOf(
                "/OBDLog/upload?time=1000&kc=2100",
                "/OBDLog/upload?time=2000&kc=2400",
                "/OBDLog/upload?time=3000&kc=2800",
            ),
            delivered,
        )
    }

    @Test
    fun evictsOldestWhenRingCapExceeded() {
        val spool = InMemoryUploadSpool(maxRows = 3)
        for (i in 1..5) {
            spool.enqueue("https://node0.jerffmar.com", "/OBDLog/upload?seq=$i", i * 1000L)
        }
        assertEquals(3, spool.count())
        val remaining = spool.peekBatch(10).map { it.query }
        assertEquals(
            listOf(
                "/OBDLog/upload?seq=3",
                "/OBDLog/upload?seq=4",
                "/OBDLog/upload?seq=5",
            ),
            remaining,
        )
    }
}
