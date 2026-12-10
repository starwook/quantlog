# 한투 국내선물옵션 시세 API 조사 (2026-10-13)

출처: 공식 저장소 `koreainvestment/open-trading-api` main `examples_llm/domestic_futureoption/` (43개 폴더). **예제 코드에 응답 필드명이 없다** — 포털 명세는 JS 렌더링이라 저장 못 함. 응답 필드명은 실측 후 이 문서에 채운다. 요청 파라미터·TR ID 는 예제 원문 기준.

## 조회용 REST (게이트웨이 `/api/kis/uapi/...` 통로로 그대로 호출 가능 — 계좌번호 불필요, 게이트웨이 수정 불필요)

| 용도 | 경로 (`/uapi/domestic-futureoption/v1/quotations/...`) | TR ID | 요청 파라미터 |
|---|---|---|---|
| 선물옵션 현재가 | `inquire-price` | `FHMIF10000000` (실전·모의 동일) | `FID_COND_MRKT_DIV_CODE` F(지수선물)/O(지수옵션), `FID_INPUT_ISCD`(예 `101W09`). 응답 output1·2·3 |
| 선물옵션 호가 | `inquire-asking-price` | `FHMIF10010000` (블로그 출처, 원문 미확인) | 위와 동일 |
| 전광판 선물 | `display-board-futures` | `FHPIF05030200` | `FID_COND_MRKT_DIV_CODE=F`, `FID_COND_SCR_DIV_CODE=20503`, `FID_COND_MRKT_CLS_CODE=MKI`(예제값). HTS [0503] 하단 |
| 전광판 콜/풋 (옵션 행사가별) | `display-board-callput` | `FHPIF05030100` | `FID_COND_MRKT_DIV_CODE=O`, `FID_COND_SCR_DIV_CODE=20503`, `FID_MRKT_CLS_CODE=CO`, `FID_MTRT_CNT`(만기 YYYYMM), `FID_MRKT_CLS_CODE1=PO`, `FID_COND_MRKT_CLS_CODE`(선택). output1·output2 각 최대 100건, 호출이 느려 **초당 1회 이하 권장** |
| 전광판 옵션 월물 목록 | `display-board-option-list` | (미확인) | 만기월 목록용 |
| 분봉 | `inquire-time-fuopchartprice` | `FHKIF03020200` | `FID_COND_MRKT_DIV_CODE`, `FID_INPUT_ISCD`, `FID_HOUR_CLS_CODE`(30=30초, 60=1분), `FID_PW_DATA_INCU_YN`(Y 과거/N 당일), `FID_FAKE_TICK_INCU_YN`, `FID_INPUT_DATE_1`, `FID_INPUT_HOUR_1`. 실전 최대 102건, 이어받기는 날짜·시각 지정 |
| 일봉/주봉 | `inquire-daily-fuopchartprice` | `FHKIF03020100` | `FID_COND_MRKT_DIV_CODE`, `FID_INPUT_ISCD`, `FID_INPUT_DATE_1/2`(시작/끝), `FID_PERIOD_DIV_CODE`(D/W). 최대 100건 |

## 야간선물
- 예제 코드 REST 에는 야간 구분 파라미터가 **없다**(분봉·현재가 모두). 야간 시세 전용은 **실시간 웹소켓** 쪽에 있다: `krx_ngt_futures_ccnl` TR `H0MFCNT0`(체결, 구독키 = 선물 종목코드), `krx_ngt_futures_asking_price`(호가), `krx_ngt_option_ccnl`·`_asking_price`·`_exp_ccnl`(야간옵션), 체결통보 `krx_ngt_futures_ccnl_notice`.
- `H0MFCNT0` 출력 50칸 순서: `futs_shrn_iscd, bsop_hour, futs_prdy_vrss, prdy_vrss_sign, futs_prdy_ctrt, futs_prpr, futs_oprc, futs_hgpr, futs_lwpr, last_cnqn, acml_vol, acml_tr_pbmn, hts_thpr, mrkt_basis, dprt, nmsc_fctn_stpl_prc, fmsc_fctn_stpl_prc, spead_prc, hts_otst_stpl_qty, otst_stpl_qty_icdc, oprc_hour, …(시고저 시각·대비), shnu_rate, cttr, esdg, otst_stpl_rgbf_qty_icdc, thpr_basis, futs_askp1, futs_bidp1, askp_rsqn1, bidp_rsqn1, seln/shnu/ntby_cntg_csnu, …, total_askp_rsqn, total_bidp_rsqn, prdy_vol_vrss_acml_vol_rate, dynm_mxpr, dynm_llam, dynm_prc_limt_yn` (전체 순서는 원문 `krx_ngt_futures_ccnl.py`).
- 야간 계좌 쪽 REST: `inquire-ngt-balance`, `inquire-ngt-ccnl`, `inquire-psbl-ngt-order`, `ngt-margin-detail` (주문용이라 이번 범위 아님).

