package com.br.openbanking.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.br.openbanking.TestcontainersConfiguration;
import org.hamcrest.Matchers;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

// dev 프로필의 시드(가짜 이름 · 가짜 키) 위에서 사용자정보조회와 모의 사용자 찾기를 HTTP로 본다
// 테스트가 바꾼 줄은 @Transactional로 되돌린다
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("dev")
@Transactional
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
@SpringBootTest(properties = {
		"MOCK_OPENBANKING_API_KEY=" + UserApiTests.KEY,
		"MOCK_OPENBANKING_ACCOUNT_ENC_KEY=ZWVlZWVlZWVlZWVlZWVlZWVlZWVlZWVlZWVlZWVlZWU=",
		"MOCK_OPENBANKING_ACCOUNT_HASH_KEY=aGhoaGhoaGhoaGhoaGhoaGhoaGhoaGhoaGhoaGhoaGg=",
		"MOCK_BANK_A_URL=http://bank-a.test",
		"MOCK_BANK_B_URL=http://bank-b.test",
		"SEED_NAME_01=테스트일", "SEED_NAME_02=테스트이", "SEED_NAME_03=테스트삼", "SEED_NAME_04=테스트사",
		"SEED_NAME_05=테스트오", "SEED_NAME_06=테스트육", "SEED_NAME_07=테스트칠", "SEED_NAME_08=TestEight"})
class UserApiTests {

	static final String KEY = "user-api-test-key";
	static final String USER_1 = "1100000001";

	@Autowired
	MockMvc mvc;

	@Autowired
	JdbcTemplate jdbc;

	ResultActions me(String userSeqNo) throws Exception {
		return mvc.perform(get("/v2.0/user/me").param("user_seq_no", userSeqNo).header("X-API-Key", KEY));
	}

	ResultActions lookup(String body) throws Exception {
		return mvc.perform(post("/mock/users/lookup").header("X-API-Key", KEY)
				.contentType(MediaType.APPLICATION_JSON).content(body));
	}

	@Test
	@DisplayName("user/me는 등록 계좌 1개를 금결원 칸 이름으로 주고 계좌번호는 가린 값만 준다")
	void 등록_계좌_1개() throws Exception {
		me(USER_1).andExpect(status().isOk())
				.andExpect(jsonPath("$.api_tran_id").isNotEmpty())
				.andExpect(jsonPath("$.api_tran_dtm", matchesPattern("\\d{17}")))
				.andExpect(jsonPath("$.rsp_code").value("A0000"))
				.andExpect(jsonPath("$.rsp_message").exists())
				.andExpect(jsonPath("$.user_seq_no").value(USER_1))
				.andExpect(jsonPath("$.user_name").value("테스트일"))
				.andExpect(jsonPath("$.res_cnt").value("1"))
				.andExpect(jsonPath("$.res_list.length()").value(1))
				.andExpect(jsonPath("$.res_list[0].fintech_use_num").value("120202600000000000000001"))
				.andExpect(jsonPath("$.res_list[0].bank_code_std").value("901"))
				.andExpect(jsonPath("$.res_list[0].bank_name").value("모의은행 A"))
				.andExpect(jsonPath("$.res_list[0].account_num_masked").value("901-***-***001"))
				.andExpect(jsonPath("$.res_list[0].account_holder_name").value("테스트일"))
				.andExpect(jsonPath("$.res_list[0].account_type").value("P"))
				.andExpect(jsonPath("$.res_list[0].inquiry_agree_yn").value("Y"))
				.andExpect(jsonPath("$.res_list[0].transfer_agree_yn").value("Y"))
				.andExpect(content().string(not(Matchers.containsString("901-100-000001"))));
	}

