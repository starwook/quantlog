package com.quantlog.binance

import mu.KotlinLogging
import org.springframework.http.ResponseEntity
import org.springframework.stereotype.Controller
import org.springframework.ui.Model
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseBody
import java.math.BigDecimal

private val log = KotlinLogging.logger {}

/** 화면이 받는 값. [usdtKrw] = USDT 1개의 원화 가격(업비트). 못 받았으면 null. */
data class BinanceView(
    val account: BinanceFuturesAccount,
    val usdtKrw: BigDecimal?,
)

/** 바이낸스 화면(메뉴 1단, 사이트 첫 화면): 선물 계좌 총 평가금(지갑 잔고 + 미실현 손익)과 포지션. 화면이 1초마다 [account] 를 다시 부른다(한도 근거: docs/binance-api/README.md "갱신 주기"). */
@Controller
class BinanceController(
    private val client: BinanceFuturesClient,
    private val usdtKrw: UsdtKrwRate,
) {
    /** 사이트 첫 화면은 바이낸스(2026-12-22 사용자 결정). */
    @GetMapping("/")
    fun home(): String = "redirect:/binance"

    @GetMapping("/binance")
    fun page(model: Model): String {
        model.addAttribute("configured", client.configured)
        return "binance"
    }

    /** 종목 하나의 최근 7일 체결 내역(주문별). 종목 카드에서 펼칠 때 부른다. 실패하면 502 와 메시지. */
    @GetMapping("/binance/trades")
    @ResponseBody
    fun trades(
        @RequestParam symbol: String,
    ): ResponseEntity<Any> =
        runCatching { client.trades(symbol) }
            .fold(
                onSuccess = { ResponseEntity.ok(it) },
                onFailure = {
                    log.warn { "[바이낸스] 체결 내역 조회 실패($symbol): ${it.message}" }
                    ResponseEntity.status(502).body(mapOf("error" to (it.message ?: it.javaClass.simpleName)))
                },
            )

    /** 추매(지정가 [price] 에 [quantity] 개)하거나 증거금([margin])만 더 넣었을 때의 예상 평단·청산가. 계산만 하고 주문은 내지 않는다. 입력이 잘못되면 400, 조회가 실패하면 502 와 메시지. */
    @GetMapping("/binance/estimate")
    @ResponseBody
    fun estimate(
        @RequestParam symbol: String,
        @RequestParam long: Boolean,
        @RequestParam(defaultValue = "0") price: BigDecimal,
        @RequestParam(defaultValue = "0") quantity: BigDecimal,
        @RequestParam(defaultValue = "0") margin: BigDecimal,
    ): ResponseEntity<Any> =
        runCatching {
            val addition = BinanceAddition(price, quantity, margin)
            val position = client.account().positions.find { it.symbol == symbol && it.long == long }
            requireNotNull(position) { "열린 포지션이 없습니다: $symbol" }
            BinanceAddEstimate.of(position, addition, client.maintenanceBrackets(symbol))
        }
            .fold(
                onSuccess = { ResponseEntity.ok(it) },
                onFailure = {
                    val invalid = it is IllegalArgumentException
                    if (!invalid) log.warn { "[바이낸스] 추매 계산 실패($symbol): ${it.message}" }
                    ResponseEntity.status(if (invalid) 400 else 502).body(mapOf("error" to (it.message ?: it.javaClass.simpleName)))
                },
            )

    /** 계좌와 원화 환산용 USDT 가격(없으면 null). 계좌 조회가 실패하면 502 와 메시지를 돌려준다. 화면은 마지막 값을 두고 오류만 보여 준 뒤 다음 주기에 다시 부른다. */
    @GetMapping("/binance/account")
    @ResponseBody
    fun account(): ResponseEntity<Any> =
        runCatching { BinanceView(client.account(), usdtKrw.current()) }
            .fold(
                onSuccess = { ResponseEntity.ok(it) },
                onFailure = {
                    log.warn { "[바이낸스] 계좌 조회 실패: ${it.message}" }
                    ResponseEntity.status(502).body(mapOf("error" to (it.message ?: it.javaClass.simpleName)))
                },
            )
}
