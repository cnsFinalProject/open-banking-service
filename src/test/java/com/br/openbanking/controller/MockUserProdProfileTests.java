package com.br.openbanking.controller;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.br.openbanking.TestcontainersConfiguration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@Import(TestcontainersConfiguration.class)
@ActiveProfiles("prod")
@SpringBootTest(properties = "MOCK_OPENBANKING_API_KEY=" + UserApiTests.KEY)
@AutoConfigureMockMvc
class MockUserProdProfileTests {

	@Autowired
	MockMvc mvc;

	@Test
	@DisplayName("운영 프로필에서는 맞는 키로 불러도 /mock/users/lookup · /mock/accounts가 404다")
	void 운영_프로필은_404() throws Exception {
		mvc.perform(post("/mock/users/lookup").header("X-API-Key", UserApiTests.KEY)
				.contentType(MediaType.APPLICATION_JSON).content("{\"user_name\":\"테스트일\"}"))
				.andExpect(status().isNotFound());
		mvc.perform(post("/mock/accounts").header("X-API-Key", UserApiTests.KEY)
				.contentType(MediaType.APPLICATION_JSON).content("{\"user_seq_no\":\"1100000001\",\"bank_code_std\":\"902\"}"))
				.andExpect(status().isNotFound());
	}

}