## 옵션 매물대
- 한투에 "매물대" 전용 API 는 없다. **행사가별 콜/풋 미결제약정·거래량**(`display-board-callput` 응답)을 받아 앱이 행사가별로 합산·정렬해 계산한다(응답 필드명은 실측 필요).

## 열린 질문 (실측으로 확인)
1. 응답 필드명 전부(미결제약정, 거래량, 행사가, 현재가 등).
2. 모의투자 도메인에서 이 TR 들이 되는지(예제는 `inquire-price`·일봉만 모의 TR 이 같다고 적음). 안 되면 실전 키로 시세 조회만.
3. 선물옵션 계좌 개설 없이 시세만 조회되는지.
4. 야간 시세를 REST 로 받는 방법(야간 시간대에 `inquire-price` 가 야간 값을 주는지).

## 응답 필드명 (공식 저장소 `chk_*.py` 의 COLUMN_MAPPING 원문, 2026-10-13 — 실측 전, output1/2 구분은 미확인)

**`display-board-callput`** (콜·풋 공통 키): `acpr` 행사가 · `optn_shrn_iscd` 옵션 단축코드 · `optn_prpr` 현재가 · `optn_prdy_vrss`/`optn_prdy_ctrt` 전일대비/율 · `prdy_vrss_sign` · `optn_bidp`/`optn_askp` 매수/매도호가 · `acml_vol` 누적거래량 · `acml_tr_pbmn` 누적거래대금 · **`hts_otst_stpl_qty` 미결제약정 수량 · `otst_stpl_qty_icdc` 미결제약정 증감** · `delta_val` `gama` `vega` `theta` `rho` · `hts_ints_vltl` 내재변동성 · `tmvl_val` 시간가치 · `invl_val` 내재가치 · `atm_cls_name` ATM 구분 · `optn_oprc/hgpr/lwpr/mxpr/llam` · `seln_rsqn`/`shnu_rsqn` 잔량 · `total_askp_rsqn`/`total_bidp_rsqn` · `futs_antc_cnpr` 선물예상체결가 · `unch_prpr` 환산 현재가 · `nmix_sdpr` 지수 기준가.

**`inquire-price`**: `hts_kor_isnm` 종목명 · `futs_prpr` 현재가 · `futs_prdy_vrss`/`futs_prdy_ctrt` · `futs_prdy_clpr` 전일종가 · `futs_oprc/hgpr/lwpr/mxpr/llam` · `acml_vol` · `acml_tr_pbmn` · `hts_otst_stpl_qty` 미결제약정 · `otst_stpl_qty_icdc` 증감 · `basis`·`mrkt_basis` 베이시스 · `hts_thpr` 이론가 · `dprt` 괴리율 · `futs_last_tr_date` 최종거래일 · `hts_rmnn_dynu` 잔존일수 · `bstp_nmix_prpr` 업종지수(KOSPI200) 현재가 외.

