package com.br.openbanking.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.br.openbanking.entity.Bank;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

class BankClientTests {

	@Test
	@DisplayName("컨텍스트가 끝나면 HTTP 클라이언트가 닫혀 더는 은행으로 나가지 않는다")
	void 컨텍스트_종료_때_닫힘() throws Exception {
		AtomicInteger calls = new AtomicInteger();
		HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/", exchange -> {
			calls.incrementAndGet();
			byte[] body = "{\"balance\":1,\"availableBalance\":1}".getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(200, body.length);
			exchange.getResponseBody().write(body);
			exchange.close();
		});
		server.start();
		Bank bank = mock(Bank.class);
		when(bank.getServerUrl()).thenReturn("http://127.0.0.1:" + server.getAddress().getPort());
		BankClient[] client = new BankClient[1];
		try {
			new ApplicationContextRunner()
					.withBean(RestClient.Builder.class, RestClient::builder)
					.withBean(JsonMapper.class, JsonMapper::new)
					.withUserConfiguration(BankClient.class)
					.run(context -> {
						client[0] = context.getBean(BankClient.class);
						assertThat(client[0].getBalance(bank, "1")).isPresent();
					});

			assertThatThrownBy(() -> client[0].getBalance(bank, "1")).isInstanceOf(RuntimeException.class);
			assertThat(calls).hasValue(1);
		} finally {
			server.stop(0);
		}
	}

}
