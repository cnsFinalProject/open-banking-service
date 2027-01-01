package com.br.openbanking.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.br.openbanking.TestcontainersConfiguration;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

// 모든 프로필에 있는 API라 local · dev가 아닌 prod 프로필로 본다. 시드가 없어 가짜 은행 줄을 직접 넣고 @Transactional로 되돌린다
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("prod")
@SpringBootTest(properties = "MOCK_OPENBANKING_API_KEY=" + UserApiTests.KEY)
@AutoConfigureMockMvc
@Transactional
class BankStatusApiTests {

	@Autowired
	MockMvc mvc;

	@Autowired
	JdbcTemplate jdbc;

	HttpServer bank;
	final AtomicInteger bankCalls = new AtomicInteger();

	@BeforeEach
	void 은행_넣기() throws Exception {
		bank = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		bank.createContext("/", exchange -> {
			bankCalls.incrementAndGet();
			exchange.sendResponseHeaders(200, -1);
			exchange.close();
		});
		bank.start();
		String url = "http://127.0.0.1:" + bank.getAddress().getPort();
		jdbc.update("insert into tb_bank_stts_m (bank_cd, bank_nm, srvr_addr) values"
				+ " ('902', '테스트은행 B', ?), ('901', '테스트은행 A', ?)", url, url);
	}

	@AfterEach
	void 은행_끄기() {
		bank.stop(0);
	}

	ResultActions 조회() throws Exception {
		return mvc.perform(get("/v2.0/bank/status").header("X-API-Key", UserApiTests.KEY));
	}

	@Test
	@DisplayName("두 은행이 정상이면 명세의 칸만 문자열로 주고 은행 코드 순서로 모두 Y다")
	void 모두_정상() throws Exception {
		조회().andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(6))
				.andExpect(jsonPath("$.api_tran_id", matchesPattern("[0-9a-f-]{36}")))
				.andExpect(jsonPath("$.api_tran_dtm", matchesPattern("\\d{17}")))
				.andExpect(jsonPath("$.rsp_code").value("A0000"))
				.andExpect(jsonPath("$.rsp_message").value(""))
				.andExpect(jsonPath("$.res_cnt").isString())
				.andExpect(jsonPath("$.res_cnt").value("2"))
				.andExpect(jsonPath("$.res_list.length()").value(2))
				.andExpect(jsonPath("$.res_list[0].length()").value(3))
				.andExpect(jsonPath("$.res_list[0].bank_code_std").isString())
				.andExpect(jsonPath("$.res_list[0].bank_code_std").value("901"))
				.andExpect(jsonPath("$.res_list[0].bank_name").value("테스트은행 A"))
				.andExpect(jsonPath("$.res_list[0].bank_status").value("Y"))
				.andExpect(jsonPath("$.res_list[1].length()").value(3))
				.andExpect(jsonPath("$.res_list[1].bank_code_std").value("902"))
				.andExpect(jsonPath("$.res_list[1].bank_name").value("테스트은행 B"))
				.andExpect(jsonPath("$.res_list[1].bank_status").value("Y"));
	}

	@Test
	@DisplayName("점검이면 E이고 응답 본문에 점검 시각과 은행 서버 주소가 없다")
	void 점검_시각과_주소는_없음() throws Exception {
		jdbc.update("update tb_bank_stts_m set stts_cd = 'MAINTENANCE', chck_bgng_dt = '2031-03-04 05:06:07',"
				+ " chck_end_dt = '2032-03-04 05:06:07' where bank_cd = '902'");

		조회().andExpect(status().isOk())
				.andExpect(jsonPath("$.res_list[0].bank_status").value("Y"))
				.andExpect(jsonPath("$.res_list[1].bank_status").value("E"))
				.andExpect(content().string(not(containsString("2031"))))
				.andExpect(content().string(not(containsString("2032"))))
				.andExpect(content().string(not(containsString("127.0.0.1"))));
	}

	@Test
	@DisplayName("은행 줄이 없으면 res_cnt 0과 빈 목록이다")
	void 은행이_없음() throws Exception {
		jdbc.update("delete from tb_bank_stts_m");

		조회().andExpect(status().isOk())
				.andExpect(jsonPath("$.rsp_code").value("A0000"))
				.andExpect(jsonPath("$.res_cnt").isString())
				.andExpect(jsonPath("$.res_cnt").value("0"))
				.andExpect(jsonPath("$.res_list").isArray())
				.andExpect(jsonPath("$.res_list").isEmpty());
	}

	@Test
	@DisplayName("불러도 은행 상태 표와 접수 대장이 그대로이고 은행을 부르지 않는다")
	void 읽기만_한다() throws Exception {
		jdbc.update("insert into tb_opbk_dlng_t (bank_dlng_id, dlng_type_cd, amt, stts_cd, bank_rspns_cd)"
				+ " values ('TESTBANKTRAN00000001', 'DEPOSIT', 1000, 'CLOSED', '813')");
		List<Map<String, Object>> banks = jdbc.queryForList("select * from tb_bank_stts_m order by bank_cd");
		List<Map<String, Object>> transactions = jdbc.queryForList("select * from tb_opbk_dlng_t");

		조회().andExpect(status().isOk());

		assertThat(jdbc.queryForList("select * from tb_bank_stts_m order by bank_cd")).isEqualTo(banks);
		assertThat(jdbc.queryForList("select * from tb_opbk_dlng_t")).isEqualTo(transactions);
		assertThat(bankCalls).hasValue(0);
	}

	@Test
	@DisplayName("X-API-Key가 없거나 틀리면 401이다")
	void 키가_틀리면_401() throws Exception {
		mvc.perform(get("/v2.0/bank/status")).andExpect(status().isUnauthorized());
		mvc.perform(get("/v2.0/bank/status").header("X-API-Key", "wrong-key")).andExpect(status().isUnauthorized());
	}

}