## 실측 결과 (2026-10-13 14:45, 모의투자 게이트웨이, 장 마감 후)
- **모의 도메인에서 선물옵션 시세 TR 이 된다**(`FHPIF05030100`·`FHPIF05030200`, 계좌 없이 조회). 필드명은 위 `chk_*.py` 매핑과 일치.
- **`display-board-callput`: `output1` = 콜(코드 `B01…C..`), `output2` = 풋(`C01…`) 확인.** 월물 `FID_MTRT_CNT` 는 만기일이 지나면 그 달이 **빈 응답**이다(10/8 만기 후 `202610` → 빈 배열, `202611` 정상) → `OptionMaturity.nearest` 가 맞다.
- **⚠ 한 번에 100행만 오고 연속조회(`tr_cont: N`)·`FID_COND_MRKT_CLS_CODE`(W/M/A) 로도 다음 구간이 안 온다.** 응답은 가장 높은 행사가부터 내려가(예: 1595 → 1347.5) 지수 근처(ATM, 풋 1595 가격으로 역산하면 약 1009)에 닿기 전에 끊긴다 → **ATM 근처 매물대가 빠진다.** 모의 서버 특성인지 실전도 같은지는 미확인. 해결안 후보: 행사가별로 `inquire-price`(옵션 코드, `FID_COND_MRKT_DIV_CODE=O`)를 따로 부른다(호출 수십 번).
- `display-board-futures`: `FID_COND_MRKT_CLS_CODE=MKI` 는 **미니선물**(`A05611` 등). 코스피200 선물은 `""` 또는 `K2I`(`A01612` = `F 202612` 등 7개 월물). 필드: `futs_shrn_iscd, hts_kor_isnm, futs_prpr, futs_prdy_vrss, prdy_vrss_sign, futs_prdy_ctrt, hts_thpr, acml_vol, futs_askp, futs_bidp, hts_otst_stpl_qty(미결제), futs_hgpr, futs_lwpr, hts_rmnn_dynu, total_askp_rsqn, total_bidp_rsqn, futs_antc_cnpr…`. 앱은 `K2I` 를 쓴다.
- 모의 시세의 값이 실제 시장과 같은지(선물 ≈ 942 vs 옵션 행사가 1347~1595)는 확인 못 했다 — 모의 데이터가 이상할 수 있다.

## 실측 2 — 행사가별 개별 조회 (2026-10-13 15:00, 모의투자 게이트웨이)
- **`inquire-price`(`FHMIF10000000`, `FID_COND_MRKT_DIV_CODE=O`, `FID_INPUT_ISCD`=옵션 단축코드)로 옵션 한 종목의 행사가(`acpr`)·현재가(`futs_prpr`)·미결제약정(`hts_otst_stpl_qty`)·증감(`otst_stpl_qty_icdc`)·거래량(`acml_vol`)이 온다.** 이름은 `hts_kor_isnm`(`C 202611 1,000.0`). `output2` = 코스피 종합, **`output3` = KOSPI200 지수**(`bstp_nmix_prpr`).
- **없는 코드는 오류가 아니라 `rt_cd=0` 에 빈 `output1`**(`hts_kor_isnm` 없음, 가격 0).
- **옵션 단축코드 규칙**: `B01`(콜)/`C01`(풋) + 연도 끝자리 + 월 2자리(`611` = 2026-11) + 3자리. 3자리는 **1000 미만이면 행사가 정수부**(`997` = 997.5, `950` = 950.0), **1000 이상이면 낮은 행사가부터 순번**(`A01` = 1000.0, `A02` = 1005.0, `A03` = 1010.0, `A04` = 1015.0, … `A40` = 1092.5, `A99` = 1245.0, `B41` = 1347.5, `C41` = 1595.0). 1000 이상은 간격이 일정하지 않아(5 → 2.5) 코드로 행사가를 계산할 수 없고 응답에서 읽는다.
- 1000 미만 행사가는 2.5 간격으로 빠짐없이 있었다(863~1000 구간 55개 전부 존재).
- **초당 한도**: 쉬지 않고 이어 부르면 `EGW00201`(HTTP 500, `rt_cd=1`)이 나고 게이트웨이의 잔고 조회까지 한도에 걸렸다. 호출 사이 0.5초를 두면 116회 중 2회만 걸렸고 **전체 287초**가 걸렸다.
- 결과 예(2026-11월물, 지수 938.16, ±8%): 행사가 57개, 콜 최대 1000.0(1,014), 풋 최대 950.0(3,456).

