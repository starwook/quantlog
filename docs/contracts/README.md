# 게이트웨이 ↔ 앱 계약

게이트웨이(`gateway`)와 앱(`app`)은 코드를 공유하지 않는다. 합의한 것은 이 한 장뿐이다. 설계 이유·원칙은 [../서버-분리.md](../서버-분리.md).
**게이트웨이는 한투(KIS)에서 받은 것을 해석하지 않고 원문 그대로 전달하거나 저장한다.** 내용(필드 이름·응답 형식)은 한투 공식 문서([../kis-api/](../kis-api/))를 따르고, 해석은 앱이 한다 —
그래서 한투 쪽 형식이 바뀌어도 앱만 고친다. 이 계약에는 "통로" 형식만 적는다. **추가만 하고 삭제·의미 변경은 하지 않는다**(게이트웨이를 다시 띄울 일을 만들지 않으려고).

계약 버전: **2**(`gateway_instance.contract_version`, 앱의 `APP_CONTRACT_VERSION`). 2(2026-10-08): 데이터를 초기화하면서 한 번 예외로 형식을 바꿨다 — 해석한 컬럼·API 를 원문 통로로
(`broker_fill`→`kis_broker_fill`, `broker_balance`(+meta)→`kis_balance`, `minute_candle` 쓰기→`kis_minute_chart`, `broker_order`→`kis_order`, 전용 REST API→`/api/kis/**`, 스트림 `tick`·`candle`→`raw`). 배포 전이라 버전은 그대로 2.

선언 위치: 게이트웨이 `com.quantlog.gateway.record.*`·`lease.*`·`api.*`, 앱 `com.quantlog.gatewayclient.*`·`com.quantlog.broker.Kis*`. 형식을 바꿀 때는 양쪽 테스트(`KisPassthroughApiTest`/`GatewayClientTest`, `GatewayStreamClientTest`)를 같이 고친다.

## 1. 한투 REST 통로 (앱 → 게이트웨이, HTTP)
베이스 `http://gateway:8081`. 공유 토큰 헤더 `X-Gateway-Token`(게이트웨이에 토큰이 설정돼 있으면 필수, 틀리면 401). 사설망에서만 바인딩한다.

`GET|POST /api/kis/<한투 경로>` — 예: `GET /api/kis/uapi/domestic-stock/v1/quotations/inquire-price?FID_INPUT_ISCD=005930`. 경로는 `/uapi/` 로 시작하는 한투 경로만 받는다(아니면 422).

| | 요청 | 응답 |
|---|---|---|
| 형식 | 한투 문서 그대로 — GET 은 쿼리, POST 는 JSON 본문(문자열 값) | **한투가 준 HTTP 상태·본문(JSON 원문)·`tr_cont` 헤더 그대로** (오류 `rt_cd`≠0 도 그대로) |
| 헤더 | `tr_id`(필수, 한투 TR ID) · `tr_cont`(연속조회, 첫 쪽은 생략, 다음 쪽은 `N`) · `X-Call-Priority: urgent`(즉발) · `X-Request-Id`(주문·취소) | `tr_cont`(M·F 면 다음 쪽 있음) |

게이트웨이가 하는 일(해석 아님): ① 토큰 발급·갱신 ② 호출 간격 제한과 우선순위(`urgent` 는 대기열에서 먼저) ③ 초당 한도 초과(EGW00201/EGW00215) 한 번 재시도, 그래도 오류면 그 응답 그대로
④ **계좌번호 끼우기** — 앱은 계좌번호를 모른다(시크릿). 계좌가 필요한 TR(`?TTC8434R` 잔고, `8908R` 매수가능, `0012U`·`0011U` 주문, `0013U` 취소, `0081R` 당일 체결조회; `?` 는 모의 V·실전 T)에는 `CANO`·`ACNT_PRDT_CD` 를 게이트웨이가 넣고, 앱이 보낸 값은 덮어쓴다.

앱은 응답에 `rt_cd` 가 있으면 한투 응답으로, 없으면 게이트웨이 오류로 읽는다.

**게이트웨이 오류 `{error, code}`** (한투 응답이 아닌 것)
| 상태 | code | 뜻 |
|---|---|---|
| 502 | null | 한투 호출 재시도 초과 등 |
| 502 | `PREVIOUS_FAILED` | 같은 요청 ID 가 이미 실패(응답을 못 받음)로 기록됨 |
| 409 | `RESULT_UNKNOWN` | 같은 요청 ID 가 "보내는 중"인 채 결과를 모름 — 앱이 당일 주문조회로 확정 |
| 422 | `INVALID` | 경로·`tr_id` 오류 |
| 401 | — | 토큰 불일치 |

