package com.quantlog.binance

import com.fasterxml.jackson.databind.JsonNode
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/**
 * 종목 하나의 유지 증거금 구간(`GET /fapi/v1/leverageBracket`). 유지 증거금 = 평가금 × 구간 유지율 − 누적 공제액.
 * 공제액은 구간 경계에서 유지 증거금이 끊기지 않게 하는 값이라 응답에서 읽지 않고 구간 하한·유지율로 구한다.
 */
class BinanceMaintenanceBrackets(brackets: List<Pair<BigDecimal, BigDecimal>>) {
    /** [floor] = 구간 시작 평가금, [rate] = 유지율, [deduction] = 누적 공제액. */
    private data class Bracket(val floor: BigDecimal, val rate: BigDecimal, val deduction: BigDecimal)

    private val brackets: List<Bracket> =
        brackets.sortedBy { it.first }.fold(emptyList()) { done, (floor, rate) ->
            val previous = done.lastOrNull()
            val deduction = if (previous == null) BigDecimal.ZERO else previous.deduction + floor * (rate - previous.rate)
            done + Bracket(floor, rate, deduction)
        }

    init {
        require(brackets.isNotEmpty()) { "유지 증거금 구간이 없습니다" }
    }

    /**
     * 격리 포지션의 청산가: `증거금 + 미실현 손익 = 유지 증거금` 이 되는 가격. 0 이하면(청산될 가격이 없으면) null.
     * 구간은 청산가에서의 평가금으로 정해지므로, 풀어 나온 평가금이 그 구간 하한 이상인 가장 높은 구간의 답을 쓴다.
     */
    fun liquidationPrice(
        long: Boolean,
        quantity: BigDecimal,
        entryPrice: BigDecimal,
        margin: BigDecimal,
    ): BigDecimal? {
        val signed = if (long) quantity else quantity.negate()
        return brackets.asReversed()
            .map { it to (margin + it.deduction - signed * entryPrice).divide(quantity * it.rate - signed, MathContext.DECIMAL64) }
            .firstOrNull { (bracket, price) -> price * quantity >= bracket.floor }
            ?.second
            ?.takeIf { it.signum() > 0 }
    }

    companion object {
        /** 심볼을 넣어 부른 `leverageBracket` 응답을 읽는다. */
        fun parse(response: JsonNode): BinanceMaintenanceBrackets =
            BinanceMaintenanceBrackets(
                response.findPath("brackets").map { it.decimal("notionalFloor") to it.decimal("maintMarginRatio") },
            )
    }
}

/** 더 넣을 것: [price] 지정가에 [quantity] 개 추매, [margin] 만큼 증거금만 추가. 둘 중 하나만 있어도 된다(없는 쪽은 0). */
data class BinanceAddition(
    val price: BigDecimal,
    val quantity: BigDecimal,
    val margin: BigDecimal,
) {
    init {
        require(price.signum() >= 0 && quantity.signum() >= 0 && margin.signum() >= 0) { "0 이상만 넣을 수 있습니다" }
        require(quantity.signum() == 0 || price.signum() > 0) { "지정가를 넣어 주세요" }
        require(quantity.signum() > 0 || margin.signum() > 0) { "추가 수량이나 증거금을 넣어 주세요" }
    }

    val amount: BigDecimal get() = price * quantity
}

/**
 * [BinanceAddition] 이 전부 체결·반영됐을 때의 예상. 수수료·펀딩비는 넣지 않는다. 식: docs/binance-api/README.md "추매·증거금 계산".
 * - [requiredMargin] = 추매 금액 ÷ 레버리지 + 추가 증거금(주문 가능 금액에서 빠지는 돈).
 * - [liquidationPrice] 는 교차(계좌 전체 잔고에 따라 달라짐)이거나 청산될 가격이 없으면 null.
 * - [liquidatedBeforeFill] = 지정가까지 가기 전에 청산된다(증거금 추가는 먼저 반영된 것으로 본다).
 */
data class BinanceAddEstimate(
    val quantity: BigDecimal,
    val averagePrice: BigDecimal,
    val averageChangePercent: BigDecimal,
    val amount: BigDecimal,
    val requiredMargin: BigDecimal,
    val liquidationPrice: BigDecimal?,
    val liquidationDistancePercent: BigDecimal?,
    val liquidatedBeforeFill: Boolean,
) {
    companion object {
        fun of(
            position: BinancePosition,
            addition: BinanceAddition,
            brackets: BinanceMaintenanceBrackets,
        ): BinanceAddEstimate {
            require(position.isolated || addition.margin.signum() == 0) { "교차 포지션에는 증거금을 따로 넣을 수 없습니다" }
            val held = position.amount.abs()
            val quantity = held + addition.quantity
            val average = (held * position.entryPrice + addition.amount).divide(quantity, MathContext.DECIMAL64)
            val leverage = checkNotNull(position.leverage) { "레버리지를 알 수 없습니다" }
            val requiredMargin = addition.amount.divide(BigDecimal(leverage), MathContext.DECIMAL64) + addition.margin

            fun liquidation(
                quantity: BigDecimal,
                entryPrice: BigDecimal,
                addedMargin: BigDecimal,
            ) = if (position.isolated) {
                brackets.liquidationPrice(position.long, quantity, entryPrice, position.isolatedWallet + addedMargin)
            } else {
                null
            }

            val liquidation = liquidation(quantity, average, requiredMargin)
            val beforeFill = liquidation(held, position.entryPrice, addition.margin)
            return BinanceAddEstimate(
                quantity = quantity,
                averagePrice = average,
                averageChangePercent = changePercent(position.entryPrice, average),
                amount = addition.amount,
                requiredMargin = requiredMargin,
                liquidationPrice = liquidation,
                liquidationDistancePercent = liquidation?.let { changePercent(position.markPrice, it) },
                liquidatedBeforeFill =
                    addition.quantity.signum() > 0 && beforeFill != null &&
                        if (position.long) addition.price <= beforeFill else addition.price >= beforeFill,
            )
        }

        private fun changePercent(
            from: BigDecimal,
            to: BigDecimal,
        ): BigDecimal = (to - from).multiply(BigDecimal(100)).divide(from, 2, RoundingMode.HALF_UP)
    }
}
