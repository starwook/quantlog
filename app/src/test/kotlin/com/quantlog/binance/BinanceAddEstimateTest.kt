package com.quantlog.binance

import com.fasterxml.jackson.databind.ObjectMapper
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.assertj.core.api.Assertions.within
import org.junit.jupiter.api.Test
import java.math.BigDecimal

class BinanceAddEstimateTest {
    // docs/binance-api/README.md 의 RAMUSDT 실측 구간
    private val brackets =
        BinanceMaintenanceBrackets.parse(
            ObjectMapper().readTree(
                """
                [{"symbol": "RAMUSDT", "brackets": [
                  {"notionalFloor": 10000, "notionalCap": 50000, "maintMarginRatio": 0.1},
                  {"notionalFloor": 5000, "notionalCap": 10000, "maintMarginRatio": 0.05},
                  {"notionalFloor": 0, "notionalCap": 5000, "maintMarginRatio": 0.025}]}]
                """.trimIndent(),
            ),
        )

    private fun position(
        amount: String,
        margin: String = "100",
    ): BinancePosition {
        val value = BigDecimal(amount).abs() * BigDecimal("100")
        return BinancePosition(
            "RAMUSDT", "BOTH", BigDecimal(amount), BigDecimal("100"), BigDecimal("100"), value,
            value.divide(BigDecimal.TEN), BigDecimal(margin), null, BigDecimal.ZERO,
        )
    }

    private fun estimate(
        position: BinancePosition,
        price: String = "0",
        quantity: String = "0",
        margin: String = "0",
    ) = BinanceAddEstimate.of(position, BinanceAddition(BigDecimal(price), BigDecimal(quantity), BigDecimal(margin)), brackets)

    private fun assertClose(
        actual: BigDecimal?,
        expected: String,
    ) {
        assertThat(actual).isCloseTo(BigDecimal(expected), within(BigDecimal("0.0001")))
    }

    @Test
    fun `추매하면 평단은 수량 가중 평균이고 청산가도 새 평단과 증거금으로 구한다`() {
        val result = estimate(position("10"), price = "92", quantity = "10")

        assertThat(result.averagePrice).isEqualByComparingTo("96")
        assertThat(result.averageChangePercent).isEqualByComparingTo("-4")
        assertThat(result.requiredMargin).isEqualByComparingTo("92")
        // (192 - 20 × 96) / (20 × 0.025 - 20) = 1728 / 19.5
        assertClose(result.liquidationPrice, "88.6154")
        assertThat(result.liquidatedBeforeFill).isTrue() // 지금 청산가 900 / 9.75 = 92.31 보다 지정가가 낮다
    }

    @Test
    fun `증거금만 넣으면 평단은 그대로고 청산가만 멀어진다`() {
        val result = estimate(position("10"), margin = "100")

        assertThat(result.averagePrice).isEqualByComparingTo("100")
        assertThat(result.requiredMargin).isEqualByComparingTo("100")
        assertClose(result.liquidationPrice, "82.0513") // 800 / 9.75
        assertThat(result.liquidationDistancePercent).isEqualByComparingTo("-17.95")
        assertThat(result.liquidatedBeforeFill).isFalse()
    }

    @Test
    fun `증거금을 같이 넣으면 청산가가 먼저 내려가 지정가까지 버틴다`() {
        assertThat(estimate(position("10"), price = "92", quantity = "10", margin = "100").liquidatedBeforeFill).isFalse()
    }

    @Test
    fun `평가금이 구간을 넘으면 그 구간의 유지율과 공제액을 쓴다`() {
        // 80개: 청산 때 평가금이 5천~1만 → 5%, 공제 125. (800 + 125 - 8000) / (4 - 80) = 93.0921
        assertClose(estimate(position("40", "400"), price = "100", quantity = "40").liquidationPrice, "93.0921")
        // 200개: 1만 이상 → 10%, 공제 125 + 500 = 625. (2000 + 625 - 20000) / (20 - 200) = 96.5278
        assertClose(estimate(position("100", "1000"), price = "100", quantity = "100").liquidationPrice, "96.5278")
    }

    @Test
    fun `숏은 청산가가 위에 있고 증거금을 넣으면 더 올라간다`() {
        assertClose(estimate(position("-10"), margin = "100").liquidationPrice, "117.0732") // 1200 / 10.25
    }

    @Test
    fun `증거금이 충분하면 청산가가 없다`() {
        assertThat(estimate(position("10"), margin = "1000").liquidationPrice).isNull()
    }

    @Test
    fun `교차는 평단만 계산하고 증거금 추가는 거절한다`() {
        val cross = position("10", margin = "0")

        assertThat(estimate(cross, price = "90", quantity = "10").averagePrice).isEqualByComparingTo("95")
        assertThat(estimate(cross, price = "90", quantity = "10").liquidationPrice).isNull()
        assertThatThrownBy { estimate(cross, margin = "10") }.hasMessageContaining("교차")
    }

    @Test
    fun `아무것도 안 넣거나 음수면 거절한다`() {
        assertThatThrownBy { estimate(position("10")) }.isInstanceOf(IllegalArgumentException::class.java)
        assertThatThrownBy { estimate(position("10"), margin = "-1") }.isInstanceOf(IllegalArgumentException::class.java)
        assertThatThrownBy { estimate(position("10"), quantity = "1") }.hasMessageContaining("지정가")
    }
}
