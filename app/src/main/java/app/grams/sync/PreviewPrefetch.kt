package app.grams.sync

import app.grams.data.db.ThumbRef
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import java.util.concurrent.atomic.AtomicInteger

internal suspend fun prefetchMissingPreviews(
    missing: List<ThumbRef>,
    shouldStop: () -> Boolean,
    fetch: suspend (ThumbRef) -> Unit,
    onProgress: (Int) -> Unit,
) = coroutineScope {
    val next = AtomicInteger()
    val done = AtomicInteger()
    val failures = AtomicInteger()
    List(minOf(4, missing.size)) {
        async {
            while (failures.get() <= 25) {
                ensureActive()
                val ref = missing.getOrNull(next.getAndIncrement()) ?: break
                if (shouldStop()) break
                try {
                    fetch(ref)
                    failures.set(0)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failures.incrementAndGet()
                }
                onProgress(done.incrementAndGet())
            }
        }
    }.awaitAll()
    Unit
}
