# 바이낸스 USDⓈ-M 선물 API (조회만)

quantlog 는 바이낸스 선물 계좌의 **잔고만 조회**해 `바이낸스` 화면(사이트 첫 화면)에 띄운다. 주문은 내지 않는다.
사양은 추측하지 말고 여기서 확인한다. 바뀌면 기존 내용은 지우지 말고 "정정"으로 남긴다.

## 확인 이력

| 날짜 | 확인 수준 | 내용 |
|---|---|---|
| 2026-12-21 | 공식 문서 | Account Information V3, Futures Account Balance V3, General Info 페이지 |
| 2026-12-22 | 실측 | 조회 전용 키(Enable Reading 만)로 `GET /fapi/v3/account` HTTP 200. 최상위 필드 목록이 아래와 같고, 실제 값에서도 지갑 잔고 + 미실현 손익 = `totalMarginBalance` 였다. 한 번 부른 뒤 `X-MBX-USED-WEIGHT-1M` = 5 |

공식 문서:
- https://developers.binance.com/docs/derivatives/usds-margined-futures/account/rest-api/Account-Information-V3
- https://developers.binance.com/docs/derivatives/usds-margined-futures/account/rest-api/Futures-Account-Balance-V3
- https://developers.binance.com/docs/derivatives/usds-margined-futures/general-info

## 공통 (General Info)

- 운영 주소: `https://fapi.binance.com`
- 서명: `X-MBX-APIKEY` 헤더에 API 키, 쿼리 문자열 전체를 시크릿으로 **HMAC SHA256** 한 hex 값을 `signature` 로 쿼리 맨 끝에 붙인다.
- `timestamp`(ms) 필수. `recvWindow` 기본 5000, 최대 60000. 서버 시각과 `serverTime - timestamp <= recvWindow` 이어야 한다(서버 시계가 어긋나면 거절).
- 호출 한도는 **API 키가 아니라 IP 기준**. 분당 가중치 수치는 문서 본문에 없고 `/fapi/v1/exchangeInfo` 의 `rateLimits` 에 있다. 쓴 양은 응답 헤더 `X-MBX-USED-WEIGHT-1M` 류로 온다.
- 한도 초과: HTTP **429**. 429 뒤에도 계속 부르면 **418**(IP 자동 차단, 2분~3일). 403 은 WAF 차단.
- 아래 두 조회는 `USER_DATA`(서명 필요) 종류. API 키 IP 화이트리스트에 대해서는 이 페이지들에 언급이 없다 — 키 발급 화면에서 정한다.

## 계좌 정보 V3 — `GET /fapi/v3/account` (가중치 5) ← quantlog 가 쓰는 것

파라미터: `timestamp`(필수), `recvWindow`(선택), `signature`.

최상위 필드: `totalInitialMargin`, `totalMaintMargin`, `totalWalletBalance`, `totalUnrealizedProfit`, `totalMarginBalance`,
`totalPositionInitialMargin`, `totalOpenOrderInitialMargin`, `totalCrossWalletBalance`, `totalCrossUnPnl`, `availableBalance`,
`maxWithdrawAmount`, `assets`(배열), `positions`(배열). 숫자는 모두 **문자열**로 온다.

- 값은 단일 자산 모드면 USDT, 멀티 자산 모드면 USD 기준(문서 설명).
- `totalMarginBalance = totalWalletBalance + totalUnrealizedProfit` 라는 식은 문서에 **적혀 있지 않다**(예시 값이 맞아떨어질 뿐). 그래서 화면은 계산하지 않고 `totalMarginBalance` 를 그대로 쓴다.

`assets[]`: `asset`, `walletBalance`, `unrealizedProfit`, `marginBalance`, `maintMargin`, `initialMargin`, `positionInitialMargin`,
`openOrderInitialMargin`, `crossWalletBalance`, `crossUnPnl`, `availableBalance`, `maxWithdrawAmount`, `updateTime`.

