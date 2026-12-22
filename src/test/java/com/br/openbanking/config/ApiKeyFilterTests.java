package com.br.openbanking.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

@ExtendWith(OutputCaptureExtension.class)
class ApiKeyFilterTests {

	private static final String KEY = "test-openbanking-key";

	private final ApiKeyFilter filter = new ApiKeyFilter(KEY);

	@Test
	@DisplayName("키가 맞으면 다음으로 넘긴다")
	void 맞는_키는_통과한다() throws Exception {
		MockFilterChain chain = new MockFilterChain();
		MockHttpServletResponse response = run(filter, request("/v2.0/user/me", KEY), chain);

		assertThat(response.getStatus()).isEqualTo(200);
		assertThat(chain.getRequest()).isNotNull();
	}

	@Test
	@DisplayName("설정한 키 앞뒤에 줄바꿈이나 공백이 섞여도 맞는 키는 통과한다")
	void 설정_키의_앞뒤_공백은_무시한다() throws Exception {
		for (String configured : new String[] {KEY + "\n", KEY + "\r\n", KEY + " ", " " + KEY}) {
			MockFilterChain chain = new MockFilterChain();
			MockHttpServletResponse response = run(new ApiKeyFilter(configured), request("/v2.0/user/me", KEY), chain);

			assertThat(response.getStatus()).isEqualTo(200);
			assertThat(chain.getRequest()).isNotNull();
		}
	}

	@Test
	@DisplayName("키 헤더가 없으면 401이고 다음으로 넘기지 않는다")
	void 키가_없으면_401() throws Exception {
		MockFilterChain chain = new MockFilterChain();
		MockHttpServletResponse response = run(filter, request("/v2.0/user/me", null), chain);

		assertThat(response.getStatus()).isEqualTo(401);
		assertThat(chain.getRequest()).isNull();
	}

	@Test
	@DisplayName("키가 틀리면 401이고 다음으로 넘기지 않는다")
	void 틀린_키는_401() throws Exception {
		MockFilterChain chain = new MockFilterChain();
		MockHttpServletResponse response = run(filter, request("/v2.0/user/me", KEY + "x"), chain);

		assertThat(response.getStatus()).isEqualTo(401);
		assertThat(chain.getRequest()).isNull();
	}

	@Test
	@DisplayName("설정된 키가 비어 있으면 상태 확인 주소를 빼고 모든 요청을 거절한다")
	void 설정_키가_비면_모두_거절() throws Exception {
		ApiKeyFilter blank = new ApiKeyFilter("");

		for (String given : new String[] {null, "", KEY}) {
			MockFilterChain chain = new MockFilterChain();
			MockHttpServletResponse response = run(blank, request("/v2.0/user/me", given), chain);

			assertThat(response.getStatus()).isEqualTo(401);
			assertThat(chain.getRequest()).isNull();
		}
	}

	@Test
	@DisplayName("상태 확인 주소는 키 없이 통과한다")
	void 상태_확인은_키_없이_통과() throws Exception {
		for (String uri : new String[] {"/actuator/health", "/actuator/health/liveness", "/actuator/health/readiness"}) {
			MockFilterChain chain = new MockFilterChain();
			MockHttpServletResponse response = run(filter, request(uri, null), chain);

			assertThat(response.getStatus()).isEqualTo(200);
			assertThat(chain.getRequest()).isNotNull();
		}
	}

	@Test
	@DisplayName("상태 확인 말고 다른 actuator 주소는 키가 필요하다")
	void 다른_actuator는_키가_필요() throws Exception {
		MockFilterChain chain = new MockFilterChain();
		MockHttpServletResponse response = run(filter, request("/actuator/healthx", null), chain);

		assertThat(response.getStatus()).isEqualTo(401);
	}

	@Test
	@DisplayName("상태 확인 주소 뒤에 ../ 나 다른 경로를 붙이면 키 없이 401이다")
	void 상태_확인_뒤_경로는_키가_필요() throws Exception {
		for (String uri : new String[] {"/actuator/health/../v2.0/user/me", "/actuator/health/%2e%2e/v2.0/user/me", "/actuator/health/other"}) {
			MockFilterChain chain = new MockFilterChain();
			MockHttpServletResponse response = run(filter, request(uri, null), chain);

			assertThat(response.getStatus()).as(uri).isEqualTo(401);
			assertThat(chain.getRequest()).as(uri).isNull();
		}
	}

	@Test
	@DisplayName("거절할 때 받은 키 값도 설정된 키 값도 로그에 남기지 않는다")
	void 키_값은_로그에_없다(CapturedOutput output) throws Exception {
		String wrong = "wrong-key-value-1234";
		run(filter, request("/v2.0/user/me", wrong), new MockFilterChain());

		assertThat(output).contains("401");
		assertThat(output).doesNotContain(wrong).doesNotContain(KEY);
	}

	private static MockHttpServletRequest request(String uri, String key) {
		MockHttpServletRequest request = new MockHttpServletRequest("GET", uri);
		if (key != null) {
			request.addHeader(ApiKeyFilter.HEADER, key);
		}
		return request;
	}

	private static MockHttpServletResponse run(ApiKeyFilter filter, MockHttpServletRequest request, MockFilterChain chain)
			throws Exception {
		MockHttpServletResponse response = new MockHttpServletResponse();
		filter.doFilter(request, response, chain);
		return response;
	}

}
