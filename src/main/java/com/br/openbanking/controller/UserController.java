package com.br.openbanking.controller;

import com.br.openbanking.dto.UserInfoResponse;
import com.br.openbanking.service.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class UserController {

	private final UserService userService;

	// 사용자정보조회(금결원 명세 v2.2.1 2.2.1)
	@GetMapping("/v2.0/user/me")
	public UserInfoResponse me(@RequestParam("user_seq_no") String userSeqNo) {
		return userService.getUserInfo(userSeqNo);
	}

}
