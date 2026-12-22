package com.br.openbanking.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Set;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

// 호출자 확인: trade만 모의 오픈뱅킹을 부를 수 있게 X-API-Key를 본다(계획 1-1 ⑤)
// 키가 없거나 틀리면 컨트롤러에 닿기 전에 401로 끝나서 아무것도 저장되지 않는다. 설정된 키가 비어 있으면 상태 확인 주소(/actuator/health · liveness · readiness)는 빼고 모든 요청을 거절한다
// 키 값은 로그 · 응답에 남기지 않는다. 설정에는 SHA-256 해시만 들고 있고, 비교도 해시끼리 상수 시간으로 한다
// TODO(결정필요): 배포 환경에서 키를 Secrets Manager에서 받는 방법(인프라와 정함). 지금은 환경 변수 MOCK_OPENBANKING_API_KEY
// TODO(결정필요): 401 응답 본문 모양. 지금은 본문 없이 상태 코드만 준다
@Slf4j
@Component
public class ApiKeyFilter extends OncePerRequestFilter {

	static final String HEADER = "X-API-Key";

	// 키 없이 받는 상태 확인 주소. 앞부분 비교는 ../ 같은 주소로 키 검사를 건너뛸 수 있어 정확히 같은 주소만 둔다
	private static final Set<String> HEALTH = Set.of(
			"/actuator/health", "/actuator/health/liveness", "/actuator/health/readiness");

	// 설정된 키의 해시. 키가 비어 있으면 null(상태 확인 주소 빼고 모두 거절)
	private final byte[] expectedHash;

	public ApiKeyFilter(@Value("${openbanking.api-key:}") String apiKey) {
		if (apiKey == null || apiKey.isBlank()) {
			log.warn("X-API-Key 설정이 비어 있어 상태 확인 주소(/actuator/health · liveness · readiness)는 빼고 모든 요청을 거절한다");
			this.expectedHash = null;
		} else {
			// 환경 변수에 키를 넣을 때 끝에 줄바꿈 · 공백이 섞여도 맞는 키가 거절되지 않게 한다
			this.expectedHash = sha256(apiKey.strip());
		}
	}

	// 상태 확인은 키 없이 받는다(컨테이너 상태 점검용)
	@Override
	protected boolean shouldNotFilter(HttpServletRequest request) {
		return HEALTH.contains(request.getRequestURI());
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		String given = request.getHeader(HEADER);
		if (expectedHash == null || given == null || !MessageDigest.isEqual(expectedHash, sha256(given))) {
			// 주소에 핀테크이용번호 · 계좌번호가 들어갈 수 있어 주소도 남기지 않는다
			log.warn("X-API-Key가 없거나 맞지 않아 401로 거절했다");
			response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
			return;
		}
		chain.doFilter(request, response);
	}

	private static byte[] sha256(String value) {
		try {
			return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("SHA-256을 쓸 수 없다", e);
		}
	}

}
