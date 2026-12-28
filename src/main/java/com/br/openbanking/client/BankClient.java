package com.br.openbanking.client;

import com.br.openbanking.dto.BankAccountListResponse;
import com.br.openbanking.dto.BankBalanceResponse;
import com.br.openbanking.dto.BankTransactionListResponse;
import com.br.openbanking.dto.BankTransactionRequest;
import com.br.openbanking.dto.BankTransactionResponse;
import com.br.openbanking.entity.Bank;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;
import lombok.extern.slf4j.Slf4j;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.core5.util.Timeout;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

// 모의 은행 A · B를 부르는 단일 창구. 주소는 은행 상태 표의 서버 주소로 고른다
// 응답이 없어도 다시 보내지 않는다(P2). 키 값은 로그에 남기지 않는다
@Slf4j
@Component
public class BankClient {

	// 단계별 제한. 응답 1초는 「다음 데이터가 올 때까지」라 본문이 조금씩 오면 합계가 끝없이 늘어난다
	private static final Duration POOL_WAIT_TIMEOUT = Duration.ofMillis(200);
	private static final Duration CONNECT_TIMEOUT = Duration.ofMillis(300);
	private static final Duration RESPONSE_TIMEOUT = Duration.ofMillis(1000);
	// 빈 연결 기다리기부터 본문을 다 읽을 때까지의 전체 기한(계획서의 은행 호출 시간). trade의 2초 제한 안에 오픈뱅킹이 503을 줄 수 있다
	private static final Duration TOTAL_TIMEOUT = Duration.ofMillis(1500);

	// 동시에 부를 수 있는 수. trade → 오픈뱅킹 연결 풀 20개와 맞췄다. 기본값(은행마다 5개)이면 6번째 이체부터 빈 연결을 못 얻는다
	private static final int MAX_CONNECTIONS_PER_BANK = 20;
	private static final int MAX_CONNECTIONS = 40;

	private static final Set<String> ACCOUNT_STATUSES = Set.of("ACTIVE", "SUSPENDED", "CLOSED");

	private final CloseableHttpClient httpClient = httpClient();
	private final RestClient restClient;

