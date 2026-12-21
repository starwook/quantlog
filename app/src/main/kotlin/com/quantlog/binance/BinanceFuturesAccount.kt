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
 * 선물 포지션 하나(`GET /fapi/v3/positionRisk` 원소). 계산식은 바이낸스 앱 화면 값과 맞춰 확인했다(docs/binance-api/README.md "포지션 카드").
 * - [value] = 평가금 = 수량 × 현재가(마크 가격)의 절댓값. 레버리지가 곱해진 금액이라 계좌 총 평가금에는 더하지 않는다.
 * - [positionInitialMargin] = 지금 포지션에 필요한 증거금(평가금 ÷ 레버리지, 미체결 주문분 제외). ROI·레버리지의 분모다.
 * - [isolatedWallet] = 격리 포지션에 넣어 둔 증거금(교차면 0). 바이낸스 앱의 "Margin" 이 이 값이다.
 * - [liquidationPrice] 는 청산가가 없으면(0) null.
 */
data class BinancePosition(
    val symbol: String,
    val side: String,
    val amount: BigDecimal,
    val entryPrice: BigDecimal,
    val markPrice: BigDecimal,
    val value: BigDecimal,
    val positionInitialMargin: BigDecimal,
    val isolatedWallet: BigDecimal,
    val maintMargin: BigDecimal,
    val liquidationPrice: BigDecimal?,
    val unrealizedProfit: BigDecimal,
) {
    val isolated: Boolean get() = isolatedWallet.signum() != 0

    /** 롱이면 true. 단방향 모드(`BOTH`)는 수량 부호로, 양방향 모드는 `LONG`/`SHORT` 로 정한다. */
    val long: Boolean get() = if (side == "BOTH") amount.signum() > 0 else side == "LONG"

    /** 화면에 보이는 증거금: 격리면 넣어 둔 증거금, 교차면 포지션 증거금. */
    val margin: BigDecimal get() = if (isolated) isolatedWallet else positionInitialMargin

    /** 레버리지(배) = 평가금 ÷ 포지션 증거금. */
    val leverage: Int?
        get() = if (positionInitialMargin.signum() == 0) null else value.divide(positionInitialMargin, 0, RoundingMode.HALF_UP).toInt()

    /** ROI(%) = 미실현 손익 ÷ 포지션 증거금. 바이낸스 앱의 ROI 와 같은 식이다. */
    val roiPercent: BigDecimal?
        get() = percent(unrealizedProfit, positionInitialMargin)

    /** 증거금 비율(%) = 유지 증거금 ÷ (격리 증거금 + 미실현 손익). 100% 가 되면 청산된다. 교차 포지션은 계좌 전체로 정해져 null. */
    val marginRatioPercent: BigDecimal?
        get() = if (isolated) percent(maintMargin, isolatedWallet.add(unrealizedProfit)) else null

    private fun percent(
        numerator: BigDecimal,
        denominator: BigDecimal,
    ): BigDecimal? =
        if (denominator.signum() == 0) {
            null
        } else {
            numerator.multiply(
                BigDecimal(100),
            ).divide(denominator, 2, RoundingMode.HALF_UP)
        }
}

/**
 * 선물(USDⓈ-M) 계좌 요약. 값의 뜻: docs/binance-api/README.md "quantlog 에서의 뜻".
 * [marginBalance] = 총 평가금(지갑 잔고 + 미실현 손익). [initialMargin] = 포지션·미체결 주문에 묶인 증거금 합계.
 */
data class BinanceFuturesAccount(
    val walletBalance: BigDecimal,
    val unrealizedProfit: BigDecimal,
    val marginBalance: BigDecimal,
    val availableBalance: BigDecimal,
    val initialMargin: BigDecimal,
    val positions: List<BinancePosition>,
) {
    companion object {
        /**
         * [account] = `GET /fapi/v3/account`, [positionRisk] = `GET /fapi/v3/positionRisk` 응답. 숫자는 문자열로 온다.
         * 수량이 0인 심볼은 빼고, 종목 이름 순서로 둔다(가격에 따라 순서가 바뀌면 1초마다 화면이 뒤섞인다).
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
                initialMargin = account.decimal("totalInitialMargin"),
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
                                positionInitialMargin = it.decimal("positionInitialMargin"),
                                isolatedWallet = it.decimal("isolatedWallet"),
                                maintMargin = it.decimal("maintMargin"),
                                liquidationPrice = it.decimal("liquidationPrice").takeIf { price -> price.signum() != 0 },
                                unrealizedProfit = it.decimal("unRealizedProfit"),
                            )
                        }
                        .filter { it.amount.signum() != 0 }
                        .sortedBy { it.symbol },
            )

        private fun JsonNode.decimal(field: String): BigDecimal {
            val value = path(field)
            check(!value.isMissingNode && !value.isNull) { "바이낸스 응답에 $field 가 없습니다" }
            return BigDecimal(value.asText())
        }
    }
}
