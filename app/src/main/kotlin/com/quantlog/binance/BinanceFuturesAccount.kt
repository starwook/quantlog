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
 * - [dayOpenPrice] = 오늘(한국 시간 09:00 시작) 시가. positionRisk 에는 없어 [BinanceFuturesClient] 가 채우고, 못 받으면 null.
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
    val liquidationPrice: BigDecimal?,
    val unrealizedProfit: BigDecimal,
    val dayOpenPrice: BigDecimal? = null,
) {
    val isolated: Boolean get() = isolatedWallet.signum() != 0

    /** 롱이면 true. 단방향 모드(`BOTH`)는 수량 부호로, 양방향 모드는 `LONG`/`SHORT` 로 정한다. */
    val long: Boolean get() = if (side == "BOTH") amount.signum() > 0 else side == "LONG"

    /** 화면에 보이는 증거금: 격리면 넣어 둔 증거금, 교차면 포지션 증거금. */
    val margin: BigDecimal get() = if (isolated) isolatedWallet else positionInitialMargin

    /** 레버리지(배) = 평가금 ÷ 포지션 증거금. */
    val leverage: Int?
        get() = if (positionInitialMargin.signum() == 0) null else value.divide(positionInitialMargin, 0, RoundingMode.HALF_UP).toInt()

    /**
     * 실제 레버리지(배) = 평가금 ÷ (넣어 둔 증거금 + 미실현 손익). 증거금을 더 넣었거나 수익이 나면 설정 배수([leverage])보다 낮아진다.
     * 교차는 계좌 전체 잔고를 함께 써서 종목 몫이 없으므로 null.
     */
    val effectiveLeverage: BigDecimal?
        get() {
            val equity = isolatedWallet.add(unrealizedProfit)
            return if (!isolated || equity.signum() <= 0) null else value.divide(equity, 1, RoundingMode.HALF_UP)
        }

    /** ROI(%) = 미실현 손익 ÷ 포지션 증거금. 바이낸스 앱의 ROI 와 같은 식이다. */
    val roiPercent: BigDecimal?
        get() = percent(unrealizedProfit, positionInitialMargin)

    /**
     * 청산까지 가격이 몇 % 움직여야 하나(현재가 기준). 롱은 내려가야 청산이라 음수, 숏은 양수. 청산가가 없으면 null.
     * 증거금 비율(유지 증거금 ÷ 증거금)은 종목마다 유지율이 달라 서로 비교가 안 돼서 이것을 보여 준다(2026-12-22 사용자 결정).
     */
    val liquidationDistancePercent: BigDecimal?
        get() = liquidationPrice?.let { percent(it.subtract(markPrice), markPrice) }

    /** 오늘 등락률(%) = 오늘 시가 대비 현재가. 바이낸스 앱의 24시간 등락률과는 기준이 다르다. 시가가 없으면 null. */
    val dayChangePercent: BigDecimal?
        get() = dayOpenPrice?.let { percent(markPrice.subtract(it), it) }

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
 * 선물(USDⓈ-M) 계좌 요약. 주식 계좌처럼 읽는다(2026-12-22 사용자 결정, docs/binance-api/README.md "quantlog 에서의 뜻"):
 * 지갑 잔고([walletBalance], 실현 손익 포함) = 증거금([invested]) + 주문 대기([pendingOrders]) + 주문 가능([availableBalance]).
 * 총 평가금([totalValue]) = 종목별 평가금(수량 × 현재가) 합. 레버리지를 건 포지션이 시장에서 실제로 얼마짜리인지다(2026-12-22 사용자 정정 —
 * 처음엔 내 잔고를 총 평가금이라 불렀다). 내 잔고는 바이낸스 [marginBalance](지갑 잔고 + 평가손익, 지금 다 정리하면 받는 돈) 그대로.
 */
data class BinanceFuturesAccount(
    val walletBalance: BigDecimal,
    val unrealizedProfit: BigDecimal,
    val marginBalance: BigDecimal,
    val availableBalance: BigDecimal,
    /** 미체결 주문에 잡혀 있는 돈(`totalOpenOrderInitialMargin`). */
    val pendingOrders: BigDecimal,
    val positions: List<BinancePosition>,
) {
    /** 증거금 = 포지션마다 넣어 둔 증거금 합계(주식의 매입금액 자리). */
    val invested: BigDecimal get() = positions.fold(BigDecimal.ZERO) { sum, it -> sum.add(it.margin) }

    /** 총 평가금 = 종목별 평가금(수량 × 현재가) 합. 증거금·잔고와 무관하다. */
    val totalValue: BigDecimal get() = positions.fold(BigDecimal.ZERO) { sum, it -> sum.add(it.value) }

    /** 계좌 수익률(%) = 평가손익 ÷ 증거금. 포지션이 없으면 null. */
    val returnPercent: BigDecimal?
        get() = if (invested.signum() == 0) null else unrealizedProfit.multiply(BigDecimal(100)).divide(invested, 2, RoundingMode.HALF_UP)

    /** 계좌 전체 실제 레버리지(배) = 총 평가금 ÷ 내 잔고([marginBalance]). 잔고가 0 이하면 null. */
    val effectiveLeverage: BigDecimal?
        get() = if (marginBalance.signum() <= 0) null else totalValue.divide(marginBalance, 1, RoundingMode.HALF_UP)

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
                pendingOrders = account.decimal("totalOpenOrderInitialMargin"),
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
                                liquidationPrice = it.decimal("liquidationPrice").takeIf { price -> price.signum() != 0 },
                                unrealizedProfit = it.decimal("unRealizedProfit"),
                            )
                        }
                        .filter { it.amount.signum() != 0 }
                        .sortedBy { it.symbol },
            )
    }
}

/** 바이낸스 응답의 숫자 필드(문자열로 온다). 빠지면 0 으로 메우지 않고 실패한다. */
internal fun JsonNode.decimal(field: String): BigDecimal {
    val value = path(field)
    check(!value.isMissingNode && !value.isNull) { "바이낸스 응답에 $field 가 없습니다" }
    return BigDecimal(value.asText())
}