### 멱등 (주문·취소)
앱이 주문·취소마다 새 `X-Request-Id` 를 붙인다. 게이트웨이는 한투 호출 **전에** `kis_order` 에 SENDING 으로 기록하고, 응답을 받으면 DONE 과 함께 **응답 원문**을 저장한다(한투가 거절해도 응답이라 DONE).
같은 ID 가 다시 오면 저장된 응답을 돌려주고 또 보내지 않는다. SENDING 인 채면 409 `RESULT_UNKNOWN`, 응답을 못 받고 실패했으면 502 `PREVIOUS_FAILED`.
응답을 못 받았으면 앱은 새 ID 로 재주문하지 말고 같은 ID 로 다시 묻거나 당일 체결조회로 확정한다.

### 게이트웨이 전용 (한투가 아님)
| 메서드 경로 | 응답 |
|---|---|
| `POST /api/watch/refresh` | `{liveSymbols: [..]}` — `watch_symbol` 을 다시 읽어 실시간 구독을 즉시 맞춘다. 실패해도 게이트웨이가 10초 주기로 같은 일을 한다 |
| `GET /api/health` | `{instanceId, startedAt, contractVersion, kisCredentials, wsConnected, wsConnectedAt, liveSymbols, now}` |

## 2. 웹소켓 스트림 `/stream` (게이트웨이 → 앱)
`ws://gateway:8081/stream`, 연결 시 헤더 `X-Gateway-Token`. 앱은 아무것도 보내지 않는다. 모든 메시지는 `{"type": ..., ...}` JSON. 앱은 3초마다 연결을 확인해 다시 붙고, 20초 넘게 메시지(ping 포함)가 없으면 끊고 다시 붙는다.

| type | 필드 | 설명 |
|---|---|---|
| `hello` | `instanceId, startedAt, contractVersion` | 연결 직후 한 번 |
| `ping` | `at` | 5초마다 |
| `raw` | `data` | 한투 실시간 시세 메시지 원문 한 건(`0|H0STCNT0|001|...`). 해석(틱·분봉·최신가)은 앱이 한투 문서대로. 묶지 않고 모두 보내되, 느린 앱이면 새 시세를 버린다(연결 대기 5000건 초과) |
| `fill` | `id` | `kis_broker_fill` 에 새 행(id) — 빠른 알림일 뿐 정본은 DB |
| `balance` | `id` | `kis_balance` 에 새 행(id) — 위와 같음 |
| `kis_ws` | `fillNoticeLive, at, downSince` | 한투 실시간 연결로 **체결통보를 받을 수 있는 상태**가 바뀔 때마다(2026-10-14 추가). `fillNoticeLive=true` 는 연결이 붙고 체결통보(`H0STCNI9`) 구독 성공 응답까지 받은 때, `false` 는 끊김·에러·접속키 무효. `downSince` 는 그 끊김이 처음 시작된 시각(다시 붙었을 때도 실린다). 새로 붙은 앱에는 `hello` 뒤에 지금 상태를 한 번 보낸다(게이트웨이가 아직 한 번도 상태를 몰랐으면 안 보냄). 끊긴 동안의 체결통보는 한투가 다시 보내지 않는다 — 앱이 체결조회로 맞춘다 |

## 3. 공유 DB 테이블
같은 MySQL(`quantlog`)을 쓴다. 컬럼은 **추가만** 한다. 쓰는 쪽만 값을 바꾼다(앱의 읽기 전용 엔티티는 `@Immutable`). 한투 원문을 담는 테이블은 `kis_` 로 시작한다.

