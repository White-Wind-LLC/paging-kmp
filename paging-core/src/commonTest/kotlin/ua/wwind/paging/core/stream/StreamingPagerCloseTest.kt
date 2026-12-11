package ua.wwind.paging.core.stream

import co.touchlab.kermit.Logger
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import ua.wwind.paging.core.ExperimentalStreamingPagerApi
import ua.wwind.paging.core.LoadState
import kotlin.test.Test

@OptIn(ExperimentalStreamingPagerApi::class)
class StreamingPagerCloseTest {

    @Test
    fun cancelling_active_streams_survives_streams_that_remove_themselves_meanwhile() = runTest {
        val state = StreamingPagerState<Int>(
            config = StreamingPagerConfig(loadSize = 5, preloadSize = 5, cacheSize = 100, keyDebounceMs = 0),
            readPortion = { _, _ -> flow { awaitCancellation() } },
            logger = Logger,
        )
        val streamsCleaningUpInsideCancel = CoroutineScope(backgroundScope.coroutineContext + Dispatchers.Unconfined)
        state.mutex.withLock {
            listOf(0..4, 5..9, 10..14).forEach { range -> state.openStream(range, streamsCleaningUpInsideCancel) }
        }
        val jobs = state.activeStreams.values.toList()

        state.cancelActiveStreams()

        jobs shouldHaveSize 3
        jobs.all { it.isCancelled } shouldBe true
        state.activeStreams.keys.shouldBeEmpty()
    }

    @Test
    fun closing_the_flow_while_its_streams_end_on_other_threads_does_not_fail() = runTest {
        val pager = StreamingPager<Int>(
            config = StreamingPagerConfig(loadSize = 1, preloadSize = 100, cacheSize = 200, keyDebounceMs = 0),
            readTotal = { flowOf(1_000) },
            readPortion = { pos, _ ->
                flow {
                    emit(mapOf(pos to pos))
                    awaitCancellation()
                }
            },
        )

        withContext(Dispatchers.Default) {
            repeat(CLOSE_ROUNDS) {
                pager.flow.first { paging ->
                    paging.data.size > 0 &&
                        paging.loadState == LoadState.Success &&
                        paging.prefetchState == LoadState.Success
                }
            }
        }
    }

    private companion object {
        const val CLOSE_ROUNDS = 50
    }
}
