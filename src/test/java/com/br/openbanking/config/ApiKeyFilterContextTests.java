package com.br.openbanking.config;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.br.openbanking.TestcontainersConfiguration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

// 환경 변수 MOCK_OPENBANKING_API_KEY로 키를 주고 띄우면 등록된 필터가 그 키로만 통과시키는지 본다
// 테스트 속성은 환경 변수와 같은 이름이라 application.yaml의 ${MOCK_OPENBANKING_API_KEY:} 연결을 그대로 거친다
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = "MOCK_OPENBANKING_API_KEY=" + ApiKeyFilterContextTests.KEY)
@AutoConfigureMockMvc
class ApiKeyFilterContextTests {

	static final String KEY = "context-test-openbanking-key";

	@Autowired
	MockMvc mvc;

	@Test
	@DisplayName("MOCK_OPENBANKING_API_KEY로 준 키를 실으면 필터를 지나 컨트롤러까지 간다")
	void 설정한_키로_통과한다() throws Exception {
		// 없는 사용자라도 컨트롤러까지 가면 200(거절 rsp_code)이다
		mvc.perform(get("/v2.0/user/me").param("user_seq_no", "0000000000").header(ApiKeyFilter.HEADER, KEY))
				.andExpect(status().isOk());
	}

	@Test
	@DisplayName("다른 키를 실으면 같은 주소가 401이다")
	void 다른_키는_401() throws Exception {
		mvc.perform(get("/v2.0/user/me").header(ApiKeyFilter.HEADER, KEY + "x"))
				.andExpect(status().isUnauthorized());
	}

}
