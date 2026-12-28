package com.br.openbanking.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.zaxxer.hikari.HikariDataSource;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.json.JsonMapper;

// 장애 시연 스위치(X-Mock-Fault). 늦은 답 1초, 늦은 은행 호출 3초로 줄여서 본다
@TestPropertySource(properties = {
		"openbanking.mock-fault.answer-delay=1s", "openbanking.mock-fault.late-call-delay=3s"})
class TransferMockFaultApiTests extends TransferApiTestSupport {

	static final String WITHDRAW = "1";
	static final String DEPOSIT = "2";
	static final long AMOUNT = 300_000;

	static MockHttpServletRequestBuilder request(String url, Object body) {
		return post(url).contentType(MediaType.APPLICATION_JSON).content(new JsonMapper().writeValueAsString(body));
	}

	static MockHttpServletRequestBuilder transfer(String kind, String fintechUseNum, long amount) {
		return kind.equals(WITHDRAW)
				? request("/v2.0/transfer/withdraw/fin_num", body(TRAN_ID, fintechUseNum, amount))
				: request(TransferDepositApiTests.URL,
						TransferDepositApiTests.depositBody(List.of(TransferDepositApiTests.item(1, fintechUseNum, amount))));
	}

	ResultActions sendFault(String kind, String fault, String fintechUseNum, long amount) throws Exception {
		return mvc.perform(transfer(kind, fintechUseNum, amount).header("X-API-Key", KEY).header("X-Mock-Fault", fault));
	}

	ResultActions sendFault(String kind, String fault) throws Exception {
		return sendFault(kind, fault, FINTECH_1, AMOUNT);
	}

	static void expectCode(String kind, ResultActions result, String rspCode, String bankRspCode) throws Exception {
		result.andExpect(status().isOk()).andExpect(jsonPath("$.rsp_code").value(rspCode))
				.andExpect(jsonPath(kind.equals(WITHDRAW) ? "$.bank_rsp_code" : "$.res_list[0].bank_rsp_code").value(bankRspCode));
	}

	// 늦은 답: 정한 1초 전에는 오지 않고 A0007이다
	void expectLateAnswer(String kind, String fault) throws Exception {
		long startedAt = System.nanoTime();
		ResultActions result = sendFault(kind, fault);
		assertThat((System.nanoTime() - startedAt) / 1_000_000).isGreaterThanOrEqualTo(1000L);
		expectCode(kind, result, "A0007", "");
	}