## 구현 상태 (2026-10-13)
- 앱 `futures/` 패키지, 화면 `/futures`(메뉴 "선물옵션"). 게이트웨이 수정 없음(`/api/kis/uapi/...` 통로 그대로).
- **옵션 매물대는 하루 한 번 모아 저장한다**: `OptionChainCollector` 가 지수(KOSPI200) ±8% 안의 행사가를 `inquire-price` 로 하나씩 조회(`OptionCode` 가 코드 생성) → 앱 테이블 `option_open_interest`(날짜·월물·행사가별 콜/풋 가격·미결제약정·증감·거래량, 그때 지수). 평일 16:00 자동(`OptionChainScheduler`, `quantlog.futures.collect-enabled`), 화면의 "지금 모으기"로 수동(뒤에서 실행, 약 5분).
- 화면은 그 월물의 가장 최근 저장본으로 `OptionBoard`(콜/풋 최대 미결제약정 행사가, 맥스페인, 풋/콜 비율, ATM)를 그린다. 전광판(`display-board-callput`)은 100행 제한 때문에 쓰지 않는다.
- 코스피200 선물은 `display-board-futures`(`K2I`)를 화면을 열 때마다 조회한다.
- **전광판은 야간장이 끝난 뒤 정규장 전(06:31~06:32 KST 실측, 2026-11-18)에 `rt_cd` 0·`MCA00000` "정상처리"로 `output: []` 빈 목록을 준다.** 그래서 앱 `FuturesBoardSource` 가 비지 않은 응답을 받을 때마다(10분마다 구독 확인 + 화면 열 때) 앱 테이블 `futures_board_snapshot`(한 행)에 저장하고, 비거나 조회가 실패하면 **마지막 전광판을 "멈춤" 표시와 받은 시각을 붙여 그대로 보여준다**(2026-12-11 사용자 요청: 멈춘 상태라도 계속 보여줄 것). 차트 종목코드는 살아 있는 전광판 첫 행, 아니면 야간선물 구독 종목(`watch_symbol` market=`NIGHT_FUTURES`, 앱 `NightFuturesWatch.currentCode`)이다. 구독 월물은 멈춘 전광판으로는 바꾸지 않는다. 저장본도 없으면(새 테이블을 처음 배포한 직후 등) 구독 종목 하나를 `inquire-price` 로 조회해 한 줄만 채운다(필드 이름이 전광판과 같다) — 06:00~08:45 에 `inquire-price` 가 값을 주는지는 미실측(00:21 에는 줬다). 정확히 몇 시부터 비는지는 미실측.
- 옵션 월물 기본값은 오늘 기준 가장 가까운 월물(만기 = 둘째 목요일, 휴장 보정 없음). 주간옵션은 다루지 않는다.
- 알려진 한계: 수집은 순번 1번(행사가 1000.0) 콜로 지수를 얻는다 — 지수가 1000 에서 크게 멀어져 그 종목이 없어지면 고쳐야 한다. 휴장일에도 평일이면 수집한다(전일 값이 그날 날짜로 한 번 더 저장됨).
- 아직 안 한 것: 야간선물(REST 로 야간값이 나오는지 야간 시간대 실측 필요), 날짜별 매물대 변화 보기(데이터는 쌓인다).

## 봉 조회 응답 필드 (2026-10-13, GPT 조사 결과 — 실측 전)
- 분봉(`FHKIF03020200`) `output2` 배열, **최신 시각부터 역순**: `stck_bsop_date` 날짜 · `stck_cntg_hour` 시각 · `futs_oprc/hgpr/lwpr/prpr` 시·고·저·종 · `cntg_vol` 거래량. **모의투자 미지원**(모의 서버에서는 차트가 "조회 실패"로 뜰 수 있다).
- 일봉(`FHKIF03020100`) `output2` 배열: `stck_bsop_date` · `futs_oprc/hgpr/lwpr/prpr` · `acml_vol`.
- 앱은 `/futures` 화면 차트에 쓴다(`FuturesOptionsClient.candles`). 종목코드는 전광판 첫 행의 `futs_shrn_iscd`.