`positions[]`(포지션·미체결 주문이 있는 심볼만): `symbol`, `positionSide`, `positionAmt`, `unrealizedProfit`, `isolatedMargin`,
`notional`, `isolatedWallet`, `initialMargin`, `maintMargin`, `updateTime`. (V3 에는 진입가·레버리지 필드가 없다)

## 포지션 위험 V3 — `GET /fapi/v3/positionRisk` ← quantlog 가 포지션 표에 쓰는 것

2026-12-22 실측으로 확인(공식 문서는 따로 읽지 않음). 파라미터는 계좌 정보 V3 와 같다(`timestamp`, `recvWindow`, `signature`, 선택 `symbol`).
응답은 **포지션이 있는 심볼만** 담은 배열이다. 원소 필드(실측):
`symbol`, `positionSide`, `positionAmt`, `entryPrice`, `breakEvenPrice`, `markPrice`, `unRealizedProfit`(대문자 R), `liquidationPrice`,
`isolatedMargin`, `notional`, `marginAsset`, `isolatedWallet`, `initialMargin`, `maintMargin`, `positionInitialMargin`,
`openOrderInitialMargin`, `adl`, `bidNotional`, `askNotional`, `updateTime`.

- 실측해 보니 모든 포지션에서 `notional = positionAmt × markPrice` 였다(숏이면 음수). 그래서 화면의 **평가금**(수량 × 현재가)으로 `notional` 의 절댓값을 쓴다.
- `liquidationPrice` 는 교차 증거금이면 계좌 전체 잔고에 따라 바뀐다. 청산 위험이 없으면 `"0"` 이 오는 것으로 알려져 있지만 실측으로는 확인하지 않았다. 화면은 0 이면 `-` 로 보인다.
- 가중치는 문서로 확인하지 않았다. 계좌 정보와 함께 부른 뒤 `X-MBX-USED-WEIGHT-1M` 값이 늘어난 것만 봤다.

## 체결 내역 — `GET /fapi/v1/userTrades?symbol=&limit=` ← 종목 카드 "체결내역"

2026-12-22 실측(공식 문서 미확인). 종목마다 따로 불러야 한다(`symbol` 필수). `startTime` 없이 부르면 **최근 7일**만 온다. `limit` 최대 1000.
가중치: 한 번 부르자 `X-MBX-USED-WEIGHT-1M` 5 → 10 증가(= 5).
원소 필드: `symbol`, `id`(체결 id), `orderId`, `side`(BUY/SELL), `price`, `qty`, `quoteQty`(= price × qty), `realizedPnl`, `commission`, `commissionAsset`, `time`(ms), `positionSide`, `buyer`, `maker`, `pair`, `baseQty`, `marginAsset`. 숫자는 문자열.

- 체결 조각마다 한 줄이 온다. 화면은 토스 주문내역처럼 **같은 `orderId` 를 합쳐 주문 한 줄**로 보여 준다(수량·금액·실현손익·수수료 합, 평균가 = 금액 합 ÷ 수량 합).
- 화면은 1초 주기로 부르지 않고, 사용자가 종목 카드의 "체결내역"을 펼칠 때만 한 번 부른다.

## 잔고 V3 — `GET /fapi/v3/balance` (가중치 5) — 지금은 안 씀

응답은 배열. 원소 필드: `accountAlias`, `asset`, `balance`, `crossWalletBalance`, `crossUnPnl`, `availableBalance`,
`maxWithdrawAmount`, `marginAvailable`, `updateTime`.

## quantlog 에서의 뜻 (화면 용어)