	@Test
	@DisplayName("해지(CLOSED)된 계좌는 목록과 개수에서 빠지고 사용 중인 계좌만 남는다")
	void 해지_계좌는_빠짐() throws Exception {
		jdbc.update("insert into tb_fntc_bacnt_m (fntc_utztn_no, opbk_user_no, bank_cd, bacnt_no_enc, bacnt_no_hash, dpstr_nm, stts_cd)"
				+ " select '120202600000000000000099', opbk_user_no, '902', bacnt_no_enc, bacnt_no_hash, dpstr_nm, 'CLOSED'"
				+ " from tb_fntc_bacnt_m where opbk_user_no = ?", USER_1);

		me(USER_1).andExpect(jsonPath("$.res_cnt").value("1"))
				.andExpect(jsonPath("$.res_list.length()").value(1))
				.andExpect(jsonPath("$.res_list[0].bank_code_std").value("901"));
	}

	@Test
	@DisplayName("없는 user_seq_no면 A0000이 아닌 코드로 거절하고 사용자 · 계좌 칸이 없다")
	void 없는_사용자_거절() throws Exception {
		me("9999999999").andExpect(status().isOk())
				.andExpect(jsonPath("$.rsp_code").value("A0999"))
				.andExpect(jsonPath("$.api_tran_id").isNotEmpty())
				.andExpect(jsonPath("$.user_seq_no").doesNotExist())
				.andExpect(jsonPath("$.res_list").doesNotExist());
	}

	@Test
	@DisplayName("X-API-Key가 없으면 두 API 모두 401이다")
	void 키_없으면_401() throws Exception {
		mvc.perform(get("/v2.0/user/me").param("user_seq_no", USER_1)).andExpect(status().isUnauthorized());
		mvc.perform(post("/mock/users/lookup").contentType(MediaType.APPLICATION_JSON)
				.content("{\"user_name\":\"테스트일\"}")).andExpect(status().isUnauthorized());
	}

	@Test
	@DisplayName("lookup은 이름이 같은 사용자가 1명이면 A0000과 사용자 번호를 준다")
	void 한_명이면_번호() throws Exception {
		lookup("{\"user_name\":\"테스트이\"}").andExpect(status().isOk())
				.andExpect(jsonPath("$.rsp_code").value("A0000"))
				.andExpect(jsonPath("$.user_seq_no").value("1100000002"));
	}

	@Test
	@DisplayName("lookup은 0명이면(없는 이름 · 빈 이름 · 대소문자나 끝 공백만 다른 이름) 번호 없이 거절한다")
	void 영_명이면_거절() throws Exception {
		for (String body : new String[] {"{\"user_name\":\"없는이름\"}", "{\"user_name\":\"\"}", "{}",
				"{\"user_name\":\"testeight\"}", "{\"user_name\":\"TestEight \"}"}) {
			lookup(body).andExpect(status().isOk())
					.andExpect(jsonPath("$.rsp_code").value("A0999"))
					.andExpect(jsonPath("$.user_seq_no").doesNotExist());
		}
	}

	@Test
	@DisplayName("lookup은 같은 이름이 2명이면 번호 없이 거절한다")
	void 두_명이면_거절() throws Exception {
		jdbc.update("insert into tb_opbk_user_m (opbk_user_no, sncn_cd, cust_id, user_nm) values ('1100000099', 'TESTAUTH99', 'C0099', '테스트일')");

		lookup("{\"user_name\":\"테스트일\"}").andExpect(status().isOk())
				.andExpect(jsonPath("$.rsp_code").value("A0999"))
				.andExpect(jsonPath("$.user_seq_no").doesNotExist());
	}

	@Test
	@DisplayName("lookup에 깨진 JSON을 보내면 400과 일반 문구만 주고 본문 조각은 응답 · 로그에 없다")
	void 깨진_JSON은_400(CapturedOutput output) throws Exception {
		lookup("{\"user_name\": BrokenName}").andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.length()").value(1))
				.andExpect(jsonPath("$.rsp_message").value("요청 본문을 읽을 수 없습니다."));

		assertThat(output).doesNotContain("BrokenName");
	}

	@Test
	@DisplayName("두 API를 불러도 이름 · 계좌번호 · 핀테크이용번호가 로그에 남지 않는다")
	void 로그에_안_남음(CapturedOutput output) throws Exception {
		me(USER_1);
		lookup("{\"user_name\":\"테스트일\"}");

		assertThat(output).doesNotContain("테스트일", "901-100-000001", "120202600000000000000001");
	}

}