	public BankClient(RestClient.Builder builder, JsonMapper jsonMapper,
			@Value("${openbanking.bank.api-key:}") String apiKey) {
		if (apiKey.isBlank()) {
			log.warn("MOCK_BANK_API_KEY가 비어 있어 모의 은행 호출이 401로 거절된다");
		} else {
			// 은행도 앞뒤 공백 · 줄바꿈을 떼고 비교한다
			builder.defaultHeader("X-API-Key", apiKey.strip());
		}
		// 소수 금액(2.9)을 잘라 2원으로 읽지 않고 읽기 실패로 본다. 이 클라이언트에만 적용한다
		JsonMapper bankMapper = jsonMapper.rebuild().disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT).build();
		this.restClient = builder.requestFactory(requestFactory(httpClient))
				.configureMessageConverters(converters -> converters.withJsonConverter(new JacksonJsonHttpMessageConverter(bankMapper)))
				// 기본 처리기는 4xx · 5xx만 예외로 만들어 3xx 본문을 정상 응답으로 읽는다
				.defaultStatusHandler(HttpStatusCode::is3xxRedirection, (request, response) -> {
					throw new RestClientResponseException("은행이 리다이렉트로 답했다", response.getStatusCode(),
							response.getStatusText(), null, null, null);
				})
				.build();
	}

	@PreDestroy
	void close() throws IOException {
		httpClient.close();
	}

	// 잔액. 은행에 그 계좌가 없으면(404) 비어 있다
	// TODO(결정필요): 은행 응답 없음 · 5xx · 읽을 수 없는 본문은 503, 404가 아닌 4xx(키 · 주소 설정 오류)는 500(가안)
	// 예외 문장에 주소(계좌번호)나 본문이 들어갈 수 있어 원래 예외를 붙이지도 남기지도 않는다
	public Optional<BankBalanceResponse> getBalance(Bank bank, String accountNum) {
		return get(bank, "/accounts/{no}/balance", BankBalanceResponse.class, accountNum);
	}

	// 거래내역 한 쪽. cursor가 null이면 첫 쪽이고, 은행에 그 계좌가 없으면(404) 비어 있다. 실패 처리는 잔액과 같다
	public Optional<BankTransactionListResponse> getTransactions(Bank bank, String accountNum, LocalDate from,
			LocalDate to, Long cursor) {
		String path = "/accounts/{no}/transactions?from={from}&to={to}" + (cursor == null ? "" : "&cursor={cursor}");
		return get(bank, path, BankTransactionListResponse.class, accountNum, from, to, cursor);
	}

	// 고객의 계좌 목록. 없으면 빈 목록이다. 은행은 없는 고객에도 200을 주므로 404는 주소 설정 오류(500)다
	public List<BankAccountListResponse.Account> getClientAccounts(Bank bank, String clientId) {
		List<BankAccountListResponse.Account> items = get(bank, "/clients/{id}/accounts", BankAccountListResponse.class, clientId)
				.orElseThrow(() -> {
					log.error("은행 호출 오류 bank={} status=404", bank.getBankCodeStd());
					return new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR);
				}).items();
		if (items == null || items.stream().anyMatch(BankClient::isBroken)) {
			log.warn("은행 계좌 목록에 빠진 칸이나 모르는 상태가 있다 bank={}", bank.getBankCodeStd());
			throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
		}
		return items;
	}

	// 출금. 은행의 bankRspCode를 그대로 준다(본문이나 칸이 없으면 null). 업무 거절도 HTTP 200이라 404는 「없음」이 아니라 주소 설정 오류(500)다
	// 503은 결과 모름이다. 은행의 잠금 대기 1초와 여기 응답 대기 1초가 겹쳐, 은행이 400(저장한 것 없음)을 주기 전에 시간 초과가 먼저 날 수 있다. 둘 다 결과 모름이다
	public String withdraw(Bank bank, String accountNum, BankTransactionRequest request) {
		return transact(bank, "/accounts/{no}/transactions?command=withdrawal", accountNum, request);
	}

	// 입금 · 반환. 결과를 읽는 법은 출금과 같다
	public String deposit(Bank bank, String accountNum, BankTransactionRequest request) {
		return transact(bank, "/accounts/{no}/transactions?command=deposit", accountNum, request);
	}

	// 결과 확정. 은행에 기록이 없으면 번호를 닫고 813을 준다. 돈은 움직이지 않는다. 결과를 읽는 법은 출금과 같다
	public String settle(Bank bank, String bankTranId) {
		return bankRspCode(bank, restClient.post().uri(bank.getServerUrl() + "/transactions/{id}/settle", bankTranId));
	}

	private String transact(Bank bank, String path, String accountNum, BankTransactionRequest request) {
		return bankRspCode(bank, restClient.post().uri(bank.getServerUrl() + path, accountNum)
				.contentType(MediaType.APPLICATION_JSON).body(request));
	}

	private static String bankRspCode(Bank bank, RestClient.RequestHeadersSpec<?> request) {
		try {
			BankTransactionResponse body = withinTotalTimeout(() -> request.retrieve().body(BankTransactionResponse.class));
			return body == null ? null : body.bankRspCode();
		} catch (RestClientException e) {
			throw failure(bank, e);
		}
	}

	private static boolean isBroken(BankAccountListResponse.Account account) {
		return account == null || isBlank(account.accountNo()) || isBlank(account.holderName())
				|| isBlank(account.status()) || !ACCOUNT_STATUSES.contains(account.status());
	}

	private static boolean isBlank(String value) {
		return value == null || value.isBlank();
	}

	// 404면 비어 있다. 계좌번호 · 고객 ID는 uri 변수로 넘긴다. 지표 uri 태그에 틀만 남는다
	private <T> Optional<T> get(Bank bank, String path, Class<T> type, Object... variables) {
		T body;
		try {
			body = withinTotalTimeout(() -> restClient.get().uri(bank.getServerUrl() + path, variables).retrieve().body(type));
		} catch (HttpClientErrorException.NotFound e) {
			return Optional.empty();
		} catch (RestClientException e) {
			throw failure(bank, e);
		}
		if (body == null) {
			log.warn("은행 응답 본문 없음 bank={}", bank.getBankCodeStd());
			throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
		}
		return Optional.of(body);
	}

	// 4xx는 키 · 주소 설정 오류라 500, 나머지는 503
	private static ResponseStatusException failure(Bank bank, RestClientException e) {
		if (e instanceof HttpClientErrorException clientError) {
			log.error("은행 호출 오류 bank={} status={}", bank.getBankCodeStd(), clientError.getStatusCode().value());
			return new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR);
		}
		log.warn("은행 호출 실패 bank={} status={} {}", bank.getBankCodeStd(),
				e instanceof RestClientResponseException r ? r.getStatusCode().value() : "없음",
				e.getClass().getSimpleName());
		return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
	}

	// 호출을 가상 스레드에 맡기고 전체 기한까지만 기다린다. 끊을 수 없는 주소 찾기(DNS)가 늦어도 부른 쪽은 제때 답을 받는다
	// 가상 스레드는 소켓을 읽다가 interrupt를 받으면 소켓이 닫히므로 cancel(true)만으로 은행 요청도 끊긴다
	private static <T> T withinTotalTimeout(Supplier<T> call) {
		FutureTask<T> task = new FutureTask<>(call::get);
		Thread.ofVirtual().name("bank-call").start(task);
		try {
			return task.get(TOTAL_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
		} catch (TimeoutException e) {
			task.cancel(true);
			throw new ResourceAccessException("은행 호출 전체 기한을 넘겼다");
		} catch (InterruptedException e) {
			task.cancel(true);
			Thread.currentThread().interrupt();
			throw new ResourceAccessException("은행 호출을 기다리다 중단됐다");
		} catch (ExecutionException e) {
			if (e.getCause() instanceof RuntimeException cause) {
				throw cause;
			}
			throw new IllegalStateException("은행 호출이 예상하지 못한 오류로 끝났다");
		}
	}

	// 연결 제한을 걸고 자동 재시도를 끈다. 리다이렉트를 따라가면 X-API-Key가 다른 주소로 나가므로 따르지 않는다
	private static CloseableHttpClient httpClient() {
		return HttpClients.custom()
				.setConnectionManager(PoolingHttpClientConnectionManagerBuilder.create()
						.setDefaultConnectionConfig(ConnectionConfig.custom().setConnectTimeout(Timeout.of(CONNECT_TIMEOUT)).build())
						.setMaxConnPerRoute(MAX_CONNECTIONS_PER_BANK)
						.setMaxConnTotal(MAX_CONNECTIONS)
						.build())
				.disableAutomaticRetries()
				.disableRedirectHandling()
				.build();
	}

	// 빈 연결 기다리기(기본 3분) · 응답 대기를 막는다
	private static HttpComponentsClientHttpRequestFactory requestFactory(CloseableHttpClient httpClient) {
		HttpComponentsClientHttpRequestFactory factory = new HttpComponentsClientHttpRequestFactory(httpClient);
		factory.setConnectionRequestTimeout(POOL_WAIT_TIMEOUT);
		factory.setReadTimeout(RESPONSE_TIMEOUT);
		return factory;
	}

}
