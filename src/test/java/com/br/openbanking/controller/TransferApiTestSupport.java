package com.br.openbanking.controller;

import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.br.openbanking.TestcontainersConfiguration;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.ZoneId;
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
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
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

// dev 프로필의 시드(가짜 이름 · 가짜 키) 위에서 가짜 은행 서버를 붙여 이체를 HTTP로 본다
// 커밋 · 잠금 · 동시 요청을 봐야 해서 테스트 트랜잭션으로 감싸지 않고, 테스트마다 접수 대장을 비운다
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("dev")
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
@SpringBootTest(properties = {
		"MOCK_OPENBANKING_API_KEY=" + TransferApiTestSupport.KEY,
		"MOCK_OPENBANKING_ACCOUNT_ENC_KEY=ZWVlZWVlZWVlZWVlZWVlZWVlZWVlZWVlZWVlZWVlZWU=",
		"MOCK_OPENBANKING_ACCOUNT_HASH_KEY=aGhoaGhoaGhoaGhoaGhoaGhoaGhoaGhoaGhoaGhoaGg=",
		"MOCK_BANK_API_KEY=" + TransferApiTestSupport.BANK_KEY,
		"SEED_NAME_01=테스트일", "SEED_NAME_02=테스트이", "SEED_NAME_03=테스트삼", "SEED_NAME_04=테스트사",
		"SEED_NAME_05=테스트오", "SEED_NAME_06=테스트육", "SEED_NAME_07=테스트칠", "SEED_NAME_08=테스트팔"})
abstract class TransferApiTestSupport {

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
	// 두 테스트 클래스가 스프링 컨텍스트(은행 주소)를 함께 써서 중간에 끄지 않는다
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

}
