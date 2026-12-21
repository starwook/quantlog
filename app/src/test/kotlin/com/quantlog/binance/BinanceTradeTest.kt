package com.quantlog.binance

import com.fasterxml.jackson.databind.ObjectMapper
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Instant

class BinanceTradeTest {
    private val mapper = ObjectMapper()

    // 2026-12-22 실측한 `GET /fapi/v1/userTrades` 응답 모양(값은 지어냄). 주문 1 은 두 조각으로 체결됐다.
    private val userTrades =
        """
        [
          {"symbol": "SOXLUSDT", "id": 1, "orderId": 1, "side": "BUY", "price": "40", "qty": "5", "realizedPnl": "0",
           "quoteQty": "200", "commission": "0.08", "commissionAsset": "USDT", "time": 1000, "positionSide": "BOTH", "buyer": true, "maker": false},
          {"symbol": "SOXLUSDT", "id": 2, "orderId": 1, "side": "BUY", "price": "41", "qty": "5", "realizedPnl": "0",
           "quoteQty": "205", "commission": "0.082", "commissionAsset": "USDT", "time": 1500, "positionSide": "BOTH", "buyer": true, "maker": false},
          {"symbol": "SOXLUSDT", "id": 3, "orderId": 2, "side": "SELL", "price": "44", "qty": "4", "realizedPnl": "13.6",
           "quoteQty": "176", "commission": "0.0352", "commissionAsset": "USDT", "time": 9000, "positionSide": "BOTH", "buyer": false, "maker": true}
        ]
        """.trimIndent()

    @Test
    fun `체결 조각을 주문별로 합치고 최신 주문을 먼저 둔다`() {
        val trades = BinanceTrade.parse(mapper.readTree(userTrades))

        assertThat(trades.map { it.orderId }).containsExactly(2L, 1L)
        val sell = trades[0]
        assertThat(sell.buy).isFalse()
        assertThat(sell.realizedPnl).isEqualByComparingTo("13.6")
        val buy = trades[1]
        assertThat(buy.buy).isTrue()
        assertThat(buy.time).isEqualTo(Instant.ofEpochMilli(1500))
        assertThat(buy.quantity).isEqualByComparingTo("10")
        assertThat(buy.amount).isEqualByComparingTo("405")
        // 평균 체결가 = 405 / 10
        assertThat(buy.averagePrice).isEqualByComparingTo("40.5")
        assertThat(buy.commission).isEqualByComparingTo("0.162")
        assertThat(buy.commissionAsset).isEqualTo("USDT")
    }
}
