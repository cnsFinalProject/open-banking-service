package com.br.openbanking.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.br.openbanking.TestcontainersConfiguration;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import com.zaxxer.hikari.HikariDataSource;
import io.micrometer.core.instrument.MeterRegistry;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

// dev 프로필의 시드(가짜 이름 · 가짜 키) 위에서 가짜 은행 서버를 붙여 잔액조회를 HTTP로 본다
// 테스트가 바꾼 줄은 @Transactional로 되돌린다
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("dev")
@Transactional
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
@SpringBootTest(properties = {
		"MOCK_OPENBANKING_API_KEY=" + AccountBalanceApiTests.KEY,
		"MOCK_OPENBANKING_ACCOUNT_ENC_KEY=ZWVlZWVlZWVlZWVlZWVlZWVlZWVlZWVlZWVlZWVlZWU=",
		"MOCK_OPENBANKING_ACCOUNT_HASH_KEY=aGhoaGhoaGhoaGhoaGhoaGhoaGhoaGhoaGhoaGhoaGg=",
		"MOCK_BANK_B_URL=http://bank-b.test",
		"SEED_NAME_01=테스트일", "SEED_NAME_02=테스트이", "SEED_NAME_03=테스트삼", "SEED_NAME_04=테스트사",
		"SEED_NAME_05=테스트오", "SEED_NAME_06=테스트육", "SEED_NAME_07=테스트칠", "SEED_NAME_08=테스트팔"})
class AccountBalanceApiTests {

	static final String KEY = "balance-api-test-key";
	static final String BANK_KEY = "fake-bank-key";
	static final String TRAN_ID = "T000000000U000000001";
	static final String FINTECH_1 = "120202600000000000000001";
	static final String ACCOUNT_1 = "901-100-000001";
	static final String TRAN_DTIME = "20260101120000";

	// 은행 A 자리의 가짜 서버. 받은 요청의 「주소 키」를 모은다
	static final HttpServer BANK = startBank();
	static final List<String> CALLS = new CopyOnWriteArrayList<>();
	static volatile HttpHandler answer;

	@Autowired
	MockMvc mvc;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	MeterRegistry meters;

	@Autowired
	DataSource dataSource;

