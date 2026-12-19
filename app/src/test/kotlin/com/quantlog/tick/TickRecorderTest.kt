package com.quantlog.tick

import com.quantlog.gatewayclient.RealtimeRawReceived
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyList
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.any
import org.mockito.Mockito.mock
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.ParameterizedPreparedStatementSetter
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.SimpleTransactionStatus
import org.springframework.transaction.support.TransactionTemplate
import java.math.BigDecimal
import java.time.Clock
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TickRecorderTest {
    private val now = LocalDateTime.parse("2026-12-21T09:30:00")

    private fun stock(
        symbol: String,
        time: String,
        price: String,
        qty: String,
    ): String {
        val fields = MutableList(46) { "0" }
        fields[0] = symbol
        fields[1] = time
        fields[2] = price
        fields[12] = qty
        return "0|H0STCNT0|001|" + fields.joinToString("^")
    }

    private fun futures(
        trId: String,
        code: String,
        time: String,
        price: String,
        qty: String,
    ): String {
        val fields = MutableList(50) { "0" }
        fields[0] = code
        fields[1] = time
        fields[5] = price
        fields[9] = qty
        return "0|$trId|001|" + fields.joinToString("^")
    }

    @Test
    fun `주식 체결 틱을 뽑는다`() {
        val ticks = TickRecorder.ticksOf(stock("005930", "093001", "70100", "12"), now)

        assertEquals(1, ticks.size)
        with(ticks.single()) {
            assertEquals(TickKind.STOCK, kind)
            assertEquals("005930", symbol)
            assertEquals(LocalDateTime.parse("2026-12-21T09:30:01"), tradedAt)
            assertEquals(BigDecimal("70100"), price)
            assertEquals(12, volume)
        }
    }

    @Test
    fun `주간·야간 선물 체결 틱을 뽑는다`() {
        val day = TickRecorder.ticksOf(futures("H0IFCNT0", "A01703", "092959", "412.35", "3"), now).single()
        val night =
            TickRecorder.ticksOf(
                futures("H0MFCNT0", "A01703", "235959", "411.10", "1"),
                LocalDateTime.parse("2026-12-22T00:00:02"),
            ).single()

        assertEquals(TickKind.FUTURES, day.kind)
        assertEquals(LocalDateTime.parse("2026-12-21T09:29:59"), day.tradedAt)
        assertEquals(BigDecimal("412.35"), day.price)
        // 자정을 막 넘겨 받은 직전 체결은 전날이다
        assertEquals(LocalDateTime.parse("2026-12-21T23:59:59"), night.tradedAt)
    }

    @Test
    fun `체결이 아닌 메시지는 건너뛴다`() {
        assertTrue(TickRecorder.ticksOf("0|H0STASP0|001|005930^093001", now).isEmpty())
        assertTrue(TickRecorder.ticksOf("{\"header\":{}}", now).isEmpty())
    }

    @Test
    fun `저장에 실패한 묶음은 다음 회차에 같은 순서로 다시 넣는다`() {
        val jdbc = mock(JdbcTemplate::class.java)
        val saved = mutableListOf<List<MarketTick>>()
        var fail = true
        `when`(jdbc.batchUpdate(anyString(), anyList<MarketTick>(), anyInt(), any<ParameterizedPreparedStatementSetter<MarketTick>>()))
            .thenAnswer {
                if (fail) throw IllegalStateException("DB 끊김")
                @Suppress("UNCHECKED_CAST")
                saved += it.getArgument<List<MarketTick>>(1).toList()
                arrayOf<IntArray>()
            }
        val tx = mock(PlatformTransactionManager::class.java)
        `when`(tx.getTransaction(any())).thenReturn(SimpleTransactionStatus())
        val recorder =
            TickRecorder(
                jdbc,
                Clock.fixed(now.atZone(ZoneId.of("Asia/Seoul")).toInstant(), ZoneId.of("Asia/Seoul")),
                TransactionTemplate(tx),
            )
        recorder.onRaw(RealtimeRawReceived(stock("005930", "093001", "70100", "1")))
        recorder.onRaw(RealtimeRawReceived(stock("005930", "093001", "70200", "2")))

        recorder.flush()
        recorder.onRaw(RealtimeRawReceived(stock("005930", "093002", "70300", "3")))
        fail = false
        recorder.flush()

        verify(
            jdbc,
            times(3),
        ).batchUpdate(anyString(), anyList<MarketTick>(), anyInt(), any<ParameterizedPreparedStatementSetter<MarketTick>>())
        assertEquals(listOf(listOf(1L, 2L), listOf(3L)), saved.map { batch -> batch.map { it.volume } })
    }
}