	void expectResult(String kind, String rspCode, String bankRspCode) throws Exception {
		mvc.perform(request(TransferResultApiTests.URL,
				TransferResultApiTests.resultBody(kind, List.of(TransferResultApiTests.item(1, AMOUNT)))).header("X-API-Key", KEY)
				.header("X-Mock-Fault", "REJECT"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.rsp_code").value(rspCode))
				.andExpect(jsonPath("$.res_list[0].bank_rsp_code").value(bankRspCode));
	}

	void received31SecondsAgo() {
		jdbc.update("update tb_opbk_dlng_t set crt_dt = current_timestamp(3) - interval 31 second");
	}

	@ParameterizedTest
	@ValueSource(strings = {WITHDRAW, DEPOSIT})
	@DisplayName("REJECT는 은행을 부르지 않고 바로 422 거절로 저장하며, 결과조회도 같은 422다")
	void 거절(String kind) throws Exception {
		long startedAt = System.nanoTime();
		ResultActions result = sendFault(kind, "REJECT");

		assertThat((System.nanoTime() - startedAt) / 1_000_000).isLessThan(1000L);
		expectCode(kind, result, "A0002", "422");
		assertThat(ledger(TRAN_ID)).isEqualTo("REJECTED A0002 422");
		expectResult(kind, "A0002", "422");
		assertThat(CALLS).isEmpty();
	}

	@Test
	@DisplayName("REJECT 출금의 응답은 남은 한도까지 은행이 422로 거절했을 때와 같다")
	void 거절_응답은_은행_거절과_같음() throws Exception {
		bankCode("422");
		String[] bodies = new String[2];
		for (int i = 0; i < 2; i++) {
			ResultActions result = i == 0 ? withdraw() : sendFault(WITHDRAW, "REJECT");
			expect(result, "A0002", "422", "10000000");
			bodies[i] = result.andReturn().getResponse().getContentAsString().replaceAll("\"api_tran_dtm\":\"\\d+\"", "");
			jdbc.update("delete from tb_opbk_dlng_t");
		}

		assertThat(bodies[1]).isEqualTo(bodies[0]);
	}

	@ParameterizedTest
	@ValueSource(strings = {WITHDRAW, DEPOSIT})
	@DisplayName("NO_RESPONSE_BEFORE는 접수만 남기고 은행을 부르지 않는다. 30초 뒤 결과조회가 813으로 닫는다")
	void 은행에_안_닿음(String kind) throws Exception {
		expectLateAnswer(kind, "NO_RESPONSE_BEFORE");
		assertThat(ledger(TRAN_ID)).isEqualTo("RECEIVED - -");
		assertThat(CALLS).isEmpty();

		received31SecondsAgo();
		bankCode("813");
		expectResult(kind, "A0002", "813");
		assertThat(ledger(TRAN_ID)).isEqualTo("CLOSED A0002 813");
	}

	@ParameterizedTest
	@CsvSource({"1, 000, SUCCEEDED, A0000", "2, 000, SUCCEEDED, A0000", "1, 423, REJECTED, A0002", "2, 423, REJECTED, A0002"})
	@DisplayName("NO_RESPONSE_AFTER는 은행을 한 번 불러 결과를 저장하고 늦게 답한다. 바로 결과조회하면 은행 결과대로다")
	void 처리_뒤_응답_사라짐(String kind, String bankRspCode, String ledgerStatus, String rspCode) throws Exception {
		bankCode(bankRspCode);

		expectLateAnswer(kind, "NO_RESPONSE_AFTER");

		assertThat(ledger(TRAN_ID)).isEqualTo(ledgerStatus + " " + rspCode + " " + bankRspCode);
		expectResult(kind, rspCode, bankRspCode);
		assertThat(CALLS).hasSize(1);
	}

	@ParameterizedTest
	@ValueSource(strings = {WITHDRAW, DEPOSIT})
	@DisplayName("LATE는 접수만 하고 답한 뒤, 정한 시간이 지나면 은행을 한 번 불러 결과를 저장한다")
	void 늦게_도착(String kind) throws Exception {
		expectLateAnswer(kind, "LATE");
		assertThat(ledger(TRAN_ID)).isEqualTo("RECEIVED - -");
		assertThat(CALLS).isEmpty();

		await().atMost(Duration.ofSeconds(10)).until(() -> ledger(TRAN_ID).equals("SUCCEEDED A0000 000"));
		assertThat(CALLS).hasSize(1);
	}

	@ParameterizedTest
	@ValueSource(strings = {WITHDRAW, DEPOSIT})
	@DisplayName("LATE가 은행을 부르기 전에 결과조회가 번호를 닫았으면 CLOSED 그대로이고, 늦은 813은 INFO로만 남는다")
	void 닫힌_뒤_늦게_도착(String kind, CapturedOutput output) throws Exception {
		expectLateAnswer(kind, "LATE");
		received31SecondsAgo();
		bankCode("813");
		expectResult(kind, "A0002", "813");
		assertThat(CALLS).hasSize(1);

		await().atMost(Duration.ofSeconds(10)).until(() -> output.getOut().contains("닫힌 번호로 은행에 늦게 도착했다"));

		assertThat(CALLS).hasSize(2);
		assertThat(ledger(TRAN_ID)).isEqualTo("CLOSED A0002 813");
		assertThat(output.getOut().lines().filter(line -> line.contains("WARN") && line.contains(TRAN_ID)))
				.singleElement().asString().contains("장애 시연 bank_tran_id=" + TRAN_ID + " fault=LATE");
	}

	@ParameterizedTest
	@ValueSource(strings = {"NO_RESPONSE_BEFORE", "NO_RESPONSE_AFTER", "LATE"})
	@DisplayName("늦은 답을 기다리는 동안 접수는 커밋돼 있고 붙잡은 DB 연결이 없다")
	void 기다리는_동안_연결_없음(String fault) throws Exception {
		HikariDataSource pool = dataSource.unwrap(HikariDataSource.class);
		CompletableFuture<Void> answer = CompletableFuture.runAsync(() -> {
			try {
				sendFault(WITHDRAW, fault);
			} catch (Exception e) {
				throw new IllegalStateException(e);
			}
		});
		await().pollInterval(Duration.ofMillis(20)).until(() -> ledgerRows() == 1);
		Thread.sleep(400);

		assertThat(pool.getHikariPoolMXBean().getActiveConnections()).isZero();
		assertThat(answer).isNotDone();

		answer.join();
		if (fault.equals("LATE")) {
			await().atMost(Duration.ofSeconds(10)).until(() -> ledger(TRAN_ID).startsWith("SUCCEEDED"));
		}
	}

	@ParameterizedTest
	@ValueSource(strings = {"REJECT", "NO_RESPONSE_BEFORE", "NO_RESPONSE_AFTER", "LATE"})
	@DisplayName("같은 번호 · 등록 계좌 없음 · 은행 점검 · 한도 초과는 헤더가 있어도 원래 답을 바로 준다")
	void 접수되지_않으면_장애_없음(String fault, CapturedOutput output) throws Exception {
		long startedAt = System.nanoTime();
		for (String kind : new String[] {WITHDRAW, DEPOSIT}) {
			expectCode(kind, sendFault(kind, fault, "999999999999999999999999", 1), "A0304", "");
			jdbc.update("update tb_bank_stts_m set stts_cd = 'MAINTENANCE', chck_bgng_dt = now()");
			expectCode(kind, sendFault(kind, fault), "A0002", kind.equals(WITHDRAW) ? "113" : "143");
			jdbc.update("update tb_bank_stts_m set stts_cd = 'OPEN', chck_bgng_dt = null");
		}
		assertThat(ledgerRows()).isZero();
		expect(sendFault(WITHDRAW, fault, FINTECH_1, 10_000_001), "A0002", "429", "10000000");
		for (String kind : new String[] {WITHDRAW, DEPOSIT}) {
			expectCode(kind, sendFault(kind, fault), "A0326", "");
		}

		assertThat((System.nanoTime() - startedAt) / 1_000_000).isLessThan(1000L);
		assertThat(ledger(TRAN_ID)).isEqualTo("REJECTED A0002 429");
		assertThat(CALLS).isEmpty();
		assertThat(output).doesNotContain("장애 시연");
	}

	@ParameterizedTest
	@ValueSource(strings = {"", "no_response_before", "NO_RESPONSE_", "REJECT,LATE", "몰래넣은값"})
	@DisplayName("모르는 값은 본문 없는 400이고 저장도 은행 호출도 없고, 받은 값이 로그에 없다")
	void 모르는_값은_400(String fault, CapturedOutput output) throws Exception {
		for (String kind : new String[] {WITHDRAW, DEPOSIT}) {
			sendFault(kind, fault).andExpect(status().isBadRequest()).andExpect(content().string(""));
		}

		assertThat(ledgerRows()).isZero();
		assertThat(CALLS).isEmpty();
		if (!fault.isEmpty()) {
			assertThat(output).doesNotContain(fault);
		}
	}

	@Test
	@DisplayName("결과조회는 헤더를 보지 않는다. 모르는 값이 붙어도 정상이다")
	void 결과조회는_헤더를_안_봄() throws Exception {
		withdraw();

		expectResult(WITHDRAW, "A0000", "000");
		mvc.perform(request(TransferResultApiTests.URL, TransferResultApiTests.resultBody(WITHDRAW,
				List.of(TransferResultApiTests.item(1, AMOUNT)))).header("X-API-Key", KEY).header("X-Mock-Fault", "모르는값"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.rsp_code").value("A0000"));
	}

	@Test
	@DisplayName("헤더가 있어도 X-API-Key가 없으면 401이고 아무것도 저장하지 않는다")
	void 키가_없으면_401() throws Exception {
		for (String kind : new String[] {WITHDRAW, DEPOSIT}) {
			mvc.perform(transfer(kind, FINTECH_1, AMOUNT).header("X-Mock-Fault", "REJECT")).andExpect(status().isUnauthorized());
		}

		assertThat(ledgerRows()).isZero();
	}

	@ParameterizedTest
	@ValueSource(strings = {"REJECT", "NO_RESPONSE_BEFORE", "NO_RESPONSE_AFTER", "LATE"})
	@DisplayName("장애를 내면 거래번호와 장애 이름만 WARN으로 남고 계좌번호 · 이름 · 핀테크이용번호 · 적요는 남지 않는다")
	void 로그에_안_남음(String fault, CapturedOutput output) throws Exception {
		for (String kind : new String[] {WITHDRAW, DEPOSIT}) {
			jdbc.update("delete from tb_opbk_dlng_t");
			sendFault(kind, fault);
			if (fault.equals("LATE")) {
				await().atMost(Duration.ofSeconds(10)).until(() -> ledger(TRAN_ID).startsWith("SUCCEEDED"));
			}
		}

		assertThat(output).contains("장애 시연 bank_tran_id=" + TRAN_ID + " fault=" + fault)
				.doesNotContain("901-100-000001", FINTECH_1, "테스트일", "1100000001", WD_CONTENT, "바로바로 보낸이", "요청고객",
						KEY, BANK_KEY);
	}

}
