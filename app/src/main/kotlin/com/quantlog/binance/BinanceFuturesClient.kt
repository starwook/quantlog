package com.quantlog.binance

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import org.springframework.stereotype.Component
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * 바이낸스 선물 계좌를 조회한다: 합계는 `GET /fapi/v3/account`, 포지션(현재가·청산가)은 `GET /fapi/v3/positionRisk`,
 * 종목별 체결 내역은 `GET /fapi/v1/userTrades`(최근 7일, 최대 1000건), 청산가 계산용 유지 증거금 구간은 `GET /fapi/v1/leverageBracket`.
 * 사양: docs/binance-api/README.md. 주문 기능은 없다.
 * 화면을 여러 개 열어도 호출이 늘지 않게 [TTL] 동안은 받은 값을 다시 쓴다. 실패는 예외로 알린다(화면이 메시지를 보여 준다).
 */
@Component
class BinanceFuturesClient(
    private val properties: BinanceProperties,
    private val mapper: ObjectMapper,
    private val clock: Clock,
) {
    private val http: HttpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()
    private val brackets = ConcurrentHashMap<String, Pair<Instant, BinanceMaintenanceBrackets>>()
    private var cached: Pair<Instant, BinanceFuturesAccount>? = null

    val configured: Boolean get() = properties.configured

    @Synchronized
    fun account(): BinanceFuturesAccount {
        check(configured) { "바이낸스 키가 설정되지 않았습니다" }
        val now = clock.instant()
        cached?.let { (at, account) -> if (Duration.between(at, now) < TTL) return account }
        val account = BinanceFuturesAccount.parse(get("/fapi/v3/account", now), get("/fapi/v3/positionRisk", now))
        return account.also { cached = now to it }
    }

    /** 종목 하나의 최근 7일 체결 내역(주문별로 합침, 최신 먼저). 화면에서 펼칠 때만 부른다. */
    fun trades(symbol: String): List<BinanceTrade> {
        check(configured) { "바이낸스 키가 설정되지 않았습니다" }
        require(SYMBOL.matches(symbol)) { "종목 이름이 올바르지 않습니다: $symbol" }
        return BinanceTrade.parse(get("/fapi/v1/userTrades", clock.instant(), "symbol=$symbol&limit=$TRADE_LIMIT&"))
    }

    /** 종목의 유지 증거금 구간. 거의 바뀌지 않아 [BRACKET_TTL] 동안 다시 쓴다(계산 창이 열려 있으면 1초마다 필요하다). */
    fun maintenanceBrackets(symbol: String): BinanceMaintenanceBrackets {
        check(configured) { "바이낸스 키가 설정되지 않았습니다" }
        require(SYMBOL.matches(symbol)) { "종목 이름이 올바르지 않습니다: $symbol" }
        val now = clock.instant()
        brackets[symbol]?.let { (at, value) -> if (Duration.between(at, now) < BRACKET_TTL) return value }
        return BinanceMaintenanceBrackets.parse(get("/fapi/v1/leverageBracket", now, "symbol=$symbol&"))
            .also { brackets[symbol] = now to it }
    }

    private fun get(
        path: String,
        now: Instant,
        params: String = "",
    ): JsonNode {
        val query = "${params}recvWindow=$RECV_WINDOW&timestamp=${now.toEpochMilli()}"
        val request =
            HttpRequest.newBuilder(URI.create("${properties.baseUrl}$path?$query&signature=${sign(query)}"))
                .timeout(Duration.ofSeconds(10))
                .header("X-MBX-APIKEY", properties.apiKey)
                .GET()
                .build()
        val response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
        val body = mapper.readTree(response.body())
        // 실패 응답은 {"code":..,"msg":..} 형태다. 키·서명은 응답에 실리지 않는다.
        check(response.statusCode() == 200) { "바이낸스 $path HTTP ${response.statusCode()}: ${body.path("msg").asText(body.toString())}" }
        return body
    }

    internal fun sign(query: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(properties.apiSecret.toByteArray(StandardCharsets.UTF_8), "HmacSHA256"))
        return mac.doFinal(query.toByteArray(StandardCharsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }

    private companion object {
        const val RECV_WINDOW = 10_000
        const val TRADE_LIMIT = 1000
        val SYMBOL = Regex("^[A-Z0-9]{2,30}$")
        val TTL: Duration = Duration.ofSeconds(1)
        val BRACKET_TTL: Duration = Duration.ofHours(1)
    }
}
