package com.quantlog.binance

import com.fasterxml.jackson.databind.ObjectMapper
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.Clock

class BinanceFuturesAccountTest {
    private val mapper = ObjectMapper()

    private val account =
        """
        {"totalWalletBalance": "1000.00000000", "totalUnrealizedProfit": "-12.50000000",
         "totalMarginBalance": "987.50000000", "availableBalance": "700.00000000", "assets": [], "positions": []}
        """.trimIndent()

    // 2026-12-22 실측한 positionRisk 형식: 숫자는 문자열, unRealizedProfit 은 대문자 R, notional = 수량 × 마크 가격(숏은 음수).
    private val positionRisk =
        """
        [
          {"symbol": "ETHUSDT", "positionSide": "BOTH", "positionAmt": "-2.000", "entryPrice": "3000", "markPrice": "3010",
           "notional": "-6020.00", "liquidationPrice": "3300.5", "unRealizedProfit": "-20.00"},
          {"symbol": "BTCUSDT", "positionSide": "BOTH", "positionAmt": "0.100", "entryPrice": "100000", "markPrice": "99875",
           "notional": "9987.50", "liquidationPrice": "0", "unRealizedProfit": "-12.50"},
          {"symbol": "XRPUSDT", "positionSide": "BOTH", "positionAmt": "0", "entryPrice": "0", "markPrice": "2",
           "notional": "0", "liquidationPrice": "0", "unRealizedProfit": "0"}
        ]
        """.trimIndent()

    @Test
    fun `총 평가금은 계산하지 않고 바이낸스가 준 totalMarginBalance 를 그대로 쓴다`() {
        val parsed = BinanceFuturesAccount.parse(mapper.readTree(account), mapper.readTree(positionRisk))

        assertThat(parsed.marginBalance).isEqualByComparingTo("987.5")
        assertThat(parsed.walletBalance).isEqualByComparingTo("1000")
        assertThat(parsed.unrealizedProfit).isEqualByComparingTo("-12.5")
        assertThat(parsed.availableBalance).isEqualByComparingTo("700")
    }

    @Test
    fun `종목 평가금은 수량 곱하기 현재가의 절댓값이고 평가금 큰 순서로 수량 0 은 빼고 청산가 0 은 없음으로 둔다`() {
        val positions = BinanceFuturesAccount.parse(mapper.readTree(account), mapper.readTree(positionRisk)).positions

        assertThat(positions).extracting("symbol").containsExactly("BTCUSDT", "ETHUSDT")
        assertThat(positions[0].value).isEqualByComparingTo("9987.50")
        assertThat(positions[0].liquidationPrice).isNull()
        assertThat(positions[1].value).isEqualByComparingTo("6020")
        assertThat(positions[1].markPrice).isEqualByComparingTo("3010")
        assertThat(positions[1].entryPrice).isEqualByComparingTo("3000")
        assertThat(positions[1].liquidationPrice).isEqualByComparingTo("3300.5")
        assertThat(positions[1].unrealizedProfit).isEqualByComparingTo("-20")
    }

    @Test
    fun `수익률은 진입가 대비 가격 변화율이고 레버리지를 곱하지 않는다`() {
        val positions = BinanceFuturesAccount.parse(mapper.readTree(account), mapper.readTree(positionRisk)).positions

        // 롱 0.1개 100000 → 99875: -12.5 / 10000 = -0.125% → 소수 둘째 자리 반올림
        assertThat(positions[0].returnPercent).isEqualByComparingTo("-0.13")
        // 숏 2개 3000 → 3010: -20 / 6000 = -0.33%
        assertThat(positions[1].returnPercent).isEqualByComparingTo("-0.33")
    }

    @Test
    fun `업비트 응답에서 USDT 원화 가격을 읽는다`() {
        val rate = UsdtKrwRate(mapper, Clock.systemUTC())

        assertThat(rate.parse("""[{"market":"KRW-USDT","trade_price":1355.00000000}]""")).isEqualByComparingTo("1355")
        assertThatThrownBy { rate.parse("[]") }.hasMessageContaining("trade_price")
    }

    @Test
    fun `필드가 빠지면 0 으로 메우지 않고 실패한다`() {
        assertThatThrownBy { BinanceFuturesAccount.parse(mapper.readTree("""{"totalWalletBalance": "1"}"""), mapper.readTree("[]")) }
            .hasMessageContaining("totalUnrealizedProfit")
    }

    @Test
    fun `서명은 쿼리 문자열의 HMAC SHA256 hex 다`() {
        // 바이낸스 공식 문서(SIGNED Endpoint Examples)의 예시 시크릿·쿼리·서명.
        val client =
            BinanceFuturesClient(
                BinanceProperties(apiKey = "k", apiSecret = "2b5eb11e18796d12d88f13dc27dbbd02c2cc51ff7059765ed9821957d82bb4d9"),
                mapper,
                Clock.systemUTC(),
            )
        val query =
            "symbol=BTCUSDT&side=BUY&type=LIMIT&quantity=1&price=9000&timeInForce=GTC&recvWindow=5000&timestamp=1591702613943"

        assertThat(client.sign(query)).isEqualTo("3c661234138461fcc7a7d8746c6558c9842d4e10870d2ecbedf7777cad694af9")
    }

    @Test
    fun `키가 없으면 조회하지 않는다`() {
        val client = BinanceFuturesClient(BinanceProperties(), mapper, Clock.systemUTC())

        assertThat(client.configured).isFalse()
        assertThatThrownBy { client.account() }.hasMessageContaining("키가 설정되지 않았습니다")
    }
}
