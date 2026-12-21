package com.quantlog.binance

import com.fasterxml.jackson.databind.JsonNode
import org.springframework.boot.context.properties.ConfigurationProperties
import java.math.BigDecimal
import java.math.RoundingMode

/** 바이낸스 접속 정보. 키·시크릿은 시크릿이라 application-local.yml 이나 환경변수에만 적는다(비우면 화면에 안내만 뜬다). 조회 전용 키를 쓴다. */
@ConfigurationProperties(prefix = "quantlog.binance")
data class BinanceProperties(
    val apiKey: String = "",
    val apiSecret: String = "",
    val baseUrl: String = "https://fapi.binance.com",
) {
    val configured: Boolean get() = apiKey.isNotBlank() && apiSecret.isNotBlank()
}

/**
 * 선물 포지션 하나(`GET /fapi/v3/positionRisk` 원소). [value] = 평가금 = 수량 × 현재가(마크 가격)의 절댓값.
 * 레버리지가 곱해진 금액이라 계좌 총 평가금에는 더하지 않는다. [liquidationPrice] 는 청산가가 없으면(0) null.
 * [returnPercent] = 진입가 대비 주가 변화율(%, 레버리지를 곱하지 않음) = 미실현 손익 ÷ (진입가 × 수량). 바이낸스 앱의 ROI(증거금 대비)와 다르다.
 */
data class BinancePosition(
    val symbol: String,
    val side: String,
    val amount: BigDecimal,
    val entryPrice: BigDecimal,
    val markPrice: BigDecimal,
    val value: BigDecimal,
    val liquidationPrice: BigDecimal?,
    val unrealizedProfit: BigDecimal,
) {
    val returnPercent: BigDecimal?
        get() {
            val cost = entryPrice.multiply(amount.abs())
            if (cost.signum() == 0) return null
            return unrealizedProfit.multiply(BigDecimal(100)).divide(cost, 2, RoundingMode.HALF_UP)
        }
}

/**
 * 선물(USDⓈ-M) 계좌 요약. 값의 뜻: docs/binance-api/README.md "quantlog 에서의 뜻".
 * [marginBalance] = 총 평가금(지갑 잔고 + 미실현 손익).
 */
data class BinanceFuturesAccount(
    val walletBalance: BigDecimal,
    val unrealizedProfit: BigDecimal,
    val marginBalance: BigDecimal,
    val availableBalance: BigDecimal,
    val positions: List<BinancePosition>,
) {
    companion object {
        /**
         * [account] = `GET /fapi/v3/account`, [positionRisk] = `GET /fapi/v3/positionRisk` 응답. 숫자는 문자열로 온다.
         * 수량이 0인 심볼은 빼고, 평가금이 큰 순서로 둔다.
         */
        fun parse(
            account: JsonNode,
            positionRisk: JsonNode,
        ): BinanceFuturesAccount =
            BinanceFuturesAccount(
                walletBalance = account.decimal("totalWalletBalance"),
                unrealizedProfit = account.decimal("totalUnrealizedProfit"),
                marginBalance = account.decimal("totalMarginBalance"),
                availableBalance = account.decimal("availableBalance"),
                positions =
                    positionRisk
                        .map {
                            BinancePosition(
                                symbol = it.path("symbol").asText(),
                                side = it.path("positionSide").asText(),
                                amount = it.decimal("positionAmt"),
                                entryPrice = it.decimal("entryPrice"),
                                markPrice = it.decimal("markPrice"),
                                value = it.decimal("notional").abs(),
                                liquidationPrice = it.decimal("liquidationPrice").takeIf { price -> price.signum() != 0 },
                                unrealizedProfit = it.decimal("unRealizedProfit"),
                            )
                        }
                        .filter { it.amount.signum() != 0 }
                        .sortedByDescending { it.value },
            )

        private fun JsonNode.decimal(field: String): BigDecimal {
            val value = path(field)
            check(!value.isMissingNode && !value.isNull) { "바이낸스 응답에 $field 가 없습니다" }
            return BigDecimal(value.asText())
        }
    }
}