## 야간선물 실시간 (2026-10-14)
- REST 분봉(`FHKIF03020200`)은 **정규장(15:45)까지만** 준다(실측). 야간은 웹소켓 `H0MFCNT0` 만 된다.
- 앱 `NightFuturesWatch` 가 가장 가까운 월물 코드를 `watch_symbol`(market=`NIGHT_FUTURES`)에 쓰면 게이트웨이가 구독하고, 앱 `NightFuturesRecorder` 가 체결(코드 0·시각 1·현재가 5·체결량 9번째 칸)을 1분봉으로 `night_futures_candle` 에 쌓는다. `/futures` 의 "야간 1분봉" 탭이 이걸 그린다.
- **월물 교체(만기)**: `NightFuturesWatch` 는 10분마다(그리고 `/futures` 를 열 때마다) 전광판 첫 행과 구독 종목을 비교해 다르면 바꾼다. 처음엔 하루 한 번(앱 기동 시각 기준)이라 첫 분기 만기(2026-12-10) 뒤 만기된 12월물을 계속 구독해 그날 야간 봉이 비었다. 만기일 장 마감 뒤 전광판이 언제 새 월물을 첫 행으로 주는지는 미실측 — 다음 만기(2027-03-11) 야간장에 확인한다. 새 월물 차트는 그 월물로 쌓인 봉부터 그려진다(이전 월물 봉과 이어 붙이지 않음).
- **모의 웹소켓이 H0MFCNT0 을 지원하는지는 미확인** — 게이트웨이 로그의 `[야간선물] 구독 응답` 으로 확인한다.

## 야간에 일봉·현재가 REST 가 주는 값 (2026-10-16 00:21 KST 실측, A01612)
서버 게이트웨이 `/api/kis/...` 통로로 읽기 전용 2회 호출.
- 일봉(`FHKIF03020100`) 마지막 행 날짜는 `20261015`(자정 넘긴 10-16 00:21 에도 오늘 행은 없음), `futs_prpr` 861.30. 같은 시각 야간 웹소켓 봉 종가는 888.00 으로 달랐다 → **일봉은 야간 값이 섞이지 않은 정규장 값으로 보인다.**
- 현재가(`FHMIF10000000`)도 `futs_prpr` 861.30 = 일봉 마지막 행과 같고(야간 체결가가 아님), `futs_prdy_clpr` 944.20 = 일봉 `20261014` 행의 종가, `futs_prdy_ctrt` -8.78 = (861.30-944.20)/944.20.
- 15:45 종가를 따로 대조한 건 아니다(DB 에 정규장 봉이 없음). **18:00~24:00 시간대의 일봉 마지막 행 날짜(오늘인지)는 아직 미실측** — 그 시간대에 같은 두 호출로 확인한다.

## 주간(정규장) 지수선물 실시간 (2026-10-16, 한투 공식 예제 `examples_llm/domestic_futureoption/index_futures_realtime_conclusion` 확인)
- TR `H0IFCNT0`, 구독키(tr_key) = 선물 종목코드(예제 값 `101S12`). 출력 50칸이고 **앞 10칸 순서가 야간 `H0MFCNT0` 와 같다**(코드 0·시각 1·현재가 5·체결량 9번째 칸). 야간 쪽 예제 파일은 49칸이고 주간은 47번째에 `dscs_bltr_acml_qty` 가 하나 더 있다.
- 야간 TR `H0MFCNT0` 은 주간에 체결이 오지 않는다(서버 `night_futures_candle` 에 08~17시 봉 0개, 2026-10-16 실측).
- 게이트웨이는 같은 종목코드를 두 TR 로 모두 구독하고, 앱 `NightFuturesRecorder` 가 둘 다 1분봉으로 쌓는다. **종목코드(`A01612` 같은 짧은 코드)가 `H0IFCNT0` 구독키로도 통하는지, 모의 웹소켓이 지원하는지는 미확인** — 게이트웨이 로그 `[선물] H0IFCNT0 구독 응답` 으로 확인한다.
