package com.br.openbanking.controller;

import com.br.openbanking.dto.UserLookupRequest;
import com.br.openbanking.dto.UserLookupResponse;
import com.br.openbanking.service.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

// 금결원에 없는 모의 전용 주소. local · dev가 아니면 빈이 없어 404다
@RestController
@Profile({"local", "dev"})
@RequiredArgsConstructor
public class MockUserController {

	private final UserService userService;

	// INT-OB-06 모의 사용자 찾기. 이름이 주소에 남지 않게 POST로 받는다
	@PostMapping("/mock/users/lookup")
	public UserLookupResponse lookup(@RequestBody UserLookupRequest request) {
		return userService.lookup(request.userName());
	}

	// 예외 메시지에 요청 본문 조각(실명)이 들어갈 수 있어 예외를 받지도 남기지도 않는다
	@ExceptionHandler(HttpMessageNotReadableException.class)
	@ResponseStatus(HttpStatus.BAD_REQUEST)
	public UserLookupResponse unreadableBody() {
		return new UserLookupResponse(null, "요청 본문을 읽을 수 없습니다.", null);
	}

}
