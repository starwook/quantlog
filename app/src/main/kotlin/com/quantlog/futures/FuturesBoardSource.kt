package com.quantlog.futures

import com.fasterxml.jackson.core.type.TypeReference
import com.fasterxml.jackson.databind.ObjectMapper
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import mu.KotlinLogging
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.LocalDateTime

private val log = KotlinLogging.logger {}

/**
 * 화면에 보여줄 코스피200 선물 전광판. [stale] 이면 한투가 지금 빈 목록을 주거나 조회에 실패해서
 * [at] 에 마지막으로 받은 값을 멈춘 채 보여주는 것이다. [error] 는 조회 실패 메시지.
 */
data class FuturesBoard(
    val rows: List<Map<String, String>>,
    val at: LocalDateTime?,
    val stale: Boolean,
    val error: String? = null,
) {
    /** 첫 행(가장 가까운 월물)의 종목코드. */
    val nearestCode: String? get() = rows.firstOrNull()?.get("futs_shrn_iscd")?.takeIf { it.isNotBlank() }
}

/**
 * 한투 선물 전광판(`display-board-futures`)을 부르고, 비지 않은 응답은 DB 에 한 벌 남긴다.
 * 한투는 야간장이 끝난 뒤 정규장 전(06:00~08:45)에 정상 코드로 빈 목록을 주는데(2026-11-18 실측),
 * 그때도 화면이 비지 않게 마지막으로 받은 전광판을 멈춘 채 돌려준다. 앱을 다시 띄워도 남도록 메모리가 아니라 DB 에 둔다.
 *
 * 동기화 불일치 보고 불필요: 외부 값과 우리 값을 비교해 맞추는 일이 아니라 마지막 응답을 보관하는 것이다.
 */
@Component
class FuturesBoardSource(
    private val client: FuturesOptionsClient,
    private val repository: FuturesBoardSnapshotRepository,
    private val mapper: ObjectMapper,
    private val clock: Clock,
) {
    /** [fallbackCode] 는 전광판이 비고 저장본도 없을 때(처음 배포 직후 등) 현재가 조회로 한 줄이라도 채울 종목이다. */
    @Transactional
    fun board(fallbackCode: String? = null): FuturesBoard {
        val live =
            runCatching { client.futuresBoard() }
                .onFailure { log.warn { "[선물옵션] 선물 전광판 조회 실패: ${it.message}" } }
        live.getOrNull()?.takeIf { it.isNotEmpty() }?.let { rows ->
            val now = LocalDateTime.now(clock)
            val json = mapper.writeValueAsString(rows)
            repository.findById(FuturesBoardSnapshot.ID).orElse(null)?.update(json, now)
                ?: repository.save(FuturesBoardSnapshot(json = json, savedAt = now))
            return FuturesBoard(rows, now, stale = false)
        }
        val error = live.exceptionOrNull()?.message
        val last = repository.findById(FuturesBoardSnapshot.ID).orElse(null)
        return if (last == null) {
            val row = fallbackCode?.let { code -> runCatching { client.quoteRow(code) }.getOrNull() }
            if (row == null) {
                FuturesBoard(
                    emptyList(),
                    null,
                    stale = false,
                    error = error,
                )
            } else {
                FuturesBoard(listOf(row), null, stale = true, error = error)
            }
        } else {
            FuturesBoard(mapper.readValue(last.json, ROWS), last.savedAt, stale = true, error = error)
        }
    }

    private companion object {
        val ROWS = object : TypeReference<List<Map<String, String>>>() {}
    }
}

/** 마지막으로 받은 비지 않은 선물 전광판 한 벌(행 하나만 쓴다). 앱만 쓰는 테이블이다. */
@Entity
@Table(name = "futures_board_snapshot")
class FuturesBoardSnapshot(
    @Id
    val id: Long = ID,
    @Column(nullable = false, columnDefinition = "TEXT")
    var json: String,
    @Column(name = "saved_at", nullable = false)
    var savedAt: LocalDateTime,
) {
    fun update(
        json: String,
        at: LocalDateTime,
    ) {
        this.json = json
        this.savedAt = at
    }

    companion object {
        const val ID = 1L
    }
}

interface FuturesBoardSnapshotRepository : JpaRepository<FuturesBoardSnapshot, Long>