| 화면 | 필드 | 뜻 |
|---|---|---|
| **총 평가금** | 종목별 `notional` 절댓값(수량 × 현재가) 합 | 레버리지 건 포지션이 시장에서 얼마짜리인지. 2026-12-22 정정: 처음엔 잔고(`totalMarginBalance − 주문 대기`)를 총 평가금이라 불렀는데 사용자가 "평가금은 주가 × 수량, 증거금 무관"이라고 바로잡음 |
| 내 잔고 | `totalMarginBalance` (= 지갑 잔고 + 미실현 손익) | 지금 다 정리하면 받는 돈. 2026-12-22 추가 |
| 실제 레버리지 | 총 평가금 ÷ `totalMarginBalance` | 계좌 전체로 몇 배 노출됐나. 2026-12-22 추가 |
| 종목 실제 레버리지 | `|notional| ÷ (isolatedWallet + unRealizedProfit)` | 격리만. 증거금을 더 넣었거나 수익이 나면 설정 배수보다 낮다. 교차는 표시 안 함. 2026-12-22 추가 |
| ~~1% 움직이면~~ | 총 평가금 × 1% | 2026-12-22 넣었다가 같은 날 뺌: 롱·숏이 섞이면 서로 상쇄돼 틀린 값이 된다(사용자 결정) |
| 평가손익 | `totalUnrealizedProfit` | 열린 포지션의 손익. 실현 손익은 이미 지갑 잔고에 들어가 있어 따로 보이지 않는다 |
| 수익률 | 평가손익 ÷ 증거금 | 계좌 전체 ROI |
| 증거금 (요약 카드) | 포지션별 증거금 합계(2026-12-22 "투자 원금"에서 개명. 격리 `isolatedWallet`, 교차 `positionInitialMargin`) | 주식의 매입금액 자리 |
| 주문 가능 | `availableBalance` | 새 주문에 쓸 수 있는 남은 돈 |
| 주문 대기 | `totalOpenOrderInitialMargin` | 미체결 주문에 잡힌 돈. 2026-12-22 실측: 지갑 3,626 = 증거금 2,837 + 주문 대기 789 + 주문 가능 0.01 로 맞았다. 처음엔 `지갑 − 증거금 − 주문 가능`으로 계산했는데 교차 포지션의 미실현 손익이 섞이면 어긋나서 필드를 그대로 쓰게 바꿨다(2026-12-22 점검) |
| (안 씀) `totalInitialMargin` | | 현재가 기준 포지션 증거금 + 미체결 주문 증거금이라 실제 넣은 돈과 달라 헷갈려서 화면에서 뺐다(2026-12-22 정정). 지갑 잔고를 "예수금"이라 부른 것도 정정 |
| 종목 평가금 | `positionRisk[].notional` 절댓값 | 수량 × 현재가(마크 가격). 증거금과 무관. 합이 총 평가금 |
| 현재가 / 진입가 / 청산가 | `markPrice` / `entryPrice` / `liquidationPrice` | 청산가 0 이면 `-` |
| 현재가 밑 "오늘 -N%" | (`markPrice` − 오늘 시가) ÷ 오늘 시가 | 2026-12-23 사용자 요청. 시가 = `GET /fapi/v1/klines?interval=1d` 의 오늘 봉(실측: 키 없이 됨, 원소 `[시작 시각, 시가, ...]`, UTC 0시 = 한국 시간 09:00 시작). 종목마다 하루 한 번만 부른다. 바이낸스 앱의 24시간 등락률(`ticker/24hr`)과는 기준이 달라 값이 다르다 |

## 원화 환산 — 업비트 `GET https://api.upbit.com/v1/ticker?markets=KRW-USDT` (키 없음)

화면의 "≈ 원" 값은 업비트에서 USDT 가 원화로 마지막에 거래된 가격(`trade_price`)을 곱한 것이다. 은행 환율이 아니라 국내 거래소 가격이라 김치 프리미엄이 섞여 있다("대충 원화로 얼마" 용도, 2026-12-22 사용자 요청).

- 2026-12-22 실측: HTTP 200. 응답은 배열이고, 원소에 `market`, `trade_price`(숫자, 예: 1355.0), `trade_timestamp` 등이 있다.
- 응답 헤더 `remaining-req: group=ticker; min=600; sec=9` → 한 번 부른 뒤 초당 9번 남음(초당 10번, 분당 600번). 1초 동안은 받은 값을 다시 써서 초당 1번만 부른다.
- 업비트 조회가 실패해도 바이낸스 값은 그대로 보이고, 원화 줄만 빠진다.

