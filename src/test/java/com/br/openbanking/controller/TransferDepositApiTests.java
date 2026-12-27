package com.br.openbanking.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.sun.net.httpserver.HttpHandler;
import com.zaxxer.hikari.HikariDataSource;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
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

// 가짜 은행 서버를 붙여 입금이체를 HTTP로 본다
class TransferDepositApiTests extends TransferApiTestSupport {

	static final String URL = "/v2.0/transfer/deposit/fin_num";
	static final String PRINT_CONTENT = "바로바로 보낸이";
	static final String CONTRACT_CONTENT = "T8";

	static Map<String, Object> item(int n, String fintechUseNum, long amount) {
		Map<String, Object> item = new LinkedHashMap<>();
		item.put("tran_no", "1");
		item.put("bank_tran_id", tranId(n));
		item.put("fintech_use_num", fintechUseNum);
		item.put("print_content", PRINT_CONTENT);
		item.put("tran_amt", String.valueOf(amount));
		item.put("req_client_name", "요청고객");
		item.put("req_client_num", "REQCLIENT1");
		item.put("transfer_purpose", "TR");
		return item;
	}

	static Map<String, Object> depositBody(Object reqList) {
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("cntr_account_type", "N");
		body.put("cntr_account_num", "00012345678");
		body.put("wd_print_content", CONTRACT_CONTENT);
		body.put("name_check_option", "off");
		body.put("tran_dtime", "20260101120000");
		body.put("req_cnt", "1");
		body.put("req_list", reqList);
		return body;
	}

	static Map<String, Object> depositBody() {
		return depositBody(List.of(item(1, FINTECH_1, 300_000)));
	}

	ResultActions sendDeposit(Map<String, Object> body) throws Exception {
		return mvc.perform(post(URL).header("X-API-Key", KEY).contentType(MediaType.APPLICATION_JSON)
				.content(new JsonMapper().writeValueAsString(body)));
	}

	ResultActions deposit(int n, String fintechUseNum, long amount) throws Exception {
		return sendDeposit(depositBody(List.of(item(n, fintechUseNum, amount))));
	}

	ResultActions deposit() throws Exception {
		return deposit(1, FINTECH_1, 300_000);
	}

