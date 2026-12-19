package com.quantlog.tick

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Index
import jakarta.persistence.Table
import org.hibernate.annotations.Immutable
import java.math.BigDecimal
import java.time.LocalDateTime
import java.time.LocalTime

/** 틱을 낸 시장. 주식은 `H0STCNT0`, 선물은 주간 `H0IFCNT0`·야간 `H0MFCNT0` 체결이다. */
enum class TickKind { STOCK, FUTURES }

/**
 * 실시간 체결 한 건. 다른 프로젝트도 읽는 시세 원장이라 **지우지 않고 영구 보관**한다(2026-12-20 사용자 결정).
 * 칸은 추가만 한다(`docs/contracts/README.md`). 쓰기는 [TickRecorder] 가 JDBC 로 묶어서 하고, 이 엔티티는 테이블 정의용이다.
 * 같은 초의 체결 순서는 `id` 순서다(한투가 시각을 초 단위로만 준다).
 */
@Entity
@Immutable
@Table(name = "market_tick", indexes = [Index(name = "idx_market_tick_symbol_time", columnList = "symbol, traded_at")])
class MarketTick(
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    val kind: TickKind,
    @Column(nullable = false, length = 12)
    val symbol: String,
    /** 체결 시각(한투가 주는 HHmmss 에 받은 날짜를 붙인 것, [TradeTime.at]). */
    @Column(name = "traded_at", nullable = false)
    val tradedAt: LocalDateTime,
    @Column(nullable = false, precision = 12, scale = 2)
    val price: BigDecimal,
    /** 이번 체결 수량(주식은 주, 선물은 계약). */
    @Column(nullable = false)
    val volume: Long,
) {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null
        protected set
}

/** 한투 실시간 체결은 시각(HHmmss)만 준다. 받은 시각을 기준으로 날짜를 붙인다. */
object TradeTime {
    /**
     * 지금보다 1시간 넘게 앞선 시각이면 자정 전 체결을 막 받은 것이라 전날로 본다(야간선물).
     * 시각끼리(LocalTime)만 비교하면 23시대에 now+1시간이 00시대로 넘어가므로 날짜까지 붙여 비교한다.
     */
    fun at(
        time: LocalTime,
        now: LocalDateTime,
    ): LocalDateTime {
        val today = now.toLocalDate().atTime(time)
        return if (today.isAfter(now.plusHours(1))) today.minusDays(1) else today
    }
}
