package com.quantlog.tick

import com.quantlog.futures.NightFuturesTickParser
import com.quantlog.gatewayclient.KisRealtimeTickParser
import com.quantlog.gatewayclient.RealtimeRawReceived
import jakarta.annotation.PreDestroy
import mu.KotlinLogging
import org.springframework.context.event.EventListener
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionTemplate
import java.sql.Timestamp
import java.time.Clock
import java.time.LocalDateTime
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

private val log = KotlinLogging.logger {}

/**
 * 게이트웨이가 넘긴 시세 원문에서 체결 틱(주식·선물)을 뽑아 `market_tick` 에 영구 저장한다.
 * 시세 수신 스레드를 막지 않도록 메모리에 모았다가 1초마다 한 번에 넣는다.
 * 앱이 내려가 있던 동안의 틱은 빈다(게이트웨이는 틱을 저장하지 않는다 — 2026-12-20 앱이 저장하기로 결정).
 */
@Component
class TickRecorder(
    private val jdbc: JdbcTemplate,
    private val clock: Clock,
    private val tx: TransactionTemplate,
) {
    private val pending = ConcurrentLinkedQueue<MarketTick>()
    private val size = AtomicInteger()
    private val dropped = AtomicLong()

    /** 저장에 실패해 다음 회차에 먼저 넣을 묶음(같은 초 안의 체결 순서를 지키려고 줄 뒤로 돌리지 않는다). */
    private var retry: List<MarketTick> = emptyList()

    @EventListener
    fun onRaw(event: RealtimeRawReceived) {
        ticksOf(event.raw, LocalDateTime.now(clock)).forEach(::enqueue)
    }

    private fun enqueue(tick: MarketTick) {
        // DB 가 오래 막혀도 메모리가 터지지 않게 상한을 둔다(약 50만 건 ≈ 하루치).
        if (size.get() >= MAX_PENDING) {
            dropped.incrementAndGet()
            return
        }
        pending.add(tick)
        size.incrementAndGet()
    }

    @Scheduled(fixedDelay = 1000)
    @Synchronized
    fun flush() {
        dropped.getAndSet(0).takeIf { it > 0 }?.let { log.error { "[틱 저장] 대기 줄이 가득 차 틱 ${it}건을 버렸다(DB 저장이 밀림)" } }
        while (true) {
            val batch = retry.ifEmpty { generateSequence { pending.poll() }.take(BATCH_SIZE).toList().also { size.addAndGet(-it.size) } }
            if (batch.isEmpty()) return
            try {
                insert(batch)
                retry = emptyList()
            } catch (e: Exception) {
                retry = batch
                log.warn(e) { "[틱 저장] ${batch.size}건 저장 실패, 다음 회차에 재시도: ${e.message}" }
                return
            }
        }
    }

    @PreDestroy
    fun flushOnShutdown() = flush()

    /** 한 묶음은 한 트랜잭션이다 — 중간에 실패해 다시 넣어도 일부만 두 번 들어가지 않는다. */
    private fun insert(batch: List<MarketTick>) {
        tx.executeWithoutResult { insertRows(batch) }
    }

    private fun insertRows(batch: List<MarketTick>) {
        jdbc.batchUpdate(
            "insert into market_tick (kind, symbol, traded_at, price, volume) values (?, ?, ?, ?, ?)",
            batch,
            batch.size,
        ) { ps, t ->
            ps.setString(1, t.kind.name)
            ps.setString(2, t.symbol)
            ps.setTimestamp(3, Timestamp.valueOf(t.tradedAt))
            ps.setBigDecimal(4, t.price)
            ps.setLong(5, t.volume)
        }
    }

    companion object {
        private const val BATCH_SIZE = 1000
        private const val MAX_PENDING = 500_000

        /** 시세 원문 한 건에서 체결 틱을 뽑는다. 체결이 아닌 메시지는 빈 목록. */
        fun ticksOf(
            raw: String,
            now: LocalDateTime,
        ): List<MarketTick> {
            val stocks =
                KisRealtimeTickParser.parse(
                    raw,
                ).map { MarketTick(TickKind.STOCK, it.symbol, TradeTime.at(it.time, now), it.price, it.volume) }
            val futures =
                NightFuturesTickParser.parse(raw).map {
                    MarketTick(TickKind.FUTURES, it.code, TradeTime.at(it.time, now), it.price, it.quantity)
                }
            return stocks + futures
        }
    }
}