	static HttpServer startBank() {
		try {
			HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
			server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
			server.createContext("/", exchange -> {
				CALLS.add(exchange.getRequestURI() + " " + exchange.getRequestHeaders().getFirst("X-API-Key"));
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
		registry.add("MOCK_BANK_API_KEY", () -> " " + BANK_KEY + " \n");
	}

	@BeforeEach
	void reset() {
		CALLS.clear();
		bankAnswers(200, "{\"accountNo\":\"" + ACCOUNT_1 + "\",\"balance\":5000000,\"availableBalance\":4900000}");
	}

	@AfterAll
	static void stopBank() {
		BANK.stop(0);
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

	ResultActions balance(String tranId, String fintechUseNum, String tranDtime) throws Exception {
		return mvc.perform(get("/v2.0/account/balance/fin_num").header("X-API-Key", KEY)
				.param("bank_tran_id", tranId).param("fintech_use_num", fintechUseNum).param("tran_dtime", tranDtime));
	}

	ResultActions balance() throws Exception {
		return balance(TRAN_ID, FINTECH_1, TRAN_DTIME);
	}

	@Test
	@DisplayName("잔액 · 출금 가능 금액을 금결원 칸 이름의 문자열로 주고, 은행에는 공백을 뗀 키로 한 번만 묻는다")
	void 정상_조회() throws Exception {
		balance().andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(14))
				.andExpect(jsonPath("$.api_tran_id").isNotEmpty())
				.andExpect(jsonPath("$.api_tran_dtm", matchesPattern("\\d{17}")))
				.andExpect(jsonPath("$.rsp_code").value("A0000"))
				.andExpect(jsonPath("$.rsp_message").value(""))
				.andExpect(jsonPath("$.bank_tran_id").value(TRAN_ID))
				.andExpect(jsonPath("$.bank_tran_date", matchesPattern("\\d{8}")))
				.andExpect(jsonPath("$.bank_code_tran").value("901"))
				.andExpect(jsonPath("$.bank_rsp_code").value("000"))
				.andExpect(jsonPath("$.bank_rsp_message").value(""))
				.andExpect(jsonPath("$.fintech_use_num").value(FINTECH_1))
				.andExpect(jsonPath("$.balance_amt").value("5000000"))
				.andExpect(jsonPath("$.available_amt").value("4900000"))
				.andExpect(jsonPath("$.account_type").value("1"))
				.andExpect(jsonPath("$.product_name").value("모의은행 A 입출금"));

		assertThat(CALLS).containsExactly("/accounts/" + ACCOUNT_1 + "/balance " + BANK_KEY);
		// 지표 태그에는 계좌번호 대신 틀이 남는다
		assertThat(meters.get("http.client.requests").timers())
				.allSatisfy(timer -> assertThat(timer.getId().getTag("uri")).isEqualTo("/accounts/{no}/balance"));
	}

	@Test
	@DisplayName("없는 핀테크이용번호와 해지된 등록 계좌는 은행을 부르지 않고 A0999로 거절한다")
	void 등록_계좌가_없으면_거절() throws Exception {
		expectNotFound(balance(TRAN_ID, "999999999999999999999999", TRAN_DTIME));

		jdbc.update("update tb_fntc_bacnt_m set stts_cd = 'CLOSED' where fntc_utztn_no = ?", FINTECH_1);
		expectNotFound(balance());

		assertThat(CALLS).isEmpty();
	}

	void expectNotFound(ResultActions result) throws Exception {
		result.andExpect(status().isOk())
				.andExpect(jsonPath("$.rsp_code").value("A0999"))
				.andExpect(jsonPath("$.bank_code_tran").value(""))
				.andExpect(jsonPath("$.bank_rsp_code").value(""))
				.andExpect(jsonPath("$.balance_amt").value(""))
				.andExpect(jsonPath("$.available_amt").value(""));
	}

	@Test
	@DisplayName("은행이 점검 중이면 은행을 부르지 않고 A0002로 답한다")
	void 은행_점검() throws Exception {
		jdbc.update("update tb_bank_stts_m set stts_cd = 'MAINTENANCE', chck_bgng_dt = now() where bank_cd = '901'");

		balance().andExpect(status().isOk())
				.andExpect(jsonPath("$.rsp_code").value("A0002"))
				.andExpect(jsonPath("$.bank_code_tran").value("901"))
				.andExpect(jsonPath("$.bank_rsp_code").value(""))
				.andExpect(jsonPath("$.balance_amt").value(""));
		assertThat(CALLS).isEmpty();
	}

	@Test
	@DisplayName("은행에 계좌가 없으면(404) A0002와 bank_rsp_code 404로 답한다")
	void 은행_404() throws Exception {
		bankAnswers(404, "");

		balance().andExpect(status().isOk())
				.andExpect(jsonPath("$.rsp_code").value("A0002"))
				.andExpect(jsonPath("$.bank_rsp_code").value("404"))
				.andExpect(jsonPath("$.balance_amt").value(""));
	}

	@Test
	@DisplayName("은행이 1초 넘게 답이 없거나 응답 없이 끊기면 다시 보내지 않고 본문 없는 503이다")
	void 은행_응답_없음은_503() throws Exception {
		answer = exchange -> {
			try {
				Thread.sleep(1500);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
			exchange.close();
		};
		long startedAt = System.nanoTime();
		expectNoBody(503);
		assertThat((System.nanoTime() - startedAt) / 1_000_000).isBetween(900L, 1400L);

		answer = exchange -> exchange.close();
		expectNoBody(503);
	}

	@Test
	@DisplayName("은행이 500이거나 본문을 읽을 수 없거나 금액 칸이 없으면 본문 없는 503이다")
	void 은행_오류는_503() throws Exception {
		bankAnswers(500, "");
		expectNoBody(503);
		bankAnswers(200, "{깨진 본문");
		expectNoBody(503);
		bankAnswers(200, "");
		expectNoBody(503);
		// 금액이 빠졌는데 0원으로 답하면 안 된다
		bankAnswers(200, "{\"accountNo\":\"" + ACCOUNT_1 + "\"}");
		expectNoBody(503);
	}

	@Test
	@DisplayName("은행이 3xx로 답하면 본문이 멀쩡해도 503이고, 리다이렉트 주소로는 요청하지 않는다")
	void 은행_리다이렉트는_503() throws Exception {
		HttpHandler ok = answer;
		for (int status : new int[] {301, 302, 307}) {
			answer = exchange -> {
				if (exchange.getRequestURI().getPath().equals("/moved")) {
					ok.handle(exchange);
					return;
				}
				byte[] body = "{\"balance\":1,\"availableBalance\":1}".getBytes(StandardCharsets.UTF_8);
				exchange.getResponseHeaders().add("Location", "/moved");
				exchange.getResponseHeaders().add("Content-Type", "application/json");
				exchange.sendResponseHeaders(status, body.length);
				exchange.getResponseBody().write(body);
				exchange.close();
			};
			expectNoBody(503);
		}
	}

	@Test
	@DisplayName("본문이 조금씩 계속 와도 전체 1.5초에 은행 연결을 끊고 503이다")
	void 느린_본문은_전체_기한에_503() throws Exception {
		CountDownLatch disconnected = new CountDownLatch(1);
		answer = exchange -> {
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(200, 0);
			// 0.2초마다 한 칸씩 5초 동안 보낸다. 응답 대기 1초에는 걸리지 않는다
			try (exchange) {
				for (int i = 0; i < 25; i++) {
					exchange.getResponseBody().write(' ');
					exchange.getResponseBody().flush();
					Thread.sleep(200);
				}
			} catch (IOException e) {
				disconnected.countDown();
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		};
		long startedAt = System.nanoTime();

		expectNoBody(503);

		assertThat((System.nanoTime() - startedAt) / 1_000_000).isBetween(1400L, 1900L);
		assertThat(disconnected.await(2, TimeUnit.SECONDS)).as("은행 쪽에서 연결이 끊긴 것이 보인다").isTrue();
	}

	@Test
	@DisplayName("은행 금액이 소수면 잘라 쓰지 않고 503이다")
	void 소수_금액은_503() throws Exception {
		bankAnswers(200, "{\"balance\":2.9,\"availableBalance\":2}");
		expectNoBody(503);
		bankAnswers(200, "{\"balance\":2,\"availableBalance\":2.9}");
		expectNoBody(503);
	}

	// 가짜 은행은 다른 스레드라 스레드별 값인 isActualTransactionActive()는 거기서 늘 false다
	// 그래서 트랜잭션이 붙잡는 DB 연결이 은행 호출 중에 하나도 없는지 연결 풀로 본다
	@Test
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	@DisplayName("은행을 부르는 동안 DB 트랜잭션(붙잡은 DB 연결)이 없다")
	void 은행_호출_중_트랜잭션_없음() throws Exception {
		HikariDataSource pool = dataSource.unwrap(HikariDataSource.class);
		AtomicInteger active = new AtomicInteger(-1);
		HttpHandler ok = answer;
		answer = exchange -> {
			active.set(pool.getHikariPoolMXBean().getActiveConnections());
			ok.handle(exchange);
		};

		balance().andExpect(jsonPath("$.rsp_code").value("A0000"));

		assertThat(active).hasValue(0);
	}

	@Test
	@DisplayName("은행이 401이면 설정 오류라 본문 없는 500이고 ERROR 로그에 은행 코드 · 상태 코드만 남는다")
	void 은행_401은_500(CapturedOutput output) throws Exception {
		bankAnswers(401, "");

		expectNoBody(500);

		assertThat(output).contains("ERROR", "은행 호출 오류 bank=901 status=401").doesNotContain(BANK_KEY);
	}

	void expectNoBody(int status) throws Exception {
		CALLS.clear();
		balance().andExpect(status().is(status)).andExpect(content().string(""));
		assertThat(CALLS).hasSize(1);
	}

	@Test
	@DisplayName("파라미터가 빠지거나 길이 · 형식이 틀리면 본문 없는 400이고 값이 로그에 없다")
	void 파라미터_오류는_400(CapturedOutput output) throws Exception {
		for (String missing : List.of("bank_tran_id", "fintech_use_num", "tran_dtime")) {
			var request = get("/v2.0/account/balance/fin_num").header("X-API-Key", KEY);
			for (String[] param : new String[][] {
					{"bank_tran_id", TRAN_ID}, {"fintech_use_num", FINTECH_1}, {"tran_dtime", TRAN_DTIME}}) {
				if (!param[0].equals(missing)) {
					request.param(param[0], param[1]);
				}
			}
			mvc.perform(request).andExpect(status().isBadRequest()).andExpect(content().string(""));
		}
		for (String[] bad : new String[][] {
				{TRAN_ID + "1", FINTECH_1, TRAN_DTIME}, {"T000000000U00000000-", FINTECH_1, TRAN_DTIME},
				{TRAN_ID, FINTECH_1.substring(1), TRAN_DTIME}, {TRAN_ID, "", TRAN_DTIME},
				{TRAN_ID, FINTECH_1, "2026010112000"}, {TRAN_ID, FINTECH_1, "2026010112000A"}}) {
			balance(bad[0], bad[1], bad[2]).andExpect(status().isBadRequest()).andExpect(content().string(""));
		}

		assertThat(CALLS).isEmpty();
		assertThat(output).doesNotContain(TRAN_ID, FINTECH_1.substring(1));
	}

	@Test
	@DisplayName("성공하든 실패하든 계좌번호 · 핀테크이용번호 · 예금주 · 사용자 번호는 로그에 남지 않는다")
	void 로그에_안_남음(CapturedOutput output) throws Exception {
		balance();
		for (int status : new int[] {401, 404, 500}) {
			bankAnswers(status, "{\"accountNo\":\"" + ACCOUNT_1 + "\"}");
			balance();
		}
		bankAnswers(200, "{\"accountNo\":\"" + ACCOUNT_1 + "\", 깨짐");
		balance();

		assertThat(output).contains("bank_tran_id=" + TRAN_ID + " bank=901 rsp_code=A0000 bank_rsp_code=000")
				.doesNotContain(ACCOUNT_1, FINTECH_1, "테스트일", "1100000001");
	}

}