## 갱신 주기 (2026-12-22 사용자: 한도 안에서 최대한 짧게)

화면은 **1초마다** 다시 읽고, 서버도 1초 동안은 받은 값을 다시 써서 탭을 여러 개 열어도 호출이 늘지 않는다.

- 바이낸스: `GET /fapi/v1/exchangeInfo` 의 `rateLimits` 를 2026-12-22 실측 → `REQUEST_WEIGHT` **분당 2400**(IP 기준). 한 번 갱신에 계좌 정보(5) + 포지션 위험(가중치 문서 확인 안 함, 5로 잡음) ≈ 10 → 1초 주기면 분당 약 600, 한도의 25%.
- 업비트: 초당 10번, 분당 600번(응답 헤더 `remaining-req` 실측) → 1초 주기면 분당 60번.
- 더 짧게(1초 미만) 하려면 폴링 대신 웹소켓(바이낸스 유저 데이터 스트림)으로 바꿔야 한다 — 지금은 안 함.

## 포지션 카드 (2026-12-22 바이낸스 앱 화면과 대조해 확인)

사용자가 보낸 바이낸스 앱 포지션 화면(NVDAUSDT·SOXLUSDT, 격리 10배)의 숫자와 같은 시각의 `positionRisk` 응답을 대조해 아래 식을 확인했다.

| 화면 | 식 | 대조 |
|---|---|---|
| ROI | `unRealizedProfit ÷ positionInitialMargin × 100` | 앱 +22.92 / 141.61 = 16.19% 와 일치. (`initialMargin` 은 미체결 주문 증거금 `openOrderInitialMargin` 까지 더해져 분모로 쓰면 틀린다) |
| 레버리지 | `notional ÷ positionInitialMargin` | 두 포지션 모두 10.00 |
| 증거금 | 격리: `isolatedWallet` / 교차: `positionInitialMargin` | 앱 Margin 138.68·311.89 = `isolatedWallet` |
| 증거금 비율 | 격리: `maintMargin ÷ (isolatedWallet + unRealizedProfit)` | 앱 8.75%·9.96% 와 0.02%p 안쪽(시각 차이). 교차는 계좌 전체 기준이라 안 보여 준다 |
| 청산까지 | `(liquidationPrice − markPrice) ÷ markPrice` | 2026-12-22 화면의 증거금 비율 칸을 이것으로 바꿨다(증거금 비율은 종목마다 유지율이 달라 비교가 안 됨, 아래 "유지 증거금율 구간"). 롱은 음수 |
| 격리 여부 | `isolatedWallet ≠ 0` | V3 응답에는 `marginType`·`leverage` 필드가 없다 |

- 포지션별 실현 손익(앱의 Realized PNL)은 이 응답에 없다 — 거래 내역 API 가 필요해 지금은 안 보여 준다.

## 추매·증거금 계산 (2026-12-22 사용자 요청)

종목 카드의 "추매·증거금 계산"을 누르면 (1) 지정가·추가 수량으로 추매했을 때, (2) 증거금만 더 넣었을 때, 또는 둘 다 했을 때의 **평단과 청산가**를 미리 본다. 계산만 하고 주문은 내지 않는다(`GET /binance/estimate`, `app` `binance/BinanceAddEstimate.kt`).

