package com.quantlog.binance

import com.fasterxml.jackson.databind.ObjectMapper
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.Clock

class BinanceFuturesAccountTest {
    private val mapper = ObjectMapper()

    // 공식 문서(Account Information V3) 예시와 같은 형식: 숫자는 문자열, 미체결 주문만 있는 심볼은 수량 0 으로 온다.
    private val body =
        """
        {
          "totalWalletBalance": "1000.00000000",
          "totalUnrealizedProfit": "-12.50000000",
          "totalMarginBalance": "987.50000000",
          "availableBalance": "700.00000000",
          "assets": [],
          "positions": [
            {"symbol": "BTCUSDT", "positionSide": "BOTH", "positionAmt": "0.030", "unrealizedProfit": "-12.50000000",
             "isolatedMargin": "0", "notional": "2987.50", "isolatedWallet": "0", "initialMargin": "298.75", "maintMargin": "11.95", "updateTime": 1},
            {"symbol": "ETHUSDT", "positionSide": "BOTH", "positionAmt": "0.000", "unrealizedProfit": "0",
             "isolatedMargin": "0", "notional": "0", "isolatedWallet": "0", "initialMargin": "0", "maintMargin": "0", "updateTime": 1}
          ]
        }
        """.trimIndent()

    @Test
    fun `총 평가금은 계산하지 않고 바이낸스가 준 totalMarginBalance 를 그대로 쓰고 수량 0 인 심볼은 뺀다`() {
        val account = BinanceFuturesAccount.parse(mapper.readTree(body))

        assertThat(account.marginBalance).isEqualByComparingTo("987.5")
        assertThat(account.walletBalance).isEqualByComparingTo("1000")
        assertThat(account.unrealizedProfit).isEqualByComparingTo("-12.5")
        assertThat(account.availableBalance).isEqualByComparingTo("700")
        assertThat(account.positions).extracting("symbol").containsExactly("BTCUSDT")
        assertThat(account.positions[0].notional).isEqualByComparingTo("2987.50")
    }

    @Test
    fun `필드가 빠지면 0 으로 메우지 않고 실패한다`() {
        assertThatThrownBy { BinanceFuturesAccount.parse(mapper.readTree("""{"totalWalletBalance": "1"}""")) }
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
