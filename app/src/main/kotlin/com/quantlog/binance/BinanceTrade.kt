package com.quantlog.binance

import com.fasterxml.jackson.databind.JsonNode
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant

/**
 * 종목 하나의 체결 내역 한 줄 = 주문 하나. 바이낸스 `GET /fapi/v1/userTrades` 는 체결 조각마다 한 줄을 주는데,
 * 토스 주문내역처럼 주문 단위로 보이도록 같은 `orderId` 를 합친다(2026-12-22 사용자 요청: 종목마다 체결내역).
 * 사양: docs/binance-api/README.md "체결 내역".
 */
data class BinanceTrade(
    val orderId: Long,
    /** 마지막 체결 시각. */
    val time: Instant,
    val buy: Boolean,
    val quantity: BigDecimal,
    /** 체결 금액 합(수량 × 체결가). */
    val amount: BigDecimal,
    /** 이 주문으로 실현된 손익(청산 쪽 체결에만 생긴다). */
    val realizedPnl: BigDecimal,
    val commission: BigDecimal,
    val commissionAsset: String,
) {
    /** 평균 체결가 = 체결 금액 합 ÷ 수량 합. */
    val averagePrice: BigDecimal get() = amount.divide(quantity, 8, RoundingMode.HALF_UP).stripTrailingZeros()

    companion object {
        /** [userTrades] 응답을 주문별로 합쳐 최신 주문이 먼저 오게 돌려준다. */
        fun parse(userTrades: JsonNode): List<BinanceTrade> =
            userTrades
                .groupBy { it.path("orderId").asLong() }
                .map { (orderId, fills) ->
                    BinanceTrade(
                        orderId = orderId,
                        time = Instant.ofEpochMilli(fills.maxOf { it.path("time").asLong() }),
                        buy = fills.first().path("side").asText() == "BUY",
                        quantity = fills.sumOf { it.decimal("qty") },
                        amount = fills.sumOf { it.decimal("quoteQty") },
                        realizedPnl = fills.sumOf { it.decimal("realizedPnl") },
                        commission = fills.sumOf { it.decimal("commission") },
                        commissionAsset = fills.first().path("commissionAsset").asText(),
                    )
                }.sortedByDescending { it.time }
    }
}
