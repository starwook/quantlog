# 바이낸스 USDⓈ-M 선물 API (조회만)

quantlog 는 바이낸스 선물 계좌의 **잔고만 조회**해 `거래 > 바이낸스` 화면에 띄운다. 주문은 내지 않는다.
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

## 잔고 V3 — `GET /fapi/v3/balance` (가중치 5) — 지금은 안 씀

응답은 배열. 원소 필드: `accountAlias`, `asset`, `balance`, `crossWalletBalance`, `crossUnPnl`, `availableBalance`,
`maxWithdrawAmount`, `marginAvailable`, `updateTime`.

## quantlog 에서의 뜻 (화면 용어)

| 화면 | 필드 | 뜻 |
|---|---|---|
| **총 평가금** | `totalMarginBalance` | 지갑 잔고 + 미실현 손익. 지금 다 정리하면 남는 돈에 가장 가깝다 |
| 지갑 잔고(예수금) | `totalWalletBalance` | 입금 + 실현 손익 − 수수료 |
| 미실현 손익 | `totalUnrealizedProfit` | 열린 포지션의 평가 손익 |
| 주문 가능 | `availableBalance` | 새 포지션에 쓸 수 있는 증거금 |
| 포지션 규모 | `positions[].notional` | 레버리지가 곱해진 명목 금액. **내 돈이 아니라서 총 평가금에 더하지 않는다** |
