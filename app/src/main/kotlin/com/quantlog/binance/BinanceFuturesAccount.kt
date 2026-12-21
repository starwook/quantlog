package com.quantlog.binance

import com.fasterxml.jackson.databind.JsonNode
import org.springframework.boot.context.properties.ConfigurationProperties
import java.math.BigDecimal

/** 바이낸스 접속 정보. 키·시크릿은 시크릿이라 application-local.yml 이나 환경변수에만 적는다(비우면 화면에 안내만 뜬다). 조회 전용 키를 쓴다. */
@ConfigurationProperties(prefix = "quantlog.binance")
data class BinanceProperties(
    val apiKey: String = "",
    val apiSecret: String = "",
    val baseUrl: String = "https://fapi.binance.com",
) {
    val configured: Boolean get() = apiKey.isNotBlank() && apiSecret.isNotBlank()
}

/** 선물 포지션 하나. [notional] 은 레버리지가 곱해진 명목 금액이다. */
data class BinancePosition(
    val symbol: String,
    val side: String,
    val amount: BigDecimal,
    val notional: BigDecimal,
    val unrealizedProfit: BigDecimal,
    val initialMargin: BigDecimal,
)

/**
 * 선물(USDⓈ-M) 계좌 요약. 값의 뜻: docs/binance-api/README.md "quantlog 에서의 뜻".
 * [marginBalance] = 총 평가금(지갑 잔고 + 미실현 손익). 포지션 명목 금액은 빌린 돈이 섞여 있어 더하지 않는다.
 */
data class BinanceFuturesAccount(
    val walletBalance: BigDecimal,
    val unrealizedProfit: BigDecimal,
    val marginBalance: BigDecimal,
    val availableBalance: BigDecimal,
    val positions: List<BinancePosition>,
) {
    companion object {
        /** `GET /fapi/v3/account` 응답을 푼다. 숫자는 문자열로 온다. 수량이 0인(미체결 주문만 있는) 심볼은 뺀다. */
        fun parse(body: JsonNode): BinanceFuturesAccount =
            BinanceFuturesAccount(
                walletBalance = body.decimal("totalWalletBalance"),
                unrealizedProfit = body.decimal("totalUnrealizedProfit"),
                marginBalance = body.decimal("totalMarginBalance"),
                availableBalance = body.decimal("availableBalance"),
                positions =
                    body.path("positions")
                        .map {
                            BinancePosition(
                                symbol = it.path("symbol").asText(),
                                side = it.path("positionSide").asText(),
                                amount = it.decimal("positionAmt"),
                                notional = it.decimal("notional"),
                                unrealizedProfit = it.decimal("unrealizedProfit"),
                                initialMargin = it.decimal("initialMargin"),
                            )
                        }
                        .filter { it.amount.signum() != 0 },
            )

        private fun JsonNode.decimal(field: String): BigDecimal {
            val value = path(field)
            check(!value.isMissingNode && !value.isNull) { "바이낸스 응답에 $field 가 없습니다" }
            return BigDecimal(value.asText())
        }
    }
}
