package com.br.openbanking.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.br.openbanking.TestcontainersConfiguration;
import com.jayway.jsonpath.JsonPath;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import com.zaxxer.hikari.HikariDataSource;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

// 시드(가짜 이름 · 가짜 키) 위에서 가짜 은행 B를 붙여 모의 계좌 연결(INT-OB-04)을 HTTP로 본다
// 동시 요청 · 커밋을 봐야 해서 @Transactional을 걸지 않고, 바꾼 줄은 매번 처음 상태로 되돌린다
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("dev")
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
@SpringBootTest(properties = {
		"MOCK_OPENBANKING_API_KEY=" + MockAccountApiTests.KEY,
		"MOCK_OPENBANKING_ACCOUNT_ENC_KEY=ZWVlZWVlZWVlZWVlZWVlZWVlZWVlZWVlZWVlZWVlZWU=",
		"MOCK_OPENBANKING_ACCOUNT_HASH_KEY=aGhoaGhoaGhoaGhoaGhoaGhoaGhoaGhoaGhoaGhoaGg=",
		"MOCK_BANK_A_URL=http://bank-a.test",
		"MOCK_BANK_API_KEY=fake-bank-key",
		"SEED_NAME_01=테스트일", "SEED_NAME_02=테스트이", "SEED_NAME_03=테스트삼", "SEED_NAME_04=테스트사",
		"SEED_NAME_05=테스트오", "SEED_NAME_06=테스트육", "SEED_NAME_07=테스트칠", "SEED_NAME_08=테스트팔"})
class MockAccountApiTests {

