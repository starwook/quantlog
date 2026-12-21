package com.quantlog.futures

import com.quantlog.gatewayclient.WatchSymbolRow
import com.quantlog.gatewayclient.WatchSymbolRowRepository
import com.quantlog.watchlist.WatchSymbolsChanged
import org.junit.jupiter.api.Test
import org.mockito.ArgumentCaptor
import org.mockito.Mockito
import org.springframework.context.ApplicationEventPublisher
import org.springframework.scheduling.annotation.Scheduled
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NightFuturesWatchTest {
    private val repo = Mockito.mock(WatchSymbolRowRepository::class.java)
    private val boardSource = Mockito.mock(FuturesBoardSource::class.java)
    private val events = Mockito.mock(ApplicationEventPublisher::class.java)
    private val watch = NightFuturesWatch(repo, boardSource, events)

    private fun live(code: String) = FuturesBoard(listOf(mapOf("futs_shrn_iscd" to code)), null, stale = false)

    private val december = WatchSymbolRow(NightFuturesWatch.MARKET, "A01612", false)

    @Test
    fun `만기로 가장 가까운 월물이 바뀌면 옛 월물을 지우고 새 월물을 구독하게 한다`() {
        Mockito.`when`(repo.findAllByMarket(NightFuturesWatch.MARKET)).thenReturn(listOf(december))
        Mockito.`when`(boardSource.board()).thenReturn(live("A01703"))

        watch.refresh()

        Mockito.verify(repo).deleteAll(listOf(december))
        val captor = ArgumentCaptor.forClass(WatchSymbolRow::class.java)
        Mockito.verify(repo).save(captor.capture())
        assertEquals("A01703", captor.value.symbol)
        Mockito.verify(events).publishEvent(WatchSymbolsChanged)
    }

    @Test
    fun `같은 월물이면 아무것도 바꾸지 않는다`() {
        Mockito.`when`(repo.findAllByMarket(NightFuturesWatch.MARKET)).thenReturn(listOf(december))
        Mockito.`when`(boardSource.board()).thenReturn(live("A01612"))

        watch.refresh()

        Mockito.verify(repo, Mockito.never()).deleteAll(Mockito.anyList())
        Mockito.verifyNoInteractions(events)
    }

    @Test
    fun `전광판이 비는 시간에는 구독을 그대로 둔다`() {
        // 한투가 빈 목록을 주면 멈춘 전광판(옛 월물)이 오는데, 그걸로 구독을 바꾸면 안 된다.
        Mockito.`when`(boardSource.board()).thenReturn(FuturesBoard(listOf(mapOf("futs_shrn_iscd" to "A01609")), null, stale = true))

        watch.refresh()

        Mockito.verifyNoInteractions(repo, events)
    }

    /** 하루 한 번이면 만기일 장 마감(15:45)~야간장(18:00) 사이에 월물을 못 바꿔 그날 야간 봉이 빈다(2026-12-10). */
    @Test
    fun `월물 확인은 야간장 전에 반드시 돌도록 한 시간보다 자주 한다`() {
        val scheduled = NightFuturesWatch::class.java.getMethod("refresh").getAnnotation(Scheduled::class.java)
        assertTrue(scheduled.fixedDelay in 1..3_600_000, "지금 주기: ${scheduled.fixedDelay}ms")
    }
}
