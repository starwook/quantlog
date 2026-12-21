package com.quantlog.futures

import com.quantlog.gatewayclient.RealtimeRawReceived
import com.quantlog.tick.TradeTime
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/** 게이트웨이가 넘긴 시세 원문 중 선물 체결(야간 `H0MFCNT0`·주간 `H0IFCNT0`)을 1분봉으로 쌓는다. 틱 자체는 `tick/TickRecorder` 가 `market_tick` 에 저장한다. */
@Component
class NightFuturesRecorder(
    private val repository: NightFuturesCandleRepository,
    private val clock: Clock,
) {
    @EventListener
    @Transactional
    fun onRaw(event: RealtimeRawReceived) {
        if (NightFuturesTickParser.TR_IDS.none { event.raw.contains("|$it|") }) return
        NightFuturesTickParser.parse(event.raw).forEach(::record)
    }

    private fun record(tick: NightFuturesTick) {
        val minute = minuteOf(tick)
        val candle = repository.findByCodeAndMinuteStart(tick.code, minute)
        if (candle == null) {
            repository.save(NightFuturesCandle(tick.code, minute, tick.price, tick.price, tick.price, tick.price, tick.quantity))
        } else {
            candle.add(tick.price, tick.quantity)
        }
    }

    private fun minuteOf(tick: NightFuturesTick): LocalDateTime = minuteOf(tick.time, LocalDateTime.now(clock))

    /** 가장 최근 봉 [limit] 개를 과거 → 최근 순서로. */
    @Transactional(readOnly = true)
    fun recent(code: String): List<Candle> = repository.findTop300ByCodeOrderByMinuteStartDesc(code).reversed().map { it.toCandle() }

    companion object {
        /** 체결 시각(HHmmss)에 날짜를 붙여([TradeTime.at]) 분 단위로 자른다. */
        fun minuteOf(
            time: LocalTime,
            now: LocalDateTime,
        ): LocalDateTime = TradeTime.at(time, now).truncatedTo(ChronoUnit.MINUTES)
    }
}