	static void expectDeposit(ResultActions result, String rspCode, String bankRspCode) throws Exception {
		result.andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(5))
				.andExpect(jsonPath("$.api_tran_dtm", matchesPattern("\\d{17}")))
				.andExpect(jsonPath("$.rsp_code").value(rspCode))
				.andExpect(jsonPath("$.res_cnt").value("1"))
				.andExpect(jsonPath("$.res_list.length()").value(1))
				.andExpect(jsonPath("$.res_list[0].bank_rsp_code").value(bankRspCode));
	}

	void expectBadRequest(Map<String, Object> body) throws Exception {
		sendDeposit(body).andExpect(status().isBadRequest()).andExpect(content().string(""));
		assertThat(ledgerRows()).isZero();
		assertThat(CALLS).isEmpty();
	}

	void expectUnknownDeposit() throws Exception {
		expectDeposit(deposit(), "A0007", "");
		assertThat(ledger(TRAN_ID)).isEqualTo("RECEIVED - -");
		assertThat(CALLS).hasSize(1);
	}

	@Test
	@DisplayName("성공하면 대장이 DEPOSIT · SUCCEEDED가 되고, 은행에는 고객 줄 · 미결제 줄 적요를 나눠 한 번만 보낸다")
	void 성공() throws Exception {
		ResultActions result = deposit();

		expectDeposit(result, "A0000", "000");
		result.andExpect(jsonPath("$.rsp_message").value(""))
				.andExpect(jsonPath("$.res_list[0].length()").value(6))
				.andExpect(jsonPath("$.res_list[0].tran_no").value("1"))
				.andExpect(jsonPath("$.res_list[0].bank_tran_id").value(TRAN_ID))
				.andExpect(jsonPath("$.res_list[0].bank_tran_date", matchesPattern("\\d{8}")))
				.andExpect(jsonPath("$.res_list[0].bank_rsp_message").value(""))
				.andExpect(jsonPath("$.res_list[0].tran_amt").value("300000"));
		assertThat(ledger(TRAN_ID)).isEqualTo("SUCCEEDED A0000 000");
		assertThat(jdbc.queryForObject("select concat_ws(' ', dlng_type_cd, opbk_user_no, fntc_utztn_no, amt)"
				+ " from tb_opbk_dlng_t", String.class)).isEqualTo("DEPOSIT 1100000001 " + FINTECH_1 + " 300000");
		assertThat(CALLS).containsExactly("/accounts/901-100-000001/transactions?command=deposit " + BANK_KEY
				+ " {\"bankTranId\":\"" + TRAN_ID + "\",\"amount\":300000,\"customerPrintContent\":\"" + PRINT_CONTENT
				+ "\",\"unsettledPrintContent\":\"" + CONTRACT_CONTENT + "\"}");
	}

	@ParameterizedTest
	@CsvSource({
			"wd_print_content, ''", "wd_print_content, 123456789012345678901", "name_check_option, on",
			"tran_dtime, 2026010112000", "tran_dtime, 20260231120000", "tran_dtime, 20260101250000",
			"req_cnt, 0", "req_cnt, 2"})
	@DisplayName("바깥 칸의 형식이 틀리면 본문 없는 400이고 저장도 은행 호출도 없다")
	void 바깥_형식_오류는_400(String field, String value) throws Exception {
		Map<String, Object> body = depositBody();
		body.put(field, value);

		expectBadRequest(body);
	}

	@ParameterizedTest
	@CsvSource({
			"bank_tran_id, t000000000U000000001", "bank_tran_id, T000000000X000000001", "bank_tran_id, T000000000U00000000",
			"print_content, ''", "print_content, '  '", "print_content, 123456789012345678901",
			"tran_amt, 0", "tran_amt, -1", "tran_amt, 1.5", "tran_amt, ''", "tran_amt, 1000000000000",
			"fintech_use_num, 12020260000000000000000", "transfer_purpose, XX"})
	@DisplayName("목록 안의 형식이 틀려도 본문 없는 400이고, 저장도 은행 호출도 없고, 값이 로그에 없다")
	void 목록_안_형식_오류는_400(String field, String value, CapturedOutput output) throws Exception {
		Map<String, Object> item = item(1, FINTECH_1, 300_000);
		item.put(field, value);

		expectBadRequest(depositBody(List.of(item)));

		assertThat(output).doesNotContain(PRINT_CONTENT, "요청고객", FINTECH_1);
	}

	@Test
	@DisplayName("req_list가 0건 · 2건 · null이거나 null이 들어 있으면 400이다")
	void 목록은_정확히_1건() throws Exception {
		expectBadRequest(depositBody(List.of()));
		expectBadRequest(depositBody(List.of(item(1, FINTECH_1, 1), item(2, FINTECH_1, 1))));
		expectBadRequest(depositBody(null));
		expectBadRequest(depositBody(Arrays.asList((Object) null)));
	}

	@Test
	@DisplayName("칸이 하나라도 빠지거나 본문이 깨지면 400이다")
	void 빠진_칸은_400() throws Exception {
		for (String field : depositBody().keySet()) {
			Map<String, Object> body = depositBody();
			body.remove(field);
			expectBadRequest(body);
		}
		for (String field : item(1, FINTECH_1, 1).keySet()) {
			Map<String, Object> item = item(1, FINTECH_1, 1);
			item.remove(field);
			expectBadRequest(depositBody(List.of(item)));
		}
		mvc.perform(post(URL).header("X-API-Key", KEY).contentType(MediaType.APPLICATION_JSON).content("{깨진"))
				.andExpect(status().isBadRequest()).andExpect(content().string(""));
	}

	@Test
	@DisplayName("적요 20자와 금액 12자리는 받는다")
	void 최대_길이() throws Exception {
		Map<String, Object> item = item(1, FINTECH_1, 999_999_999_999L);
		item.put("print_content", "가".repeat(20));
		Map<String, Object> body = depositBody(List.of(item));
		body.put("wd_print_content", "가".repeat(20));

		expectDeposit(sendDeposit(body), "A0000", "000");
	}

	@Test
	@DisplayName("X-API-Key가 없으면 401이고 저장도 은행 호출도 없다")
	void 키가_없으면_401() throws Exception {
		mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON)
				.content(new JsonMapper().writeValueAsString(depositBody()))).andExpect(status().isUnauthorized());

		assertThat(ledgerRows()).isZero();
		assertThat(CALLS).isEmpty();
	}

	@Test
	@DisplayName("등록 계좌가 없거나 해지됐으면 A0304이고 대장 줄도 은행 호출도 없다")
	void 등록_계좌_없음() throws Exception {
		expectDeposit(deposit(1, "999999999999999999999999", 1), "A0304", "");
		jdbc.update("update tb_fntc_bacnt_m set stts_cd = 'CLOSED' where fntc_utztn_no = ?", FINTECH_1);
		expectDeposit(deposit(), "A0304", "");

		assertThat(ledgerRows()).isZero();
		assertThat(CALLS).isEmpty();
	}

	@Test
	@DisplayName("은행이 점검 중이면 A0002 + 143과 은행 코드로 답하고 대장 줄도 은행 호출도 없다")
	void 은행_점검() throws Exception {
		jdbc.update("update tb_bank_stts_m set stts_cd = 'MAINTENANCE', chck_bgng_dt = now() where bank_cd = '901'");

		ResultActions result = deposit();

		expectDeposit(result, "A0002", "143");
		result.andExpect(jsonPath("$.res_list[0].bank_code_tran").value("901"))
				.andExpect(jsonPath("$.res_list[0].bank_rsp_message").value("은행 점검 중"));
		assertThat(ledgerRows()).isZero();
		assertThat(CALLS).isEmpty();
	}

	@Test
	@DisplayName("결과를 모르는 번호를 다시 보내면 은행 점검 · 등록 해지여도 A0326이고 대장은 그대로다")
	void 같은_번호는_다른_검사보다_먼저() throws Exception {
		bankAnswers(500, "");
		expectUnknownDeposit();
		Map<String, Object> before = jdbc.queryForMap("select * from tb_opbk_dlng_t");

		expectDeposit(deposit(), "A0326", "");
		jdbc.update("update tb_bank_stts_m set stts_cd = 'MAINTENANCE', chck_bgng_dt = now() where bank_cd = '901'");
		expectDeposit(deposit(), "A0326", "");
		jdbc.update("update tb_bank_stts_m set stts_cd = 'OPEN', chck_bgng_dt = null");
		jdbc.update("update tb_fntc_bacnt_m set stts_cd = 'CLOSED' where fntc_utztn_no = ?", FINTECH_1);
		expectDeposit(deposit(), "A0326", "");

		assertThat(jdbc.queryForMap("select * from tb_opbk_dlng_t")).isEqualTo(before);
		assertThat(CALLS).hasSize(1);
	}

	@Test
	@DisplayName("출금에 쓴 번호로 입금이 와도 A0326이고 은행을 부르지 않고 출금 줄은 그대로다")
	void 출금에_쓴_번호() throws Exception {
		withdraw();
		Map<String, Object> before = jdbc.queryForMap("select * from tb_opbk_dlng_t");
		CALLS.clear();

		expectDeposit(deposit(), "A0326", "");

		assertThat(CALLS).isEmpty();
		assertThat(jdbc.queryForMap("select * from tb_opbk_dlng_t")).isEqualTo(before);
	}

	@Test
	@DisplayName("같은 번호를 동시에 보내도 한 건만 접수되고 은행은 한 번만 부른다")
	void 같은_번호_동시에() throws Exception {
		List<String> bodies = together(IntStream.range(0, 5).<Callable<ResultActions>>mapToObj(i -> this::deposit).toList());

		assertThat(count(bodies, "A0000")).isEqualTo(1);
		assertThat(count(bodies, "A0326")).isEqualTo(4);
		assertThat(ledgerRows()).isEqualTo(1);
		assertThat(CALLS).hasSize(1);
	}

	@Test
	@DisplayName("입금은 하루 출금 한도를 넘는 금액도 되고, 출금 한도를 줄이지 않는다")
	void 출금_한도와_무관() throws Exception {
		expectDeposit(deposit(1, FINTECH_1, 10_000_001), "A0000", "000");

		expect(withdraw(2, FINTECH_1, 10_000_000), "A0000", "000", "0");
	}

	@ParameterizedTest
	@CsvSource({"404, 계좌를 찾을 수 없습니다.", "410, 해지된 계좌입니다.", "422, 입금할 수 없는 계좌입니다.", "423, 정지된 계좌입니다."})
	@DisplayName("은행이 거절하면 A0002와 그 코드로 답하고 대장에 REJECTED로 저장한다")
	void 은행_거절(String code, String message) throws Exception {
		bankCode(code);

		ResultActions result = deposit();

		expectDeposit(result, "A0002", code);
		result.andExpect(jsonPath("$.res_list[0].bank_rsp_message").value(message))
				.andExpect(jsonPath("$.res_list[0].bank_code_tran").doesNotExist());
		assertThat(ledger(TRAN_ID)).isEqualTo("REJECTED A0002 " + code);
	}

	@ParameterizedTest
	@ValueSource(strings = {"400", "409"})
	@DisplayName("은행이 처리 중(400)이거나 내용이 다르다(409)고 하면 A0001 + 400이고 대장은 RECEIVED 그대로다")
	void 은행_처리_중(String code) throws Exception {
		bankCode(code);

		expectDeposit(deposit(), "A0001", "400");

		assertThat(ledger(TRAN_ID)).isEqualTo("RECEIVED - -");
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {
			"500 | ''", "302 | {\"bankRspCode\":\"000\"}", "200 | {깨진 본문", "200 | ''", "200 | {}",
			"200 | {\"bankRspCode\":\"\"}", "200 | {\"bankRspCode\":\"429\"}", "200 | {\"bankRspCode\":\"999\"}"})
	@DisplayName("은행이 5xx · 3xx · 깨진 본문 · 429나 모르는 코드로 답하면 A0007이고 대장은 RECEIVED 그대로다")
	void 은행_결과_모름(int status, String body) throws Exception {
		bankAnswers(status, body);

		expectUnknownDeposit();
	}

	@Test
	@DisplayName("은행이 답하지 않고 끊으면 다시 보내지 않고 A0007이고 대장은 RECEIVED 그대로다")
	void 은행_응답_없음() throws Exception {
		answer = exchange -> exchange.close();

		expectUnknownDeposit();
	}

	@ParameterizedTest
	@ValueSource(ints = {400, 401, 404})
	@DisplayName("은행 HTTP 4xx는 설정 오류라 본문 없는 500이고 대장은 RECEIVED 그대로다")
	void 은행_설정_오류(int status, CapturedOutput output) throws Exception {
		bankAnswers(status, "");

		deposit().andExpect(status().isInternalServerError()).andExpect(content().string(""));

		assertThat(ledger(TRAN_ID)).isEqualTo("RECEIVED - -");
		assertThat(output).contains("입금이체 은행 설정 오류", "bank_tran_id=" + TRAN_ID).doesNotContain(BANK_KEY);
	}

	@Test
	@DisplayName("은행을 부르는 동안 다른 처리가 먼저 확정했으면 결과를 덮어쓰지 않는다")
	void 먼저_확정된_결과는_그대로() throws Exception {
		HttpHandler ok = answer;
		answer = exchange -> {
			jdbc.update("update tb_opbk_dlng_t set stts_cd = 'CLOSED', bank_rspns_cd = '813'");
			ok.handle(exchange);
		};

		deposit().andExpect(status().isOk());

		assertThat(ledger(TRAN_ID)).isEqualTo("CLOSED - 813");
	}

	@Test
	@DisplayName("은행을 부르기 전에 접수가 커밋돼 있고, 부르는 동안 붙잡은 DB 연결이 없다")
	void 은행_호출은_트랜잭션_밖() throws Exception {
		HikariDataSource pool = dataSource.unwrap(HikariDataSource.class);
		AtomicInteger active = new AtomicInteger(-1);
		AtomicReference<String> ledger = new AtomicReference<>();
		HttpHandler ok = answer;
		answer = exchange -> {
			active.set(pool.getHikariPoolMXBean().getActiveConnections());
			ledger.set(ledger(TRAN_ID));
			ok.handle(exchange);
		};

		expectDeposit(deposit(), "A0000", "000");

		assertThat(active).hasValue(0);
		assertThat(ledger).hasValue("RECEIVED - -");
	}

	@Test
	@DisplayName("성공하든 실패하든 계좌번호 · 예금주 · 핀테크이용번호 · 사용자 번호 · 적요 · 요청 고객은 로그에 남지 않는다")
	void 로그에_안_남음(CapturedOutput output) throws Exception {
		deposit();
		deposit();
		int n = 2;
		for (int status : new int[] {401, 404, 500}) {
			bankAnswers(status, "{\"accountNo\":\"901-100-000001\"}");
			deposit(n++, FINTECH_1, 1);
		}
		bankAnswers(200, "{\"accountNo\":\"901-100-000001\", 깨짐");
		deposit(n++, FINTECH_1, 1);
		bankCode("901-100-000001");
		deposit(n, FINTECH_1, 1);

		assertThat(output)
				.contains("입금이체 bank_tran_id=" + TRAN_ID + " bank=901 rsp_code=A0000 bank_rsp_code=000 tran_amt=300000")
				.doesNotContain("901-100-000001", FINTECH_1, "테스트일", "1100000001", PRINT_CONTENT, "요청고객", "REQCLIENT1",
						"00012345678", KEY, BANK_KEY);
	}

}
