package com.br.openbanking.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.sun.net.httpserver.HttpHandler;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.json.JsonMapper;

// 가짜 은행 서버를 붙여 이체결과조회를 HTTP로 본다
class TransferResultApiTests extends TransferApiTestSupport {

	static final String URL = "/v2.0/transfer/result";
	static final String WITHDRAW = "1";
	static final String DEPOSIT = "2";
	static final long AMOUNT = 300_000;

	static Map<String, Object> item(int n, long amount) {
		Map<String, Object> item = new LinkedHashMap<>();
		item.put("tran_no", "1");
		item.put("org_bank_tran_id", tranId(n));
		item.put("org_bank_tran_date", "20260101");
		item.put("org_tran_amt", String.valueOf(amount));
		return item;
	}

	static Map<String, Object> resultBody(String checkType, Object reqList) {
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("check_type", checkType);
		body.put("tran_dtime", "20260101120000");
		body.put("req_cnt", "1");
		body.put("req_list", reqList);
		return body;
	}

	ResultActions postJson(String url, Object body) throws Exception {
		return mvc.perform(post(url).header("X-API-Key", KEY).contentType(MediaType.APPLICATION_JSON)
				.content(new JsonMapper().writeValueAsString(body)));
	}

	ResultActions inquire(String checkType, int n, long amount) throws Exception {
		return postJson(URL, resultBody(checkType, List.of(item(n, amount))));
	}

	ResultActions inquire() throws Exception {
		return inquire(WITHDRAW, 1, AMOUNT);
	}

	ResultActions deposit(int n) throws Exception {
		return postJson(TransferDepositApiTests.URL,
				TransferDepositApiTests.depositBody(List.of(TransferDepositApiTests.item(n, FINTECH_1, AMOUNT))));
	}

