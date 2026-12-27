package com.br.openbanking.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.br.openbanking.TestcontainersConfiguration;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import com.zaxxer.hikari.HikariDataSource;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.json.JsonMapper;

// dev 프로필의 시드(가짜 이름 · 가짜 키) 위에서 가짜 은행 서버를 붙여 출금이체를 HTTP로 본다
// 커밋 · 잠금 · 동시 요청을 봐야 해서 테스트 트랜잭션으로 감싸지 않고, 테스트마다 접수 대장을 비운다
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("dev")
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
@SpringBootTest(properties = {
		"MOCK_OPENBANKING_API_KEY=" + TransferWithdrawApiTests.KEY,
		"MOCK_OPENBANKING_ACCOUNT_ENC_KEY=ZWVlZWVlZWVlZWVlZWVlZWVlZWVlZWVlZWVlZWVlZWU=",
		"MOCK_OPENBANKING_ACCOUNT_HASH_KEY=aGhoaGhoaGhoaGhoaGhoaGhoaGhoaGhoaGhoaGhoaGg=",
		"MOCK_BANK_API_KEY=" + TransferWithdrawApiTests.BANK_KEY,
		"SEED_NAME_01=테스트일", "SEED_NAME_02=테스트이", "SEED_NAME_03=테스트삼", "SEED_NAME_04=테스트사",
		"SEED_NAME_05=테스트오", "SEED_NAME_06=테스트육", "SEED_NAME_07=테스트칠", "SEED_NAME_08=테스트팔"})
class TransferWithdrawApiTests {

	static final String KEY = "transfer-api-test-key";
	static final String BANK_KEY = "fake-bank-key";
	static final String TRAN_ID = "T000000000U000000001";
	static final String FINTECH_1 = "120202600000000000000001";
	// 사용자 1의 은행 B 등록 계좌(합산 테스트에서만 넣는다)
	static final String FINTECH_1_BANK_B = "120202610000000000000001";
	static final String WD_CONTENT = "바로바로 받는이";
	static final String DPS_CONTENT = "T7";
	static final ZoneId KST = ZoneId.of("Asia/Seoul");

	// 은행 A · B 자리의 가짜 서버. 받은 요청의 「주소 키 본문」을 모은다
	static final HttpServer BANK = startBank();
	static final List<String> CALLS = new CopyOnWriteArrayList<>();
	static volatile HttpHandler answer;

	@Autowired
	MockMvc mvc;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	DataSource dataSource;

