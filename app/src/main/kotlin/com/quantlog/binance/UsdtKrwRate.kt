package com.quantlog.binance

import com.fasterxml.jackson.databind.ObjectMapper
import mu.KotlinLogging
import org.springframework.stereotype.Component
import java.math.BigDecimal
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.time.Clock
import java.time.Duration
import java.time.Instant

private val log = KotlinLogging.logger {}

/**
 * USDT 1개의 원화 가격 = 업비트 KRW-USDT 마지막 체결가(키 없는 공개 시세). 바이낸스 값을 "대충 원화로" 보여 주는 데만 쓴다.
 * 은행 환율이 아니라 김치 프리미엄이 섞인 값이다. 사양: docs/binance-api/README.md "원화 환산".
 * [TTL] 동안은 받은 값을 다시 쓴다. 조회가 실패하면 null 이라 화면은 원화 줄만 뺀다.
 */
@Component
class UsdtKrwRate(
    private val mapper: ObjectMapper,
    private val clock: Clock,
) {
    private val http: HttpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()
    private var cached: Pair<Instant, BigDecimal>? = null

    @Synchronized
    fun current(): BigDecimal? {
        val now = clock.instant()
        cached?.let { (at, rate) -> if (Duration.between(at, now) < TTL) return rate }
        return runCatching { fetch() }
            .onSuccess { cached = now to it }
            .onFailure { log.warn { "[업비트] USDT 원화 시세 조회 실패: ${it.message}" } }
            .getOrNull()
    }

    private fun fetch(): BigDecimal {
        val request = HttpRequest.newBuilder(URI.create(URL)).timeout(Duration.ofSeconds(5)).GET().build()
        val response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
        check(response.statusCode() == 200) { "업비트 HTTP ${response.statusCode()}" }
        return parse(response.body())
    }

    internal fun parse(body: String): BigDecimal {
        val price = mapper.readTree(body).path(0).path("trade_price")
        check(price.isNumber) { "업비트 응답에 trade_price 가 없습니다" }
        return price.decimalValue()
    }

    private companion object {
        const val URL = "https://api.upbit.com/v1/ticker?markets=KRW-USDT"
        val TTL: Duration = Duration.ofSeconds(60)
    }
}