	static void expectResult(ResultActions result, String rspCode, String bankRspCode) throws Exception {
		result.andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(5))
				.andExpect(jsonPath("$.api_tran_dtm", matchesPattern("\\d{17}")))
				.andExpect(jsonPath("$.rsp_code").value(rspCode))
				.andExpect(jsonPath("$.res_cnt").value("1"))
				.andExpect(jsonPath("$.res_list.length()").value(1))
				.andExpect(jsonPath("$.res_list[0].length()").value(6))
				.andExpect(jsonPath("$.res_list[0].bank_rsp_code").value(bankRspCode));
	}

	void expectBadRequest(Map<String, Object> body) throws Exception {
		postJson(URL, body).andExpect(status().isBadRequest()).andExpect(content().string(""));
		assertThat(ledgerRows()).isZero();
		assertThat(CALLS).isEmpty();
	}

	// 은행 결과를 모르는 채 seconds초 전에 접수된 이체를 만든다
	void receivedAgo(String checkType, int seconds) throws Exception {
		HttpHandler next = answer;
		bankAnswers(500, "");
		if (checkType.equals(WITHDRAW)) {
			withdraw();
		} else {
			deposit(1);
		}
		assertThat(ledger(TRAN_ID)).isEqualTo("RECEIVED - -");
		jdbc.update("update tb_opbk_dlng_t set crt_dt = current_timestamp(3) - interval ? second", seconds);
		answer = next;
		CALLS.clear();
	}

	Map<String, Object> ledgerRow() {
		return jdbc.queryForMap("select * from tb_opbk_dlng_t");
	}

	@ParameterizedTest
	@CsvSource({"1, WITHDRAW", "2, DEPOSIT"})
	@DisplayName("접수한 적 없는 번호는 닫고 813으로 답한다. 다시 물어도 813이고 줄은 하나이며 은행은 부르지 않는다")
	void 줄_없음(String checkType, String type) throws Exception {
		ResultActions result = inquire(checkType, 1, AMOUNT);

		expectResult(result, "A0002", "813");
		result.andExpect(jsonPath("$.res_list[0].tran_no").value("1"))
				.andExpect(jsonPath("$.res_list[0].bank_tran_id").value(TRAN_ID))
				.andExpect(jsonPath("$.res_list[0].bank_tran_date").value("20260101"))
				.andExpect(jsonPath("$.res_list[0].bank_rsp_message").isNotEmpty())
				.andExpect(jsonPath("$.res_list[0].tran_amt").value("300000"));
		assertThat(ledger(TRAN_ID)).isEqualTo("CLOSED A0002 813");
		assertThat(ledgerRow()).containsEntry("dlng_type_cd", type).containsEntry("amt", AMOUNT)
				.containsEntry("opbk_user_no", null).containsEntry("fntc_utztn_no", null);

		expectResult(inquire(checkType, 1, AMOUNT), "A0002", "813");
		assertThat(ledgerRows()).isEqualTo(1);
		assertThat(CALLS).isEmpty();
	}

	@Test
	@DisplayName("닫은 번호로 출금 · 입금이 늦게 오면 A0326이고 은행을 부르지 않는다")
	void 닫은_번호로_늦게_온_이체() throws Exception {
		inquire();

		expect(withdraw(), "A0326", "", "");
		deposit(1).andExpect(status().isOk()).andExpect(jsonPath("$.rsp_code").value("A0326"));

		assertThat(ledger(TRAN_ID)).isEqualTo("CLOSED A0002 813");
		assertThat(CALLS).isEmpty();
	}

	@Test
	@DisplayName("접수한 지 30초가 안 됐으면 A0001 + 400이고 은행을 부르지 않는다")
	void 접수_30초_안() throws Exception {
		receivedAgo(WITHDRAW, 20);

		expectResult(inquire(), "A0001", "400");

		assertThat(ledger(TRAN_ID)).isEqualTo("RECEIVED - -");
		assertThat(CALLS).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = {WITHDRAW, DEPOSIT})
	@DisplayName("접수한 지 30초가 지났으면 은행 settle을 키와 함께 한 번 부른다")
	void 접수_30초_뒤(String checkType) throws Exception {
		receivedAgo(checkType, 30);

		expectResult(inquire(checkType, 1, AMOUNT), "A0000", "000");

		assertThat(CALLS).containsExactly("/transactions/" + TRAN_ID + "/settle " + BANK_KEY + " ");
	}

	@ParameterizedTest
	@CsvSource({
			"000, A0000, SUCCEEDED, ''", "404, A0002, REJECTED, 계좌를 찾을 수 없습니다.", "410, A0002, REJECTED, 해지된 계좌입니다.",
			"422, A0002, REJECTED, 잔액이 부족합니다.", "423, A0002, REJECTED, 정지된 계좌입니다.",
			"813, A0002, CLOSED, 처리되지 않은 거래라 번호를 닫았습니다."})
	@DisplayName("settle 결과를 답하고 대장에 저장한다. 다시 물으면 은행을 부르지 않고 같은 답이다")
	void 은행_확정(String code, String rspCode, String status, String message) throws Exception {
		receivedAgo(WITHDRAW, 31);
		bankCode(code);

		for (int i = 0; i < 2; i++) {
			ResultActions result = inquire();
			expectResult(result, rspCode, code);
			result.andExpect(jsonPath("$.res_list[0].bank_rsp_message").value(message));
		}

		assertThat(ledger(TRAN_ID)).isEqualTo(status + " " + rspCode + " " + code);
		assertThat(CALLS).hasSize(1);
	}

	@Test
	@DisplayName("입금의 422는 결과조회에서도 입금할 수 없는 계좌라고 답한다")
	void 입금_422_문구() throws Exception {
		receivedAgo(DEPOSIT, 31);
		bankCode("422");

		inquire(DEPOSIT, 1, AMOUNT)
				.andExpect(jsonPath("$.res_list[0].bank_rsp_message").value("입금할 수 없는 계좌입니다."));
	}

	@Test
	@DisplayName("이체 때 저장된 성공과 하루 한도(429) 거절은 은행을 부르지 않고 그대로 답한다")
	void 저장된_결과() throws Exception {
		withdraw(1, FINTECH_1, AMOUNT);
		withdraw(2, FINTECH_1, 10_000_000);
		CALLS.clear();

		expectResult(inquire(), "A0000", "000");
		expectResult(inquire(WITHDRAW, 2, 10_000_000), "A0002", "429");

		assertThat(CALLS).isEmpty();
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {
			"200 | {\"bankRspCode\":\"400\"}", "500 | ''", "302 | {\"bankRspCode\":\"000\"}", "200 | {깨진 본문", "200 | ''",
			"200 | {}", "200 | {\"bankRspCode\":\"\"}", "200 | {\"bankRspCode\":\"429\"}", "200 | {\"bankRspCode\":\"999\"}"})
	@DisplayName("settle이 처리 중 · 5xx · 3xx · 깨진 본문 · 모르는 코드면 A0001 + 400이고 대장은 RECEIVED 그대로다")
	void 은행_확정_못함(int status, String body) throws Exception {
		receivedAgo(WITHDRAW, 31);
		bankAnswers(status, body);

		expectNotSettled();
	}

	@Test
	@DisplayName("settle이 끊기거나 응답 제한을 넘기면 다시 부르지 않고 A0001 + 400이고 대장은 RECEIVED 그대로다")
	void 은행_응답_없음() throws Exception {
		receivedAgo(WITHDRAW, 31);
		answer = exchange -> exchange.close();
		expectNotSettled();

		CALLS.clear();
		answer = exchange -> {
			try {
				Thread.sleep(1500);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
			exchange.close();
		};
		expectNotSettled();
	}

	void expectNotSettled() throws Exception {
		expectResult(inquire(), "A0001", "400");
		assertThat(ledger(TRAN_ID)).isEqualTo("RECEIVED - -");
		assertThat(CALLS).hasSize(1);
	}

	@ParameterizedTest
	@ValueSource(ints = {400, 401, 404})
	@DisplayName("settle의 HTTP 4xx는 설정 오류라 본문 없는 500이고 대장은 RECEIVED 그대로다")
	void 은행_설정_오류(int status, CapturedOutput output) throws Exception {
		receivedAgo(WITHDRAW, 31);
		bankAnswers(status, "");

		inquire().andExpect(status().isInternalServerError()).andExpect(content().string(""));

		assertThat(ledger(TRAN_ID)).isEqualTo("RECEIVED - -");
		assertThat(output).contains("이체결과조회 은행 설정 오류", "bank_tran_id=" + TRAN_ID);
	}

	@Test
	@DisplayName("거래 유형이나 금액이 대장과 다르면 A0001 + 400이고 은행을 부르지 않고 대장은 그대로다")
	void 유형이나_금액이_다름(CapturedOutput output) throws Exception {
		receivedAgo(WITHDRAW, 31);
		Map<String, Object> received = ledgerRow();
		expectResult(inquire(DEPOSIT, 1, AMOUNT), "A0001", "400");
		expectResult(inquire(WITHDRAW, 1, AMOUNT + 1), "A0001", "400");
		assertThat(ledgerRow()).isEqualTo(received);
		assertThat(CALLS).isEmpty();
		assertThat(output).contains("WARN", "이체결과조회의 거래 종류나 금액이 접수 대장과 다르다 bank_tran_id=" + TRAN_ID);

		inquire();
		Map<String, Object> succeeded = ledgerRow();
		expectResult(inquire(DEPOSIT, 1, AMOUNT), "A0001", "400");
		expectResult(inquire(WITHDRAW, 1, AMOUNT + 1), "A0001", "400");
		assertThat(ledgerRow()).isEqualTo(succeeded);
	}

	@Test
	@DisplayName("원거래 날짜만 다르면 정상으로 답하고 요청의 날짜를 그대로 돌려준다")
	void 날짜만_다름() throws Exception {
		withdraw();
		Map<String, Object> item = item(1, AMOUNT);
		item.put("org_bank_tran_date", "20251231");

		ResultActions result = postJson(URL, resultBody(WITHDRAW, List.of(item)));

		expectResult(result, "A0000", "000");
		result.andExpect(jsonPath("$.res_list[0].bank_tran_date").value("20251231"));
	}

	@Test
	@DisplayName("등록이 해지됐고 은행이 점검 중이어도 settle로 확정한다")
	void 등록_해지와_은행_점검() throws Exception {
		receivedAgo(WITHDRAW, 31);
		jdbc.update("update tb_fntc_bacnt_m set stts_cd = 'CLOSED' where fntc_utztn_no = ?", FINTECH_1);
		jdbc.update("update tb_bank_stts_m set stts_cd = 'MAINTENANCE', chck_bgng_dt = now() where bank_cd = '901'");

		expectResult(inquire(), "A0000", "000");

		assertThat(ledger(TRAN_ID)).isEqualTo("SUCCEEDED A0000 000");
	}

	@Test
	@DisplayName("settle을 부르는 동안 다른 처리가 먼저 확정했으면 저장된 결과로 답한다")
	void 먼저_확정된_결과로_답함() throws Exception {
		receivedAgo(WITHDRAW, 31);
		HttpHandler ok = answer;
		answer = exchange -> {
			jdbc.update("update tb_opbk_dlng_t set stts_cd = 'REJECTED', rspns_cd = 'A0002', bank_rspns_cd = '422'");
			ok.handle(exchange);
		};

		expectResult(inquire(), "A0002", "422");

		assertThat(ledger(TRAN_ID)).isEqualTo("REJECTED A0002 422");
	}

	@Test
	@DisplayName("접수한 적 없는 번호를 동시에 10번 물어도 모두 813이고 대장은 한 줄이다")
	void 줄_없음_동시에() throws Exception {
		List<String> bodies = together(IntStream.range(0, 10).<Callable<ResultActions>>mapToObj(i -> this::inquire).toList());

		assertThat(bodies).allMatch(body -> body.contains("\"bank_rsp_code\":\"813\""));
		assertThat(ledgerRows()).isEqualTo(1);
		assertThat(CALLS).isEmpty();
	}

	@Test
	@DisplayName("30초 지난 접수를 동시에 10번 물어도 답이 모두 같고 대장은 한 줄이다")
	void 확정_동시에() throws Exception {
		receivedAgo(WITHDRAW, 31);

		List<String> bodies = together(IntStream.range(0, 10).<Callable<ResultActions>>mapToObj(i -> this::inquire).toList());

		assertThat(count(bodies, "A0000")).isEqualTo(10);
		assertThat(ledgerRows()).isEqualTo(1);
		assertThat(ledger(TRAN_ID)).isEqualTo("SUCCEEDED A0000 000");
	}

	@ParameterizedTest
	@ValueSource(strings = {WITHDRAW, DEPOSIT})
	@DisplayName("조회와 이체가 동시에 오면 「닫히고 이체는 A0326」이나 「접수되고 조회는 400」으로만 끝난다")
	void 조회와_이체_동시에(String checkType) throws Exception {
		// 은행 결과를 모르게 해 접수된 줄이 RECEIVED로 남는다
		bankAnswers(500, "");
		for (int i = 1; i <= 20; i++) {
			int n = i;
			CALLS.clear();

			List<String> bodies = together(List.of(() -> inquire(checkType, n, AMOUNT),
					() -> checkType.equals(WITHDRAW) ? withdraw(n, FINTECH_1, AMOUNT) : deposit(n)));

			if (ledger(tranId(n)).equals("CLOSED A0002 813")) {
				assertThat(bodies.get(0)).contains("\"bank_rsp_code\":\"813\"");
				assertThat(bodies.get(1)).contains("\"rsp_code\":\"A0326\"");
				assertThat(CALLS).isEmpty();
			} else {
				assertThat(ledger(tranId(n))).isEqualTo("RECEIVED - -");
				assertThat(bodies.get(0)).contains("\"rsp_code\":\"A0001\"", "\"bank_rsp_code\":\"400\"");
				assertThat(bodies.get(1)).contains("\"rsp_code\":\"A0007\"");
				assertThat(CALLS).hasSize(1);
			}
		}
	}

	@Test
	@DisplayName("커밋되지 않은 접수 때문에 번호를 1초 안에 닫지 못하면 A0001 + 400이고 저장하지 않는다")
	void 잠금_대기_초과() throws Exception {
		try (Connection other = dataSource.getConnection()) {
			other.setAutoCommit(false);
			try (var statement = other.createStatement()) {
				statement.execute("insert into tb_opbk_dlng_t (bank_dlng_id, dlng_type_cd, opbk_user_no, fntc_utztn_no, amt)"
						+ " values ('" + TRAN_ID + "', 'WITHDRAW', '1100000001', '" + FINTECH_1 + "', 300000)");
			}
			long startedAt = System.nanoTime();

			expectResult(inquire(), "A0001", "400");

			assertThat((System.nanoTime() - startedAt) / 1_000_000).isBetween(900L, 2500L);
			other.rollback();
			other.setAutoCommit(true);
		}
		assertThat(ledgerRows()).isZero();
		assertThat(CALLS).isEmpty();
	}

	@Test
	@DisplayName("결과를 모르던 출금이 CLOSED로 닫히면 하루 한도에서 빠진다")
	void 닫힌_출금은_한도에서_빠짐() throws Exception {
		receivedAgo(WITHDRAW, 31);
		bankCode("813");
		inquire();
		bankCode("000");

		expect(withdraw(2, FINTECH_1, 10_000_000), "A0000", "000", "0");
	}

	@Test
	@DisplayName("settle을 부르는 동안 붙잡은 DB 연결이 없다")
	void 은행_호출은_트랜잭션_밖() throws Exception {
		receivedAgo(WITHDRAW, 31);
		HikariDataSource pool = dataSource.unwrap(HikariDataSource.class);
		AtomicInteger active = new AtomicInteger(-1);
		HttpHandler ok = answer;
		answer = exchange -> {
			active.set(pool.getHikariPoolMXBean().getActiveConnections());
			ok.handle(exchange);
		};

		expectResult(inquire(), "A0000", "000");

		assertThat(active).hasValue(0);
	}

	@ParameterizedTest
	@CsvSource({
			"check_type, 0", "check_type, 3", "check_type, ''", "tran_dtime, 2026010112000", "tran_dtime, 20260231120000",
			"req_cnt, 0", "req_cnt, 2"})
	@DisplayName("바깥 칸의 형식이 틀리면 본문 없는 400이고 저장도 은행 호출도 없다")
	void 바깥_형식_오류는_400(String field, String value) throws Exception {
		Map<String, Object> body = resultBody(WITHDRAW, List.of(item(1, AMOUNT)));
		body.put(field, value);

		expectBadRequest(body);
	}

	@ParameterizedTest
	@CsvSource({
			"tran_no, ''", "org_bank_tran_id, t000000000U000000001", "org_bank_tran_id, T000000000X000000001",
			"org_bank_tran_id, T000000000U00000000", "org_bank_tran_date, 2026011", "org_bank_tran_date, 20260231",
			"org_bank_tran_date, 20261301", "org_bank_tran_date, 2026-01-01", "org_tran_amt, 0", "org_tran_amt, -1",
			"org_tran_amt, 1.5", "org_tran_amt, 1000000000000"})
	@DisplayName("목록 안의 형식이 틀려도 본문 없는 400이고 저장도 은행 호출도 없다")
	void 목록_안_형식_오류는_400(String field, String value) throws Exception {
		Map<String, Object> item = item(1, AMOUNT);
		item.put(field, value);

		expectBadRequest(resultBody(WITHDRAW, List.of(item)));
	}

	@Test
	@DisplayName("req_list가 0건 · 2건 · null이거나 null이 들어 있으면 400이다")
	void 목록은_정확히_1건() throws Exception {
		expectBadRequest(resultBody(WITHDRAW, List.of()));
		expectBadRequest(resultBody(WITHDRAW, List.of(item(1, 1), item(2, 1))));
		expectBadRequest(resultBody(WITHDRAW, null));
		expectBadRequest(resultBody(WITHDRAW, Arrays.asList((Object) null)));
	}

	@Test
	@DisplayName("칸이 하나라도 빠지거나 본문이 깨지면 400이다")
	void 빠진_칸은_400() throws Exception {
		for (String field : resultBody(WITHDRAW, List.of()).keySet()) {
			Map<String, Object> body = resultBody(WITHDRAW, List.of(item(1, AMOUNT)));
			body.remove(field);
			expectBadRequest(body);
		}
		for (String field : item(1, AMOUNT).keySet()) {
			Map<String, Object> item = item(1, AMOUNT);
			item.remove(field);
			expectBadRequest(resultBody(WITHDRAW, List.of(item)));
		}
		mvc.perform(post(URL).header("X-API-Key", KEY).contentType(MediaType.APPLICATION_JSON).content("{깨진"))
				.andExpect(status().isBadRequest()).andExpect(content().string(""));
	}

	@Test
	@DisplayName("X-API-Key가 없으면 401이고 번호를 닫지 않는다")
	void 키가_없으면_401() throws Exception {
		mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON)
				.content(new JsonMapper().writeValueAsString(resultBody(WITHDRAW, List.of(item(1, AMOUNT))))))
				.andExpect(status().isUnauthorized());

		assertThat(ledgerRows()).isZero();
		assertThat(CALLS).isEmpty();
	}

	@Test
	@DisplayName("확정하든 못 하든 계좌번호 · 예금주 · 핀테크이용번호 · 사용자 번호 · 키는 로그에 남지 않는다")
	void 로그에_안_남음(CapturedOutput output) throws Exception {
		receivedAgo(WITHDRAW, 31);
		for (int status : new int[] {401, 500}) {
			bankAnswers(status, "{\"accountNo\":\"901-100-000001\"}");
			inquire();
		}
		bankAnswers(200, "{\"accountNo\":\"901-100-000001\", 깨짐");
		inquire();
		bankCode("901-100-000001");
		inquire();
		inquire(DEPOSIT, 1, AMOUNT);
		bankCode("000");
		inquire();
		inquire(WITHDRAW, 2, AMOUNT);
		inquire(WITHDRAW, 2, AMOUNT);

		assertThat(output)
				.contains("이체결과조회 bank_tran_id=" + TRAN_ID + " rsp_code=A0000 bank_rsp_code=000")
				.contains("이체결과조회 bank_tran_id=" + tranId(2) + " rsp_code=A0002 bank_rsp_code=813")
				.doesNotContain("901-100-000001", FINTECH_1, "테스트일", "1100000001", KEY, BANK_KEY);
	}

}