	static final String KEY = "mock-account-api-test-key";
	static final String USER_1 = "1100000001";
	static final String ACCOUNT_B = "902-100-000001";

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
				CALLS.add(exchange.getRequestURI().toString());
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
		registry.add("MOCK_BANK_B_URL", () -> "http://127.0.0.1:" + BANK.getAddress().getPort());
	}

	void unlink() {
		jdbc.update("delete from tb_fntc_bacnt_m where opbk_user_no = ? and bank_cd = '902'", USER_1);
	}

	@BeforeEach
	void reset() {
		unlink();
		jdbc.update("update tb_bank_stts_m set stts_cd = 'OPEN', chck_bgng_dt = null");
		CALLS.clear();
		bankAnswers(200, items(account(ACCOUNT_B, "ACTIVE")));
	}

	@AfterAll
	static void stopBank() {
		BANK.stop(0);
	}

	static String account(String accountNo, String status) {
		return "{\"accountNo\":\"" + accountNo + "\",\"holderName\":\"테스트일\",\"status\":\"" + status + "\"}";
	}

	static String items(String... accounts) {
		return "{\"items\":[" + String.join(",", accounts) + "]}";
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

	ResultActions send(String body) throws Exception {
		return mvc.perform(post("/mock/accounts")
				.header("X-API-Key", KEY).contentType(MediaType.APPLICATION_JSON).content(body));
	}

	ResultActions link(String userSeqNo, String bankCode) throws Exception {
		return send("{\"user_seq_no\":\"" + userSeqNo + "\",\"bank_code_std\":\"" + bankCode + "\"}");
	}

	String linkedNum() throws Exception {
		String body = link(USER_1, "902").andExpect(status().isOk())
				.andExpect(jsonPath("$.rsp_code").value("A0000"))
				.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
		return JsonPath.read(body, "$.fintech_use_num");
	}

	int rows() {
		return jdbc.queryForObject("select count(*) from tb_fntc_bacnt_m where opbk_user_no = ? and bank_cd = '902'",
				Integer.class, USER_1);
	}

	@Test
	@DisplayName("새로 등록하면 시드와 겹치지 않는 번호를 주고 user/me 목록이 2개가 되며, 은행 호출 중 DB 트랜잭션이 없다")
	void 새_등록() throws Exception {
		HikariDataSource pool = dataSource.unwrap(HikariDataSource.class);
		AtomicInteger active = new AtomicInteger(-1);
		HttpHandler ok = answer;
		answer = exchange -> {
			active.set(pool.getHikariPoolMXBean().getActiveConnections());
			ok.handle(exchange);
		};

		link(USER_1, "902").andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(6))
				.andExpect(jsonPath("$.rsp_code").value("A0000"))
				.andExpect(jsonPath("$.rsp_message").value(""))
				.andExpect(jsonPath("$.fintech_use_num", matchesPattern("1202026[1-9]\\d{16}")))
				.andExpect(jsonPath("$.bank_code_std").value("902"))
				.andExpect(jsonPath("$.account_num_masked").value("902-***-***001"))
				.andExpect(jsonPath("$.account_holder_name").value("테스트일"));

		assertThat(CALLS).containsExactly("/clients/C0001/accounts");
		assertThat(active).hasValue(0);
		mvc.perform(get("/v2.0/user/me").param("user_seq_no", USER_1).header("X-API-Key", KEY))
				.andExpect(jsonPath("$.res_cnt").value("2"))
				.andExpect(jsonPath("$.res_list[1].bank_code_std").value("902"))
				.andExpect(jsonPath("$.res_list[1].account_num_masked").value("902-***-***001"));
	}

	@Test
	@DisplayName("같은 요청을 다시 보내면 같은 번호를 주고 줄은 하나다")
	void 다시_불러도_같음(CapturedOutput output) throws Exception {
		assertThat(linkedNum()).isEqualTo(linkedNum());
		assertThat(rows()).isEqualTo(1);
		assertThat(output).contains("계좌 연결 bank=902 rsp_code=A0000 새로 만듦", "계좌 연결 bank=902 rsp_code=A0000 이미 있음");
	}

	@Test
	@DisplayName("이미 등록된 계좌가 있으면 은행이 정상이든 점검이든 은행을 부르지 않고 저장된 값으로 같은 번호를 준다")
	void 이미_등록이면_은행을_안_부름() throws Exception {
		String num = linkedNum();
		CALLS.clear();

		assertThat(linkedNum()).isEqualTo(num);

		jdbc.update("update tb_bank_stts_m set stts_cd = 'MAINTENANCE', chck_bgng_dt = now()");
		link(USER_1, "902").andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(6))
				.andExpect(jsonPath("$.rsp_code").value("A0000"))
				.andExpect(jsonPath("$.fintech_use_num").value(num))
				.andExpect(jsonPath("$.bank_code_std").value("902"))
				.andExpect(jsonPath("$.account_num_masked").value("902-***-***001"))
				.andExpect(jsonPath("$.account_holder_name").value("테스트일"));
		// 시드로 등록된 주계좌도 같다
		link(USER_1, "901").andExpect(jsonPath("$.rsp_code").value("A0000"))
				.andExpect(jsonPath("$.fintech_use_num").value("120202600000000000000001"));

		assertThat(CALLS).isEmpty();
		assertThat(rows()).isEqualTo(1);
	}

	@Test
	@DisplayName("같은 요청 2건이 동시에 와도 둘 다 같은 번호를 받고 줄은 하나다")
	void 동시_2건() throws Exception {
		// 두 요청이 모두 은행까지 간 뒤에 같이 답해 저장이 겹치게 한다
		CyclicBarrier both = new CyclicBarrier(2);
		HttpHandler ok = answer;
		answer = exchange -> {
			try {
				both.await(1, TimeUnit.SECONDS);
			} catch (Exception e) {
				throw new IOException(e);
			}
			ok.handle(exchange);
		};
		try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
			Callable<String> call = this::linkedNum;
			List<Future<String>> results = pool.invokeAll(List.of(call, call));

			assertThat(results.get(0).get()).isEqualTo(results.get(1).get());
		}
		assertThat(rows()).isEqualTo(1);
	}

	@Test
	@DisplayName("해지(CLOSED)된 같은 계좌는 같은 번호로 다시 ACTIVE가 된다")
	void 해지_계좌는_되살림() throws Exception {
		String num = linkedNum();
		jdbc.update("update tb_fntc_bacnt_m set stts_cd = 'CLOSED' where fntc_utztn_no = ?", num);

		assertThat(linkedNum()).isEqualTo(num);

		assertThat(jdbc.queryForObject("select stts_cd from tb_fntc_bacnt_m where fntc_utztn_no = ?", String.class, num))
				.isEqualTo("ACTIVE");
	}

	@Test
	@DisplayName("계좌가 여러 개면 첫 ACTIVE를 고르고, ACTIVE가 없으면 해지 계좌를 건너뛰고 정지 계좌를 고른다")
	void 계좌_고르기() throws Exception {
		bankAnswers(200, items(account("902-100-000070", "CLOSED"), account("902-100-000071", "SUSPENDED"), account("902-100-000072", "ACTIVE"), account("902-100-000073", "ACTIVE")));
		link(USER_1, "902").andExpect(jsonPath("$.account_num_masked").value("902-***-***072"));

		unlink();
		bankAnswers(200, items(account("902-100-000070", "CLOSED"), account("902-100-000071", "SUSPENDED")));
		link(USER_1, "902").andExpect(jsonPath("$.account_num_masked").value("902-***-***071"));
	}

	@Test
	@DisplayName("정지 계좌만 있으면 등록된다")
	void 정지_계좌만_있으면_등록() throws Exception {
		bankAnswers(200, items(account(ACCOUNT_B, "SUSPENDED")));

		link(USER_1, "902").andExpect(status().isOk())
				.andExpect(jsonPath("$.rsp_code").value("A0000"))
				.andExpect(jsonPath("$.account_num_masked").value("902-***-***001"));
		assertThat(rows()).isEqualTo(1);
	}

	@Test
	@DisplayName("해지 계좌만 있으면 A0002와 bank_rsp_code 404로 거절하고 저장하지 않는다")
	void 해지_계좌만_있으면_거절() throws Exception {
		bankAnswers(200, items(account(ACCOUNT_B, "CLOSED")));

		link(USER_1, "902").andExpect(status().isOk())
				.andExpect(jsonPath("$.rsp_code").value("A0002"))
				.andExpect(jsonPath("$.bank_rsp_code").value("404"))
				.andExpect(jsonPath("$.fintech_use_num").doesNotExist());
		assertThat(rows()).isZero();
	}

	@Test
	@DisplayName("없는 사용자 · 없는 은행은 A0999, 등록된 계좌가 없고 점검 중이면 A0002이고 은행을 부르지 않는다")
	void 은행을_안_부르는_거절() throws Exception {
		link("9999999999", "902").andExpect(status().isOk()).andExpect(jsonPath("$.rsp_code").value("A0999"))
				.andExpect(jsonPath("$.fintech_use_num").doesNotExist());
		link(USER_1, "999").andExpect(status().isOk()).andExpect(jsonPath("$.rsp_code").value("A0999"));

		jdbc.update("update tb_bank_stts_m set stts_cd = 'MAINTENANCE', chck_bgng_dt = now() where bank_cd = '902'");
		link(USER_1, "902").andExpect(status().isOk()).andExpect(jsonPath("$.rsp_code").value("A0002"))
				.andExpect(jsonPath("$.bank_rsp_code").doesNotExist());

		assertThat(CALLS).isEmpty();
		assertThat(rows()).isZero();
	}

	@Test
	@DisplayName("은행에 그 고객 계좌가 없으면 A0002와 bank_rsp_code 404다")
	void 빈_목록() throws Exception {
		bankAnswers(200, items());

		link(USER_1, "902").andExpect(status().isOk())
				.andExpect(jsonPath("$.rsp_code").value("A0002"))
				.andExpect(jsonPath("$.bank_rsp_code").value("404"))
				.andExpect(jsonPath("$.fintech_use_num").doesNotExist());
		assertThat(rows()).isZero();
	}

	@Test
	@DisplayName("은행이 끊기거나 5xx · 3xx · 깨진 본문 · 빠진 칸 · 모르는 상태면 503, 4xx면 500이고 본문과 저장이 없다")
	void 은행_실패() throws Exception {
		answer = exchange -> exchange.close();
		expectNoBody(503);
		for (String body : new String[] {"{깨짐", "", "{}", "{\"items\":[{\"status\":\"ACTIVE\"}]}", "{\"items\":[null]}",
				items(account(ACCOUNT_B, "")), items(account(ACCOUNT_B, "UNKNOWN")),
				"{\"items\":[{\"accountNo\":\"" + ACCOUNT_B + "\",\"holderName\":\"테스트일\"}]}"}) {
			bankAnswers(200, body);
			expectNoBody(503);
		}
		bankAnswers(500, "");
		expectNoBody(503);
		bankAnswers(302, items(account(ACCOUNT_B, "ACTIVE")));
		expectNoBody(503);
		for (int status : new int[] {400, 401, 404}) {
			bankAnswers(status, "");
			expectNoBody(500);
		}
		assertThat(rows()).isZero();
	}

	void expectNoBody(int status) throws Exception {
		link(USER_1, "902").andExpect(status().is(status)).andExpect(content().string(""));
	}

	@Test
	@DisplayName("칸이 빠지거나 형식이 틀리거나 본문이 깨지면 400이고 보낸 값이 응답 · 로그에 없다")
	void 요청_오류는_400(CapturedOutput output) throws Exception {
		for (String body : new String[] {"{}", "null", "", "{\"user_seq_no\":\"1100000001\"}", "{\"bank_code_std\":\"902\"}",
				"{\"user_seq_no\":\"BADVALUE1\",\"bank_code_std\":\"902\"}", "{\"user_seq_no\":\"BADVALUE-1\",\"bank_code_std\":\"902\"}",
				"{\"user_seq_no\":\"1100000001\",\"bank_code_std\":\"9022\"}", "{\"user_seq_no\": BADVALUE"}) {
			send(body).andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.length()").value(1))
					.andExpect(jsonPath("$.rsp_message").value("요청 본문이 올바르지 않습니다."));
		}
		assertThat(CALLS).isEmpty();
		assertThat(output).doesNotContain("BADVALUE", USER_1);
	}

	@Test
	@DisplayName("성공 · 거절 · 실패 모두 계좌번호 · 예금주 · 핀테크이용번호 · 사용자 번호 · 고객 ID가 로그에 없다")
	void 로그에_안_남음(CapturedOutput output) throws Exception {
		String num = linkedNum();
		linkedNum();
		// 등록이 남아 있으면 은행을 부르지 않으므로 지우고 실패를 본다
		unlink();
		for (int status : new int[] {302, 401, 500}) {
			bankAnswers(status, items(account(ACCOUNT_B, "ACTIVE")));
			link(USER_1, "902");
		}
		bankAnswers(200, items(account(ACCOUNT_B, "ACTIVE")) + "깨짐");
		link(USER_1, "902");
		bankAnswers(200, items(account(ACCOUNT_B, "UNKNOWN")));
		link(USER_1, "902");
		bankAnswers(200, items());
		link(USER_1, "902");

		assertThat(output).contains("bank=902").doesNotContain(ACCOUNT_B, "테스트일", num, USER_1, "C0001");
	}

}
