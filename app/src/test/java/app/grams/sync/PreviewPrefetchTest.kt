package app.grams.sync

import app.grams.data.db.ThumbRef
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Test

class PreviewPrefetchTest {
    @Test
    fun `four workers fetch all 5000 missing photos exactly once`() = runTest {
        val missing = List(5_000) { ThumbRef("file-$it", "thumb-$it") }
        val workers = mutableSetOf<Job>()
        val fetched = mutableListOf<ThumbRef>()
        var finished = 0
        prefetchMissingPreviews(
            missing,
            shouldStop = { false },
            fetch = {
                workers += currentCoroutineContext().job
                yield()
                fetched += it
            },
            onProgress = { finished = it },
        )
        assertEquals(4, workers.size)
        assertEquals(missing.size, finished)
        assertEquals(missing.size, fetched.size)
        assertEquals(missing.toSet(), fetched.toSet())
    }
}
