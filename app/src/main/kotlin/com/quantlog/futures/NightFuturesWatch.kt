package com.quantlog.futures

import com.quantlog.gatewayclient.WatchSymbolRow
import com.quantlog.gatewayclient.WatchSymbolRowRepository
import com.quantlog.watchlist.WatchSymbolsChanged
import mu.KotlinLogging
import org.springframework.context.ApplicationEventPublisher
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional

private val log = KotlinLogging.logger {}

/**
 * 게이트웨이가 야간선물 실시간 체결을 구독할 종목(가장 가까운 월물)을 `watch_symbol` 에 market=[MARKET] 로 써 준다
 * (docs/contracts/README.md). 월물이 바뀌면 이전 코드는 지운다. 바뀌었을 때만 게이트웨이에 알린다.
 *
 * 동기화 불일치 보고 불필요: 외부 API 와 비교하는 일이 아니라 구독 대상을 알려 주는 쓰기다.
 */
@Component
class NightFuturesWatch(
    private val watchSymbols: WatchSymbolRowRepository,
    private val boardSource: FuturesBoardSource,
    private val events: ApplicationEventPublisher,
) {
    /**
     * 앱이 켜진 직후와 그 뒤 10분마다 가장 가까운 월물 코드를 확인한다. 바뀌지 않았으면 DB 를 읽기만 한다. 실패하면 다음 주기에 다시 한다.
     * 예전엔 하루에 한 번(앱 기동 시각 기준)이라 만기일(2026-12-10) 장 마감 뒤 월물이 바뀌어도 다음 날까지 만기된 옛 월물을 구독해,
     * 그날 야간장 봉이 통째로 비었다. 야간장(18:00) 전에 반드시 새 월물로 넘어가도록 자주 확인한다.
     * 전광판이 비는 06:00~08:45 에는 아무것도 바꾸지 않는다(멈춘 전광판으로는 바꾸지 않는다). 부를 때마다 비지 않은 전광판이 저장돼 화면이 그 시간에도 마지막 값을 보여준다.
     */
    @Scheduled(fixedDelay = 600_000, initialDelay = 60_000)
    fun refresh() {
        runCatching { boardSource.board().takeUnless { it.stale }?.nearestCode?.let(::ensure) }
            .onFailure { log.warn { "[야간선물] 구독 종목 확인 실패: ${it.message}" } }
    }

    @Transactional
    fun ensure(code: String) {
        val current = watchSymbols.findAllByMarket(MARKET)
        if (current.size == 1 && current.single().symbol == code) return
        watchSymbols.deleteAll(current)
        watchSymbols.save(WatchSymbolRow(MARKET, code, false))
        events.publishEvent(WatchSymbolsChanged)
        log.info { "[야간선물] 구독 종목을 $code 로 맞췄다" }
    }

    /** 지금 구독 중인 선물 종목코드(가장 가까운 월물). 아직 정하지 못했으면 null. */
    @Transactional(readOnly = true)
    fun currentCode(): String? = watchSymbols.findAllByMarket(MARKET).singleOrNull()?.symbol

    companion object {
        const val MARKET = "NIGHT_FUTURES"
    }
}