	static HttpServer startBank() {
		try {
			HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
			server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
			server.createContext("/", exchange -> {
				CALLS.add(exchange.getRequestURI() + " " + exchange.getRequestHeaders().getFirst("X-API-Key") + " "
						+ new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
				answer.handle(exchange);
			});
			server.start();
			return server;
		} catch (IOException e) {
			throw new IllegalStateException(e);
		}
	}

	@DynamicPropertySource
	static void bankProperties(DynamicPropertyRegistry registry) {
		registry.add("MOCK_BANK_A_URL", () -> "http://127.0.0.1:" + BANK.getAddress().getPort());
		registry.add("MOCK_BANK_B_URL", () -> "http://127.0.0.1:" + BANK.getAddress().getPort());
	}

	@BeforeEach
	void reset() {
		jdbc.update("delete from tb_opbk_dlng_t");
		jdbc.update("delete from tb_fntc_bacnt_m where fntc_utztn_no = ?", FINTECH_1_BANK_B);
		jdbc.update("update tb_fntc_bacnt_m set stts_cd = 'ACTIVE'");
		jdbc.update("update tb_bank_stts_m set stts_cd = 'OPEN', chck_bgng_dt = null");
		CALLS.clear();
		bankCode("000");
	}

	@AfterAll
	static void stopBank() {
		BANK.stop(0);
	}

	static void bankCode(String code) {
		bankAnswers(200, "{\"bankTranId\":\"" + TRAN_ID + "\",\"bankRspCode\":\"" + code + "\"}");
	}

	static void bankAnswers(int status, String body) {
		answer = exchange -> {
			byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
			exchange.getResponseBody().write(bytes);
			exchange.close();
		};
	}

	static String tranId(int n) {
		return String.format("T000000000U%09d", n);
	}

	static Map<String, String> body(String tranId, String fintechUseNum, long amount) {
		Map<String, String> body = new LinkedHashMap<>();
		body.put("bank_tran_id", tranId);
		body.put("cntr_account_type", "N");
		body.put("cntr_account_num", "00012345678");
		body.put("dps_print_content", DPS_CONTENT);
		body.put("fintech_use_num", fintechUseNum);
		body.put("wd_print_content", WD_CONTENT);
		body.put("tran_amt", String.valueOf(amount));
		body.put("tran_dtime", "20260101120000");
		body.put("req_client_name", "요청고객");
		body.put("req_client_num", "REQCLIENT1");
		body.put("transfer_purpose", "TR");
		return body;
	}

	ResultActions send(Map<String, String> body) throws Exception {
		return mvc.perform(post("/v2.0/transfer/withdraw/fin_num").header("X-API-Key", KEY)
				.contentType(MediaType.APPLICATION_JSON).content(new JsonMapper().writeValueAsString(body)));
	}

	ResultActions withdraw(int n, String fintechUseNum, long amount) throws Exception {
		return send(body(tranId(n), fintechUseNum, amount));
	}

	ResultActions withdraw() throws Exception {
		return withdraw(1, FINTECH_1, 300_000);
	}

	static void expect(ResultActions result, String rspCode, String bankRspCode, String remain) throws Exception {
		result.andExpect(status().isOk())
				.andExpect(jsonPath("$.api_tran_dtm", matchesPattern("\\d{17}")))
				.andExpect(jsonPath("$.rsp_code").value(rspCode))
				.andExpect(jsonPath("$.bank_rsp_code").value(bankRspCode))
				.andExpect(jsonPath("$.wd_limit_remain_amt").value(remain));
	}

	// 「상태 응답코드 은행응답코드」
	String ledger(String tranId) {
		return jdbc.queryForObject("select concat_ws(' ', stts_cd, ifnull(rspns_cd, '-'), ifnull(bank_rspns_cd, '-'))"
				+ " from tb_opbk_dlng_t where bank_dlng_id = ?", String.class, tranId);
	}

	int ledgerRows() {
		return jdbc.queryForObject("select count(*) from tb_opbk_dlng_t", Integer.class);
	}

	// 접수 대장에 지난 출금을 직접 넣는다
	void insertPast(int n, long amount, String status, String bankRspCode, Instant createdAt) {
		jdbc.update("insert into tb_opbk_dlng_t (bank_dlng_id, dlng_type_cd, opbk_user_no, fntc_utztn_no, amt, stts_cd, bank_rspns_cd, crt_dt)"
				+ " values (?, 'WITHDRAW', '1100000001', ?, ?, ?, ?, ?)", tranId(n), FINTECH_1, amount, status, bankRspCode,
				DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS").withZone(ZoneOffset.UTC).format(createdAt));
	}

	// 동시에 출발시켜 응답 본문을 모은다
	List<String> together(List<Callable<ResultActions>> calls) throws Exception {
		CountDownLatch start = new CountDownLatch(1);
		try (ExecutorService pool = Executors.newFixedThreadPool(calls.size())) {
			List<Future<String>> futures = new ArrayList<>();
			for (Callable<ResultActions> call : calls) {
				futures.add(pool.submit(() -> {
					start.await();
					return call.call().andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
				}));
			}
			start.countDown();
			List<String> bodies = new ArrayList<>();
			for (Future<String> future : futures) {
				bodies.add(future.get(30, TimeUnit.SECONDS));
			}
			return bodies;
		}
	}

	static long count(List<String> bodies, String rspCode) {
		return bodies.stream().filter(body -> body.contains("\"rsp_code\":\"" + rspCode + "\"")).count();
	}

	@Test
	@DisplayName("성공하면 대장이 SUCCEEDED가 되고, 은행에는 고객 줄 · 미결제 줄 적요를 나눠 한 번만 보낸다")
	void 성공() throws Exception {
		ResultActions result = withdraw();

		expect(result, "A0000", "000", "9700000");
		result.andExpect(jsonPath("$.length()").value(9))
				.andExpect(jsonPath("$.rsp_message").value(""))
				.andExpect(jsonPath("$.bank_tran_id").value(TRAN_ID))
				.andExpect(jsonPath("$.bank_tran_date", matchesPattern("\\d{8}")))
				.andExpect(jsonPath("$.bank_rsp_message").value(""))
				.andExpect(jsonPath("$.tran_amt").value("300000"));
		assertThat(ledger(TRAN_ID)).isEqualTo("SUCCEEDED A0000 000");
		assertThat(CALLS).containsExactly("/accounts/901-100-000001/transactions?command=withdrawal " + BANK_KEY
				+ " {\"bankTranId\":\"" + TRAN_ID + "\",\"amount\":300000,\"customerPrintContent\":\"" + WD_CONTENT
				+ "\",\"unsettledPrintContent\":\"" + DPS_CONTENT + "\"}");
	}

	@ParameterizedTest
	@CsvSource({
			"bank_tran_id, t000000000U000000001", "bank_tran_id, T000000000X000000001", "bank_tran_id, T000000000U00000000",
			"wd_print_content, ''", "wd_print_content, '  '", "wd_print_content, 열다섯글자가되는출금통장적요글",
			"dps_print_content, ''", "dps_print_content, 123456789012345678901",
			"tran_amt, 0", "tran_amt, -1", "tran_amt, 1.5", "tran_amt, ''", "tran_amt, 1000000000000",
			"fintech_use_num, 12020260000000000000000", "tran_dtime, 2026010112000",
			"tran_dtime, 20260231120000", "tran_dtime, 20260101250000", "tran_dtime, 20260101126000", "tran_dtime, 20260229120000",
			"transfer_purpose, XX"})
	@DisplayName("형식이 틀리면 본문 없는 400이고, 저장도 은행 호출도 없고, 값이 로그에 없다")
	void 형식_오류는_400(String field, String value, CapturedOutput output) throws Exception {
		Map<String, String> body = body(TRAN_ID, FINTECH_1, 300_000);
		body.put(field, value);

		send(body).andExpect(status().isBadRequest()).andExpect(content().string(""));

		assertThat(ledgerRows()).isZero();
		assertThat(CALLS).isEmpty();
		assertThat(output).doesNotContain(WD_CONTENT, "요청고객", FINTECH_1);
	}

	@Test
	@DisplayName("칸이 하나라도 빠지거나 본문이 깨지면 400이다")
	void 빠진_칸은_400() throws Exception {
		for (String field : body(TRAN_ID, FINTECH_1, 1).keySet()) {
			Map<String, String> body = body(TRAN_ID, FINTECH_1, 1);
			body.remove(field);
			send(body).andExpect(status().isBadRequest());
		}
		mvc.perform(post("/v2.0/transfer/withdraw/fin_num").header("X-API-Key", KEY)
				.contentType(MediaType.APPLICATION_JSON).content("{깨진")).andExpect(status().isBadRequest());

		assertThat(ledgerRows()).isZero();
		assertThat(CALLS).isEmpty();
	}

	@Test
	@DisplayName("적요 14자 · 20자는 받는다")
	void 적요_최대_길이() throws Exception {
		Map<String, String> body = body(TRAN_ID, FINTECH_1, 1);
		body.put("wd_print_content", "가".repeat(14));
		body.put("dps_print_content", "가".repeat(20));

		expect(send(body), "A0000", "000", "9999999");
	}

	@Test
	@DisplayName("윤년 2월 29일은 있는 날짜라 받는다")
	void 윤년_요청_시각() throws Exception {
		Map<String, String> body = body(TRAN_ID, FINTECH_1, 1);
		body.put("tran_dtime", "20280229120000");

		expect(send(body), "A0000", "000", "9999999");
	}

	@Test
	@DisplayName("X-API-Key가 없으면 401이고 아무것도 저장하지 않는다")
	void 키가_없으면_401() throws Exception {
		mvc.perform(post("/v2.0/transfer/withdraw/fin_num").contentType(MediaType.APPLICATION_JSON)
				.content(new JsonMapper().writeValueAsString(body(TRAN_ID, FINTECH_1, 1)))).andExpect(status().isUnauthorized());

		assertThat(ledgerRows()).isZero();
	}

	@Test
	@DisplayName("등록 계좌가 없거나 해지됐으면 A0304이고 대장 줄도 은행 호출도 없다")
	void 등록_계좌_없음() throws Exception {
		expect(withdraw(1, "999999999999999999999999", 1), "A0304", "", "");
		jdbc.update("update tb_fntc_bacnt_m set stts_cd = 'CLOSED' where fntc_utztn_no = ?", FINTECH_1);
		expect(withdraw(), "A0304", "", "");

		assertThat(ledgerRows()).isZero();
		assertThat(CALLS).isEmpty();
	}

	@Test
	@DisplayName("은행이 점검 중이면 A0002 + 113과 은행 코드로 답하고 대장 줄도 은행 호출도 없다")
	void 은행_점검() throws Exception {
		jdbc.update("update tb_bank_stts_m set stts_cd = 'MAINTENANCE', chck_bgng_dt = now() where bank_cd = '901'");

		ResultActions result = withdraw();

		expect(result, "A0002", "113", "");
		result.andExpect(jsonPath("$.bank_code_tran").value("901"))
				.andExpect(jsonPath("$.bank_rsp_message").value("은행 점검 중"));
		assertThat(ledgerRows()).isZero();
		assertThat(CALLS).isEmpty();
	}

	@Test
	@DisplayName("같은 번호를 다시 보내면 내용이 달라도 A0326이고 은행은 한 번만 부르고 첫 결과가 그대로다")
	void 같은_번호_다시() throws Exception {
		withdraw();

		expect(withdraw(), "A0326", "", "");
		expect(withdraw(1, "120202600000000000000003", 5), "A0326", "", "");

		assertThat(CALLS).hasSize(1);
		assertThat(ledger(TRAN_ID)).isEqualTo("SUCCEEDED A0000 000");
		assertThat(jdbc.queryForObject("select amt from tb_opbk_dlng_t", Long.class)).isEqualTo(300_000);
	}

	@Test
	@DisplayName("결과를 모르는 번호를 다시 보내면 은행 점검 · 등록 해지 · 없는 핀테크이용번호여도 A0326이고 대장은 그대로다")
	void 같은_번호는_다른_검사보다_먼저() throws Exception {
		bankAnswers(500, "");
		expectUnknown();
		Map<String, Object> before = jdbc.queryForMap("select * from tb_opbk_dlng_t");

		jdbc.update("update tb_bank_stts_m set stts_cd = 'MAINTENANCE', chck_bgng_dt = now() where bank_cd = '901'");
		expect(withdraw(), "A0326", "", "");
		jdbc.update("update tb_bank_stts_m set stts_cd = 'OPEN', chck_bgng_dt = null");
		jdbc.update("update tb_fntc_bacnt_m set stts_cd = 'CLOSED' where fntc_utztn_no = ?", FINTECH_1);
		expect(withdraw(), "A0326", "", "");
		expect(withdraw(1, "999999999999999999999999", 300_000), "A0326", "", "");

		assertThat(jdbc.queryForMap("select * from tb_opbk_dlng_t")).isEqualTo(before);
		assertThat(CALLS).hasSize(1);
	}

	@Test
	@DisplayName("같은 번호를 동시에 보내도 한 건만 접수되고 은행은 한 번만 부른다")
	void 같은_번호_동시에() throws Exception {
		List<String> bodies = together(IntStream.range(0, 5).<Callable<ResultActions>>mapToObj(i -> this::withdraw).toList());

		assertThat(count(bodies, "A0000")).isEqualTo(1);
		assertThat(count(bodies, "A0326")).isEqualTo(4);
		assertThat(CALLS).hasSize(1);
	}

	@Test
	@DisplayName("하루 한도까지는 되고, 넘으면 429 거절로 저장하고 은행을 부르지 않는다. 거절된 출금은 합계에서 빠진다")
	void 한도_초과() throws Exception {
		expect(withdraw(1, FINTECH_1, 9_000_000), "A0000", "000", "1000000");
		expect(withdraw(2, FINTECH_1, 1_000_001), "A0002", "429", "1000000");
		assertThat(ledger(tranId(2))).isEqualTo("REJECTED A0002 429");
		assertThat(CALLS).hasSize(1);

		// 거절된 1,000,001원은 세지 않아 남은 100만 원을 다 쓸 수 있다
		expect(withdraw(3, FINTECH_1, 1_000_000), "A0000", "000", "0");
		expect(withdraw(4, FINTECH_1, 1), "A0002", "429", "0");
		assertThat(CALLS).hasSize(2);
		// 다른 사용자의 한도는 그대로다
		expect(withdraw(5, "120202600000000000000003", 10_000_000), "A0000", "000", "0");
	}

	@Test
	@DisplayName("은행이 거절한 출금은 한도에서 빠지고, 결과를 모르는 출금은 한도에 들어간다")
	void 은행_거절은_한도에서_빠짐() throws Exception {
		bankCode("422");
		withdraw(1, FINTECH_1, 9_000_000);
		bankAnswers(500, "");
		withdraw(2, FINTECH_1, 6_000_000);
		bankCode("000");

		expect(withdraw(3, FINTECH_1, 4_000_001), "A0002", "429", "4000000");
		expect(withdraw(4, FINTECH_1, 4_000_000), "A0000", "000", "0");
	}

	@Test
	@DisplayName("동시에 두 건을 보내 합계가 한도를 넘으면 한 건만 나간다")
	void 한도_동시에() throws Exception {
		List<String> bodies = together(List.of(() -> withdraw(1, FINTECH_1, 6_000_000), () -> withdraw(2, FINTECH_1, 6_000_000)));

		assertThat(count(bodies, "A0000")).isEqualTo(1);
		assertThat(bodies).filteredOn(body -> body.contains("\"bank_rsp_code\":\"429\"")).hasSize(1);
		assertThat(CALLS).hasSize(1);
	}

	@Test
	@DisplayName("은행 A와 은행 B 출금을 합쳐 한도를 센다")
	void 한도_은행_합산() throws Exception {
		jdbc.update("insert into tb_fntc_bacnt_m (fntc_utztn_no, opbk_user_no, bank_cd, bacnt_no_enc, bacnt_no_hash, dpstr_nm, stts_cd)"
				+ " select ?, '1100000001', '902', bacnt_no_enc, bacnt_no_hash, '테스트일', 'ACTIVE' from tb_fntc_bacnt_m"
				+ " where fntc_utztn_no = '120202600000000000000002'", FINTECH_1_BANK_B);

		expect(withdraw(1, FINTECH_1, 6_000_000), "A0000", "000", "4000000");
		expect(withdraw(2, FINTECH_1_BANK_B, 6_000_000), "A0002", "429", "4000000");
		expect(withdraw(3, FINTECH_1_BANK_B, 4_000_000), "A0000", "000", "0");
	}

	@Test
	@DisplayName("하루는 한국 0시부터다. 0시 직전 출금은 빠지고 0시 정각 출금은 들어간다")
	void 한도_한국_0시() throws Exception {
		Instant midnight = LocalDate.now(KST).atStartOfDay(KST).toInstant();
		insertPast(1, 10_000_000, "SUCCEEDED", "000", midnight.minusMillis(1));
		insertPast(2, 3_000_000, "SUCCEEDED", "000", midnight);

		expect(withdraw(3, FINTECH_1, 7_000_001), "A0002", "429", "7000000");
		expect(withdraw(4, FINTECH_1, 7_000_000), "A0000", "000", "0");
	}

	@ParameterizedTest
	@ValueSource(strings = {"404", "410", "422", "423"})
	@DisplayName("은행이 거절하면 A0002와 그 코드로 답하고 대장에 REJECTED로 저장한다")
	void 은행_거절(String code) throws Exception {
		bankCode(code);

		ResultActions result = withdraw();

		expect(result, "A0002", code, "10000000");
		result.andExpect(jsonPath("$.bank_rsp_message").isNotEmpty()).andExpect(jsonPath("$.bank_code_tran").doesNotExist());
		assertThat(ledger(TRAN_ID)).isEqualTo("REJECTED A0002 " + code);
	}

	@ParameterizedTest
	@ValueSource(strings = {"400", "409"})
	@DisplayName("은행이 처리 중(400)이거나 내용이 다르다(409)고 하면 A0001 + 400이고 대장은 RECEIVED 그대로다")
	void 은행_처리_중(String code) throws Exception {
		bankCode(code);

		expect(withdraw(), "A0001", "400", "9700000");

		assertThat(ledger(TRAN_ID)).isEqualTo("RECEIVED - -");
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {
			"500 | ''", "302 | {\"bankRspCode\":\"000\"}", "200 | {깨진 본문", "200 | ''", "200 | {}",
			"200 | {\"bankRspCode\":\"\"}", "200 | {\"bankRspCode\":\"999\"}", "200 | {\"bankRspCode\":\"813\"}"})
	@DisplayName("은행이 5xx · 3xx · 깨진 본문 · 비었거나 모르는 코드로 답하면 A0007이고 대장은 RECEIVED 그대로다")
	void 은행_결과_모름(int status, String body) throws Exception {
		bankAnswers(status, body);

		expectUnknown();
	}

	@Test
	@DisplayName("은행이 답하지 않거나 연결을 끊으면 다시 보내지 않고 A0007이고 대장은 RECEIVED 그대로다")
	void 은행_응답_없음() throws Exception {
		answer = exchange -> exchange.close();
		expectUnknown();

		reset();
		answer = exchange -> {
			try {
				Thread.sleep(1500);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
			exchange.close();
		};
		long startedAt = System.nanoTime();
		expectUnknown();
		assertThat((System.nanoTime() - startedAt) / 1_000_000).isBetween(900L, 1450L);
	}

	void expectUnknown() throws Exception {
		expect(withdraw(), "A0007", "", "9700000");
		assertThat(ledger(TRAN_ID)).isEqualTo("RECEIVED - -");
		assertThat(CALLS).hasSize(1);
	}

	@ParameterizedTest
	@ValueSource(ints = {400, 401, 404})
	@DisplayName("은행 HTTP 4xx는 설정 오류라 본문 없는 500이고 대장은 RECEIVED 그대로다")
	void 은행_설정_오류(int status, CapturedOutput output) throws Exception {
		bankAnswers(status, "");

		withdraw().andExpect(status().isInternalServerError()).andExpect(content().string(""));

		assertThat(ledger(TRAN_ID)).isEqualTo("RECEIVED - -");
		assertThat(output).contains("ERROR", "bank_tran_id=" + TRAN_ID).doesNotContain(BANK_KEY);
	}

	@Test
	@DisplayName("은행을 부르는 동안 다른 처리가 먼저 확정했으면 결과를 덮어쓰지 않는다")
	void 먼저_확정된_결과는_그대로() throws Exception {
		HttpHandler ok = answer;
		answer = exchange -> {
			jdbc.update("update tb_opbk_dlng_t set stts_cd = 'CLOSED', bank_rspns_cd = '813'");
			ok.handle(exchange);
		};

		withdraw().andExpect(status().isOk());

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

		expect(withdraw(), "A0000", "000", "9700000");

		assertThat(active).hasValue(0);
		assertThat(ledger).hasValue("RECEIVED - -");
	}

	@Test
	@DisplayName("사용자 줄을 1초 안에 잠그지 못하면 본문 없는 503이고 저장도 은행 호출도 없다")
	void 잠금_대기_초과() throws Exception {
		try (Connection other = dataSource.getConnection()) {
			other.setAutoCommit(false);
			try (var statement = other.createStatement()) {
				statement.execute("select 1 from tb_opbk_user_m where opbk_user_no = '1100000001' for update");
			}
			long startedAt = System.nanoTime();

			withdraw().andExpect(status().isServiceUnavailable()).andExpect(content().string(""));

			assertThat((System.nanoTime() - startedAt) / 1_000_000).isBetween(900L, 2500L);
			other.rollback();
			other.setAutoCommit(true);
		}
		assertThat(ledgerRows()).isZero();
		assertThat(CALLS).isEmpty();
	}

	@Test
	@DisplayName("한 은행에 20건을 동시에 보내도 모두 연결을 얻는다")
	void 은행_동시_연결_20개() throws Exception {
		withdraw(100, FINTECH_1, 1); // 첫 호출의 준비 시간을 뺀다
		CountDownLatch arrived = new CountDownLatch(20);
		HttpHandler ok = answer;
		// 20건이 모두 도착해야 답한다. 연결이 모자라면 아무도 답을 못 받는다
		answer = exchange -> {
			arrived.countDown();
			try {
				if (!arrived.await(3, TimeUnit.SECONDS)) {
					exchange.close();
					return;
				}
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
			ok.handle(exchange);
		};

		// 은행 A 사용자 1 · 3 · 5 · 7
		List<String> bodies = together(IntStream.range(0, 20).<Callable<ResultActions>>mapToObj(
				i -> () -> withdraw(i + 1, "12020260000000000000000" + (i % 4 * 2 + 1), 1000)).toList());

		assertThat(count(bodies, "A0000")).isEqualTo(20);
	}

	@Test
	@DisplayName("성공하든 실패하든 계좌번호 · 예금주 · 핀테크이용번호 · 사용자 번호 · 적요 · 요청 고객은 로그에 남지 않는다")
	void 로그에_안_남음(CapturedOutput output) throws Exception {
		withdraw();
		withdraw();
		int n = 2;
		for (int status : new int[] {401, 404, 500}) {
			bankAnswers(status, "{\"accountNo\":\"901-100-000001\"}");
			withdraw(n++, FINTECH_1, 1);
		}
		bankAnswers(200, "{\"accountNo\":\"901-100-000001\", 깨짐");
		withdraw(n++, FINTECH_1, 1);
		bankCode("901-100-000001");
		withdraw(n++, FINTECH_1, 1);
		withdraw(n, FINTECH_1, 10_000_000);

		assertThat(output)
				.contains("bank_tran_id=" + TRAN_ID + " bank=901 rsp_code=A0000 bank_rsp_code=000 tran_amt=300000")
				.doesNotContain("901-100-000001", FINTECH_1, "테스트일", "1100000001", WD_CONTENT, "요청고객", "REQCLIENT1",
						"00012345678", KEY, BANK_KEY);
	}

}
