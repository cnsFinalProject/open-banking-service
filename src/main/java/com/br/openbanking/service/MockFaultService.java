package com.br.openbanking.service;

import java.time.Duration;
import java.util.Arrays;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

// 장애 시연(F-TR-21). local · dev가 아니면 빈이 없어 X-Mock-Fault 헤더를 무시한다
@Slf4j
@Service
@Profile({"local", "dev"})
public class MockFaultService {

	// REJECT 거절, NO_RESPONSE_BEFORE 은행에 안 닿음, NO_RESPONSE_AFTER 처리 뒤 응답 사라짐, LATE 은행에 늦게 도착
	enum Fault {
		REJECT, NO_RESPONSE_BEFORE, NO_RESPONSE_AFTER, LATE
	}

	private final Duration answerDelay;
	private final Duration lateCallDelay;

	public MockFaultService(@Value("${openbanking.mock-fault.answer-delay}") Duration answerDelay,
			@Value("${openbanking.mock-fault.late-call-delay}") Duration lateCallDelay) {
		this.answerDelay = answerDelay;
		this.lateCallDelay = lateCallDelay;
	}

	// 헤더가 없으면 null. 오타를 정상 이체로 처리하지 않게 모르는 값은 400이고, 받은 값은 남기지 않는다
	Fault parse(String header) {
		if (header == null) {
			return null;
		}
		return Arrays.stream(Fault.values()).filter(fault -> fault.name().equals(header)).findFirst()
				.orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST));
	}

	// trade의 제한 시간(2초)을 넘길 때까지 답을 붙잡는다. 트랜잭션 밖에서 부른다
	void delayAnswer() {
		sleep(answerDelay);
	}

	// 가상 스레드는 데몬이라 서버 종료를 막지 않는다. 기다리는 중에 꺼지면 은행 호출은 사라진다(은행에 안 닿은 것과 같음)
	void callLate(String bankTranId, Runnable bankCall) {
		Thread.ofVirtual().name("mock-fault-late").start(() -> {
			if (!sleep(lateCallDelay)) {
				return;
			}
			try {
				bankCall.run();
			} catch (RuntimeException e) {
				// 받을 요청이 없다. 예외 문장에 요청 값이 들어갈 수 있어 종류만 남긴다
				log.error("늦은 은행 호출 실패 bank_tran_id={} {}", bankTranId, e.getClass().getSimpleName());
			}
		});
	}

	private static boolean sleep(Duration duration) {
		try {
			Thread.sleep(duration);
			return true;
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return false;
		}
	}

}