- 예상 평단 = (지금 수량 × 진입가 + 추가 수량 × 지정가) ÷ 합친 수량. 증거금만 넣으면 그대로다.
- 필요 증거금 = 추가 수량 × 지정가 ÷ 레버리지 + 추가 증거금. 주문 가능 금액보다 크면 "주문 가능 초과"를 띄운다.
- 예상 청산가(격리만) = `증거금 + 미실현 손익 = 유지 증거금` 이 되는 가격 = (증거금 + 공제액 − 부호수량 × 평단) ÷ (수량 × 유지율 − 부호수량). 증거금 = `isolatedWallet` + 필요 증거금, 부호수량은 숏이면 음수. 유지율은 아래 "유지 증거금율 구간"에서 청산가 때의 평가금이 속한 구간 값(1시간 캐시), 공제액 = 앞 구간 공제액 + 구간 하한 × (유지율 − 앞 구간 유지율).
- 2026-12-22 실측 대조: 격리 롱 6종목에서 증거금 0.0001 USDT 추가로 계산한 청산가가 `positionRisk` 의 `liquidationPrice` 와 0.0001% 안쪽으로 같았다(숏은 실측 못 함, 추매 체결 뒤 값도 대조 전).
- 교차는 청산가가 계좌 전체 잔고에 따라 달라져 계산하지 않는다. 수수료·펀딩비는 넣지 않아 실제 값과 조금 다를 수 있다.
- 지정가에 닿기 전에 청산되는 경우와, 지정가가 바로 체결되는 쪽(롱은 현재가보다 위, 숏은 아래)인 경우를 알린다.

## 지표 점검 (2026-12-22)

바이낸스 원본(`/fapi/v3/account`, `/fapi/v3/positionRisk`)과 화면 JSON(`/binance/account`)을 같은 순간에 받아 지표 47개를 다시 계산해 대조했다 — 모두 일치(반올림 차이만).
요약: 지갑 잔고·평가손익·증거금 합계·주문 가능·주문 대기·총 평가금·수익률. 종목별(5개): 수량·평가금·증거금·수익금·ROI·레버리지·증거금 비율·청산가·진입가.
원본끼리의 관계도 확인: `totalMarginBalance = totalWalletBalance + totalUnrealizedProfit`(차이 0), 계좌 미실현 손익 = 포지션별 합(차이 0).
당시 계좌는 전부 **격리·롱**이라 교차·숏 포지션은 실측하지 못했다(단위 테스트로 식만 확인).

## 유지 증거금율 구간 — `GET /fapi/v1/leverageBracket?symbol=` (조회, 서명 필요)

2026-12-22 실측. 응답 `brackets[]` 원소: `notionalFloor`, `notionalCap`(평가금 구간), `initialLeverage`(그 구간 최대 레버리지), `maintMarginRatio`(유지 증거금율) 등.
유지 증거금 = 평가금 × 구간 유지율 − 구간 누적 공제액이라, 구간 경계 바로 위에서는 실효 유지율이 구간 값보다 낮다(예: RAM 평가금 7,488 → 5% 구간, 실효 3.33%).

| 종목 | 평가금 구간(USDT) → 최대 레버리지 · 유지율 |
|---|---|
| RAMUSDT | 0~5천 20배·2.5% / 5천~1만 10배·5% / 1만~5만 5배·10% |
| SOXLUSDT | 0~5만 50배·1% / 5만~20만 40배·1.25% |
| KORUUSDT | 0~25만 25배·2% / 25만~100만 20배·2.5% |

- 유지율은 바이낸스가 계약(유동성)마다 정한다. 기초자산이 3배 ETF(SOXL)라고 높아지지 않는다.
- 10배 격리에서 필요한 만큼만 넣었다면 청산까지 가격 하락 ≈ 10% − 실효 유지율(SOXL 약 9% = ROI 약 −90%, RAM 약 6.7%).
- 화면은 이 값 대신 "청산까지"(청산가 거리)를 보여 준다.

## 청산 수수료 — `GET /fapi/v1/exchangeInfo` 의 `symbols[].liquidationFee` (키 없음)

2026-12-22 실측: 보유 6종목(KORU·NVDA·RAM·SKHY·SNDK·SOXL) 모두 `0.015`(청산되는 금액의 1.5%).

- 청산가에 닿은 순간 남은 돈은 유지 증거금(KORU 평가금의 약 2%, RAM 약 2.8%, 나머지 약 1%)이다. 거기서 청산 수수료와 체결가 차이를 뺀다.
- [확인 필요] 빼고 남은 돈이 있으면 계좌로 돌아오는지: 공식 문서·실제 청산으로 확인하지 않았다.