| 테이블 | 쓰는 쪽 → 읽는 쪽 | 내용 |
|---|---|---|
| `kis_broker_fill` | 게이트웨이 → 앱 | 체결통보 원장(append-only). `id, received_at, tr_id, body` — `body` 는 한투 실시간 체결통보를 복호화한 `^` 구분 원문 한 건(헤더 건수로 나눈 것). 고객 ID·계좌번호·계좌명 칸(0·1·17번)만 비운다. 앱 `KisFillNoticeParser`(docs/kis-api/field-reference.md 3절) |
| `kis_balance` | 게이트웨이 → 앱 | 잔고조회(VTTC8434R) 응답 원문, 회차마다 한 줄. `id, fetched_at(한투 호출 **전** 시각), received_at, body`. 앱은 가장 큰 id 한 줄만 쓴다. 하루 지난 줄은 **앱이** 지운다(가장 큰 id 한 줄은 남김, 앱 `GatewayRawPruner`). 앱 `KisBalanceParser` |
| `kis_minute_chart` | 게이트웨이 → 앱 | 당일분봉조회(FHKST03010200) 응답 원문. `id, market, symbol, received_at, body`(종목마다 한 번 받을 때 한 줄, 직전과 같은 본문은 건너뜀). 하루 지난 줄은 **앱이** 지운다(앱이 이미 읽은 줄만, 앱 `GatewayRawPruner`). 앱 `KisMinuteChartParser` 가 자기 `minute_candle` 에 넣는다 |
| `kis_order` | 게이트웨이 → (게이트웨이) | 주문·취소 요청·응답 원문과 멱등. `request_id`(유일), `tr_id, path, request_body, status`(SENDING/DONE/FAILED), `http_status, response_body, error` |
| `gateway_instance` | 게이트웨이 → 앱 | 1행. 단일 실행 임대(`instance_id, lease_until`)와 하트비트(`heartbeat_at, ws_connected_at, live_symbols, contract_version`) |
| `watch_symbol` | **앱** → 게이트웨이 | 구독·분봉 수집 종목의 **원본**(관심종목 전체. 보유 종목은 모두 여기 있다 — 앱이 보유 중인 종목의 삭제를 막는다). `market, symbol, etf`. 앱 `symbol_strategy.watch_symbol_id` 가 이 행을 외래키로 가리키고, 종목 추가·삭제는 같은 트랜잭션에서 둘을 함께 바꾼 뒤 `POST /api/watch/refresh` 로 알린다. **`market=NIGHT_FUTURES` 행(2026-10-14 추가)은 주식이 아니라 야간선물 종목코드**(예 `A01612`)로, 게이트웨이가 `H0MFCNT0`(야간)·`H0IFCNT0`(주간) 두 TR 로 구독해 체결 원문을 `raw` 로 흘린다(앱 `NightFuturesWatch` 가 가장 가까운 월물 한 개를 써 준다) |
| `minute_candle` | **앱만** | 분봉. 앱이 실시간 시세로 만든 것과 `kis_minute_chart` 에서 푼 것이 함께 들어간다(게이트웨이는 쓰지 않는다) |
| `market_tick` | **앱만** (다른 프로젝트가 읽는다) | 실시간 체결 틱 원장(2026-12-20). `id, kind(STOCK/FUTURES), symbol, traded_at, price, volume` — 앱 `tick/TickRecorder` 가 시세 원문(`raw`)의 `H0STCNT0`·`H0IFCNT0`·`H0MFCNT0` 체결에서 뽑아 넣는다. **지우지 않는다(영구 보관)**, 칸은 추가만. 같은 초 안의 순서는 `id` 순. 앱이 내려가 있던 동안은 빈다 |
| `paper_order` | 앱만 | 모킹 체결(`QUANTLOG_BROKER_TYPE=paper`) 기록 |
| `futures_board_snapshot` | 앱만 | 마지막으로 받은 비지 않은 코스피200 선물 전광판 한 벌(JSON 한 행). 한투가 06:00~08:45 에 빈 목록을 줄 때 화면이 이걸 멈춘 채 보여준다. 게이트웨이는 모른다 |
| `option_open_interest` | 앱만 | 코스피200 옵션 매물대 저장본(하루 한 번, 날짜·월물·행사가별 콜/풋 미결제약정). 게이트웨이는 모른다 — `docs/kis-api/futures-options.md` |
| `gateway_log` | 게이트웨이 → 앱 | 게이트웨이의 WARN 이상 로그 **원본**(append-only, 묶지 않음). `id, logged_at, level, logger, message, exception_class, exception_message, stack_trace`. 앱 `GatewayLogProjector` 가 읽어 자기 `error_log` 에 묶어 넣고 웹훅으로 알린다. 14일 지난 줄은 **앱이** 지운다(앱이 이미 읽은 줄만, 앱 `GatewayRawPruner`) |
| `gateway_start` | **앱만** | 게이트웨이가 새로 뜬 기록, 인스턴스마다 한 줄(2026-10-14). `instance_id`(유일), `started_at`(= `gateway_instance.started_at`), `previous_heartbeat_at`(앱이 직전 인스턴스에서 마지막으로 본 하트비트, 모르면 null), `detected_at`. 앱 `GatewayStartRecorder` 가 `gateway_instance.instance_id` 가 처음 보는 값일 때 쓴다(/errors 화면). 게이트웨이는 모른다 |
| `error_log` | **앱만** | 앱의 WARN 이상 로그와 `gateway_log` 에서 옮겨 온 줄을 같은 종류끼리 묶은 것(/errors 화면) |
| `order_fill` | **앱만** | 주문별 체결 합계(2026-10-14). `trade_date, market, order_no`(유일) · 체결통보 합계 `notice_quantity/amount` · 한투 체결조회 누적 `inquiry_quantity/amount` · `settled`(체결조회가 남은 수량 0 확인) — 앱이 보는 체결은 두 출처 중 수량이 큰 쪽. 게이트웨이는 모른다 |
| `sync_event` | **앱만** | 동기화·연결 사건 기록(추가만, 2026-10-14). `occurred_at, kind, subject, detail` — 한투 끊김·재연결, 거래 정지·재개, 동기화 불일치, 체결조회 실패 (/errors) |
| `broker_projection_cursor` | 앱 → 앱 | 앱이 원장을 어디까지 처리했는지(`kis_broker_fill`·`kis_balance`·`kis_minute_chart`·`gateway_log` = 각 테이블의 마지막 처리 id) |

옛 형식(`broker_fill`, `trade_fill`, `broker_balance`, `broker_balance_meta`, `broker_order`)과 옛 커서 행(`fill`, `balance`)은 쓰지 않는다 — 데이터 초기화 때 지운다.
