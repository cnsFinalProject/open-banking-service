package com.br.openbanking.client;

import com.br.openbanking.dto.BankBalanceResponse;
import com.br.openbanking.entity.Bank;
import java.time.Duration;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.core5.util.Timeout;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;

// 모의 은행 A · B를 부르는 단일 창구. 주소는 은행 상태 표의 서버 주소로 고른다
// 응답이 없어도 다시 보내지 않는다(P2). 키 값은 로그에 남기지 않는다
@Slf4j
@Component
public class BankClient {

	// 셋을 합쳐 1.5초(계획서의 은행 호출 시간). trade의 2초 제한 안에 오픈뱅킹이 503을 줄 수 있다
	private static final Duration POOL_WAIT_TIMEOUT = Duration.ofMillis(200);
	private static final Duration CONNECT_TIMEOUT = Duration.ofMillis(300);
	private static final Duration RESPONSE_TIMEOUT = Duration.ofMillis(1000);

	private final RestClient restClient;

	public BankClient(RestClient.Builder builder, @Value("${openbanking.bank.api-key:}") String apiKey) {
		if (apiKey.isBlank()) {
			log.warn("MOCK_BANK_API_KEY가 비어 있어 모의 은행 호출이 401로 거절된다");
		} else {
			// 은행도 앞뒤 공백 · 줄바꿈을 떼고 비교한다
			builder.defaultHeader("X-API-Key", apiKey.strip());
		}
		this.restClient = builder.requestFactory(requestFactory()).build();
	}

	// 잔액. 은행에 그 계좌가 없으면(404) 비어 있다
	// TODO(결정필요): 은행 응답 없음 · 5xx · 읽을 수 없는 본문은 503, 404가 아닌 4xx(키 · 주소 설정 오류)는 500(가안)
	// 예외 문장에 주소(계좌번호)나 본문이 들어갈 수 있어 원래 예외를 붙이지도 남기지도 않는다
	public Optional<BankBalanceResponse> getBalance(Bank bank, String accountNum) {
		BankBalanceResponse body;
		try {
			// 계좌번호는 uri 변수로 넘긴다. 지표 uri 태그에 틀만 남는다
			body = restClient.get().uri(bank.getServerUrl() + "/accounts/{no}/balance", accountNum)
					.retrieve().body(BankBalanceResponse.class);
		} catch (HttpClientErrorException.NotFound e) {
			return Optional.empty();
		} catch (HttpClientErrorException e) {
			log.error("은행 호출 오류 bank={} status={}", bank.getBankCodeStd(), e.getStatusCode().value());
			throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR);
		} catch (RestClientException e) {
			log.warn("은행 호출 실패 bank={} status={} {}", bank.getBankCodeStd(),
					e instanceof RestClientResponseException r ? r.getStatusCode().value() : "없음",
					e.getClass().getSimpleName());
			throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
		}
		if (body == null) {
			log.warn("은행 응답 본문 없음 bank={}", bank.getBankCodeStd());
			throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
		}
		return Optional.of(body);
	}

	// 빈 연결 기다리기(기본 3분) · 연결 · 응답 대기를 각각 막고 자동 재시도를 끈다
	private static HttpComponentsClientHttpRequestFactory requestFactory() {
		HttpComponentsClientHttpRequestFactory factory = new HttpComponentsClientHttpRequestFactory(HttpClients.custom()
				.setConnectionManager(PoolingHttpClientConnectionManagerBuilder.create()
						.setDefaultConnectionConfig(ConnectionConfig.custom().setConnectTimeout(Timeout.of(CONNECT_TIMEOUT)).build())
						.build())
				.disableAutomaticRetries()
				.build());
		factory.setConnectionRequestTimeout(POOL_WAIT_TIMEOUT);
		factory.setReadTimeout(RESPONSE_TIMEOUT);
		return factory;
	}

}
