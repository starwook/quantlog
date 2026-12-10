package com.quantlog.futures

import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.jupiter.api.Test
import org.mockito.ArgumentCaptor
import org.mockito.Mockito
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Optional
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FuturesBoardSourceTest {
    private val client = Mockito.mock(FuturesOptionsClient::class.java)
    private val repository = Mockito.mock(FuturesBoardSnapshotRepository::class.java)
    private val mapper = ObjectMapper()
    private val clock = Clock.fixed(Instant.parse("2026-12-10T20:59:00Z"), ZoneId.of("Asia/Seoul"))
    private val source = FuturesBoardSource(client, repository, mapper, clock)

    private val rows = listOf(mapOf("futs_shrn_iscd" to "A01703", "hts_kor_isnm" to "F 202703", "futs_prpr" to "870.10"))
    private val savedAt = LocalDateTime.of(2026, 12, 11, 5, 59)

    private fun saved() = FuturesBoardSnapshot(json = mapper.writeValueAsString(rows), savedAt = savedAt)

    @Test
    fun `비지 않은 전광판은 저장하고 그대로 보여준다`() {
        Mockito.`when`(client.futuresBoard()).thenReturn(rows)
        Mockito.`when`(repository.findById(FuturesBoardSnapshot.ID)).thenReturn(Optional.empty())
        Mockito.`when`(repository.save(Mockito.any(FuturesBoardSnapshot::class.java))).thenAnswer { it.arguments[0] }

        val board = source.board()

        assertFalse(board.stale)
        assertEquals(rows, board.rows)
        val captor = ArgumentCaptor.forClass(FuturesBoardSnapshot::class.java)
        Mockito.verify(repository).save(captor.capture())
        assertEquals(LocalDateTime.of(2026, 12, 11, 5, 59), captor.value.savedAt)
    }

    @Test
    fun `저장본이 있으면 새 전광판으로 덮어쓴다`() {
        val snapshot = FuturesBoardSnapshot(json = "[]", savedAt = savedAt.minusDays(1))
        Mockito.`when`(client.futuresBoard()).thenReturn(rows)
        Mockito.`when`(repository.findById(FuturesBoardSnapshot.ID)).thenReturn(Optional.of(snapshot))

        source.board()

        assertEquals(mapper.writeValueAsString(rows), snapshot.json)
        assertEquals(savedAt, snapshot.savedAt)
    }

    /** 한투는 06:00~08:45 에 정상 코드로 빈 목록을 준다(2026-11-18 실측). 그때도 화면은 비지 않는다. */
    @Test
    fun `한투가 빈 목록을 주면 마지막 전광판을 멈춘 채 보여준다`() {
        Mockito.`when`(client.futuresBoard()).thenReturn(emptyList())
        Mockito.`when`(repository.findById(FuturesBoardSnapshot.ID)).thenReturn(Optional.of(saved()))

        val board = source.board()

        assertTrue(board.stale)
        assertEquals(rows, board.rows)
        assertEquals(savedAt, board.at)
        assertEquals("A01703", board.nearestCode)
        Mockito.verify(repository, Mockito.never()).save(Mockito.any(FuturesBoardSnapshot::class.java))
    }

    @Test
    fun `조회가 실패해도 마지막 전광판과 오류를 같이 준다`() {
        Mockito.`when`(client.futuresBoard()).thenThrow(IllegalStateException("한투 오류"))
        Mockito.`when`(repository.findById(FuturesBoardSnapshot.ID)).thenReturn(Optional.of(saved()))

        val board = source.board()

        assertTrue(board.stale)
        assertEquals(rows, board.rows)
        assertEquals("한투 오류", board.error)
    }

    @Test
    fun `저장본도 없으면 빈 전광판이다`() {
        Mockito.`when`(client.futuresBoard()).thenReturn(emptyList())
        Mockito.`when`(repository.findById(FuturesBoardSnapshot.ID)).thenReturn(Optional.empty())

        val board = source.board()

        assertTrue(board.rows.isEmpty())
        assertNull(board.at)
    }

    @Test
    fun `저장본이 없으면 현재가 조회로 가장 가까운 월물 한 줄을 채운다`() {
        Mockito.`when`(client.futuresBoard()).thenReturn(emptyList())
        Mockito.`when`(repository.findById(FuturesBoardSnapshot.ID)).thenReturn(Optional.empty())
        Mockito.`when`(client.quoteRow("A01703")).thenReturn(rows.single())

        val board = source.board("A01703")

        assertTrue(board.stale)
        assertEquals(rows, board.rows)
        assertNull(board.at)
    }
}
