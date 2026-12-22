package com.quantlog.binance

import org.hamcrest.Matchers.containsString
import org.hamcrest.Matchers.not
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest
import org.springframework.boot.test.mock.mockito.MockBean
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.content
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.math.BigDecimal

@WebMvcTest(BinanceController::class)
class BinanceControllerTest {
    @Autowired
    lateinit var mvc: MockMvc

    @MockBean
    lateinit var client: BinanceFuturesClient

    @MockBean
    lateinit var usdtKrw: UsdtKrwRate

    @Test
    fun `첫 화면은 바이낸스로 보낸다`() {
        mvc.perform(get("/"))
            .andExpect(status().is3xxRedirection)
            .andExpect(redirectedUrl("/binance"))
    }

    @Test
    fun `키가 없으면 안내만 보이고 조회 스크립트는 없다`() {
        Mockito.`when`(client.configured).thenReturn(false)

        mvc.perform(get("/binance"))
            .andExpect(status().isOk)
            .andExpect(content().string(containsString("바이낸스 키가 없습니다")))
            .andExpect(content().string(not(containsString("/binance/account"))))
    }

    @Test
    fun `키가 있으면 화면이 계좌를 주기적으로 불러온다`() {
        Mockito.`when`(client.configured).thenReturn(true)

        mvc.perform(get("/binance"))
            .andExpect(status().isOk)
            .andExpect(content().string(containsString("/binance/account")))
            .andExpect(content().string(containsString("총 평가금")))
            .andExpect(content().string(containsString("추매·증거금 계산")))
    }

    @Test
    fun `계좌와 원화 환산용 USDT 가격을 JSON 으로 준다`() {
        Mockito.`when`(usdtKrw.current()).thenReturn(BigDecimal("1355"))
        Mockito.`when`(client.account()).thenReturn(
            BinanceFuturesAccount(
                BigDecimal("1000"),
                BigDecimal("-12.5"),
                BigDecimal("987.5"),
                BigDecimal("700"),
                BigDecimal("0"),
                emptyList(),
            ),
        )

        mvc.perform(get("/binance/account"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.account.marginBalance").value(987.5))
            .andExpect(jsonPath("$.usdtKrw").value(1355))
    }

    @Test
    fun `종목 체결 내역을 JSON 으로 준다`() {
        Mockito.`when`(client.trades("SOXLUSDT")).thenReturn(
            listOf(
                BinanceTrade(
                    7L,
                    java.time.Instant.ofEpochMilli(1000),
                    true,
                    BigDecimal("10"),
                    BigDecimal("405"),
                    BigDecimal.ZERO,
                    BigDecimal("0.162"),
                    "USDT",
                ),
            ),
        )

        mvc.perform(get("/binance/trades").param("symbol", "SOXLUSDT"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$[0].orderId").value(7))
            .andExpect(jsonPath("$[0].averagePrice").value(40.5))
    }

    @Test
    fun `추매 예상을 JSON 으로 주고 입력이 비면 400 이다`() {
        val position =
            BinancePosition(
                "SOXLUSDT", "BOTH", BigDecimal("10"), BigDecimal("40"), BigDecimal("38"), BigDecimal("380"),
                BigDecimal("38"), BigDecimal("40"), BigDecimal("36.36"), BigDecimal("-20"),
            )
        Mockito.`when`(client.account()).thenReturn(
            BinanceFuturesAccount(
                BigDecimal("100"),
                BigDecimal("-20"),
                BigDecimal("80"),
                BigDecimal("60"),
                BigDecimal.ZERO,
                listOf(position),
            ),
        )
        Mockito.`when`(client.maintenanceBrackets("SOXLUSDT"))
            .thenReturn(BinanceMaintenanceBrackets(listOf(BigDecimal.ZERO to BigDecimal("0.01"))))

        mvc.perform(get("/binance/estimate").param("symbol", "SOXLUSDT").param("long", "true").param("price", "38").param("quantity", "10"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.averagePrice").value(39))
        mvc.perform(get("/binance/estimate").param("symbol", "SOXLUSDT").param("long", "true"))
            .andExpect(status().isBadRequest)
    }

    @Test
    fun `조회가 실패하면 502 와 메시지를 준다`() {
        Mockito.`when`(client.account()).thenThrow(IllegalStateException("바이낸스 HTTP 401: Invalid API-key"))

        mvc.perform(get("/binance/account"))
            .andExpect(status().isBadGateway)
            .andExpect(jsonPath("$.error").value("바이낸스 HTTP 401: Invalid API-key"))
    }
}
