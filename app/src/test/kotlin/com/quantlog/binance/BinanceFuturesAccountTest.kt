package com.quantlog.binance

import com.fasterxml.jackson.databind.ObjectMapper
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant

class BinanceFuturesAccountTest {
    private val mapper = ObjectMapper()

    private val account =
        """
        {"totalWalletBalance": "2000.00000000", "totalUnrealizedProfit": "-32.50000000",
         "totalMarginBalance": "1967.50000000", "availableBalance": "300.00000000", "totalOpenOrderInitialMargin": "98.00", "assets": [], "positions": []}
        """.trimIndent()

    // 2026-12-22 실측한 positionRisk 형식: 숫자는 문자열, unRealizedProfit 은 대문자 R, notional = 수량 × 마크 가격(숏은 음수).
    private val positionRisk =
        """
        [
          {"symbol": "ETHUSDT", "positionSide": "BOTH", "positionAmt": "-2.000", "entryPrice": "3000", "markPrice": "3010",
           "notional": "-6020.00", "positionInitialMargin": "602.00", "isolatedWallet": "0", "maintMargin": "30.1", "liquidationPrice": "3300.5", "unRealizedProfit": "-20.00"},
          {"symbol": "BTCUSDT", "positionSide": "BOTH", "positionAmt": "0.100", "entryPrice": "100000", "markPrice": "99875",
           "notional": "9987.50", "positionInitialMargin": "998.75", "isolatedWallet": "1000.00", "maintMargin": "49.9375", "liquidationPrice": "0", "unRealizedProfit": "-12.50"},
          {"symbol": "XRPUSDT", "positionSide": "BOTH", "positionAmt": "0", "entryPrice": "0", "markPrice": "2",
           "notional": "0", "positionInitialMargin": "0", "isolatedWallet": "0", "maintMargin": "0", "liquidationPrice": "0", "unRealizedProfit": "0"}
        ]
        """.trimIndent()

    @Test
    fun `바이낸스 합계 값은 계산하지 않고 그대로 읽는다`() {
        val parsed = BinanceFuturesAccount.parse(mapper.readTree(account), mapper.readTree(positionRisk))

        assertThat(parsed.marginBalance).isEqualByComparingTo("1967.5")
        assertThat(parsed.walletBalance).isEqualByComparingTo("2000")
        assertThat(parsed.unrealizedProfit).isEqualByComparingTo("-32.5")
        assertThat(parsed.availableBalance).isEqualByComparingTo("300")
    }

    @Test
    fun `종목 평가금은 수량 곱하기 현재가의 절댓값이고 종목 이름 순서로 수량 0 은 빼고 청산가 0 은 없음으로 둔다`() {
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
    fun `ROI 는 미실현 손익을 포지션 증거금으로 나눈 값이고 격리면 넣어 둔 증거금을 쓰며 청산까지는 현재가 대비 청산가 거리다`() {
        val positions = BinanceFuturesAccount.parse(mapper.readTree(account), mapper.readTree(positionRisk)).positions
        val btc = positions[0]
        val eth = positions[1]

        // 격리 롱 10배: -12.5 / 998.75 = -1.25%, 청산가 없음
        assertThat(btc.long).isTrue()
        assertThat(btc.isolated).isTrue()
        assertThat(btc.leverage).isEqualTo(10)
        // 실제 레버리지 = 9987.5 / (1000 - 12.5) = 10.1배(손실이 나서 설정보다 조금 높다)
        assertThat(btc.effectiveLeverage).isEqualByComparingTo("10.1")
        assertThat(btc.margin).isEqualByComparingTo("1000")
        assertThat(btc.roiPercent).isEqualByComparingTo("-1.25")
        assertThat(btc.liquidationDistancePercent).isNull()
        // 교차 숏 10배: -20 / 602 = -3.32%, 증거금은 포지션 증거금. 청산까지 = (3300.5 - 3010) / 3010 = +9.65%(숏은 올라야 청산)
        assertThat(eth.long).isFalse()
        assertThat(eth.isolated).isFalse()
        assertThat(eth.leverage).isEqualTo(10)
        assertThat(eth.effectiveLeverage).isNull()
        assertThat(eth.margin).isEqualByComparingTo("602")
        assertThat(eth.roiPercent).isEqualByComparingTo("-3.32")
        assertThat(eth.liquidationDistancePercent).isEqualByComparingTo("9.65")
    }

    @Test
    fun `오늘 등락률은 오늘 일봉 시가 대비 현재가이고 시가가 없으면 없음이다`() {
        val btc = BinanceFuturesAccount.parse(mapper.readTree(account), mapper.readTree(positionRisk)).positions[0]
        val client = BinanceFuturesClient(BinanceProperties(), mapper, Clock.systemUTC())
        val day = Instant.parse("2026-12-23T00:00:00Z")
        val klines = mapper.readTree("""[[${day.toEpochMilli()}, "102000", "103000", "99000", "99900"]]""")

        val open = client.parseDayOpen(klines, day)
        assertThat(open).isEqualByComparingTo("102000")
        // (99875 - 102000) / 102000 = -2.08%
        assertThat(btc.copy(dayOpenPrice = open).dayChangePercent).isEqualByComparingTo(BigDecimal("-2.08"))
        assertThat(btc.dayChangePercent).isNull()
        // 날이 바뀐 직후 오늘 봉이 아직 없으면 어제 시가를 쓰지 않는다
        assertThat(client.parseDayOpen(klines, day.plusSeconds(86_400))).isNull()
        assertThat(client.parseDayOpen(mapper.readTree("[]"), day)).isNull()
    }

    @Test
    fun `업비트 응답에서 USDT 원화 가격을 읽는다`() {
        val rate = UsdtKrwRate(mapper, Clock.systemUTC())

        assertThat(rate.parse("""[{"market":"KRW-USDT","trade_price":1355.00000000}]""")).isEqualByComparingTo("1355")
        assertThatThrownBy { rate.parse("[]") }.hasMessageContaining("trade_price")
    }

    @Test
    fun `지갑 잔고를 증거금 주문 대기 주문 가능으로 나누고 총 평가금은 종목 평가금 합이다`() {
        val parsed = BinanceFuturesAccount.parse(mapper.readTree(account), mapper.readTree(positionRisk))

        // 증거금 = 격리 BTC 1000(넣어 둔 증거금) + 교차 ETH 602(포지션 증거금) = 1602
        assertThat(parsed.invested).isEqualByComparingTo("1602")
        // 주문 대기 = totalOpenOrderInitialMargin 그대로(격리만 있으면 지갑 2000 − 증거금 1602 − 주문 가능 300 = 98 과 같다)
        assertThat(parsed.pendingOrders).isEqualByComparingTo("98")
        // 총 평가금 = 종목 평가금 합 = BTC 9987.5 + ETH 6020 (숏도 절댓값) = 16007.5. 잔고(marginBalance 1967.5)와 무관
        assertThat(parsed.totalValue).isEqualByComparingTo("16007.5")
        // 실제 레버리지 = 16007.5 / 내 잔고 1967.5 = 8.1배
        assertThat(parsed.effectiveLeverage).isEqualByComparingTo("8.1")
        // 수익률 = -32.5 / 1602
        assertThat(parsed.returnPercent).isEqualByComparingTo("-2.03")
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
