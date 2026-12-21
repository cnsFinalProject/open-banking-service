package com.br.openbanking.service;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

// 등록 계좌번호를 표(tb_fntc_bacnt_m)에 넣을 때 쓰는 암호화 · 지문
// 암호문(bacnt_no_enc) = AES-256-GCM, 무작위 IV 12바이트를 암호문 앞에 붙인다. 같은 번호도 매번 다른 암호문이 된다
// 지문(bacnt_no_hash) = HMAC-SHA256 소문자 hex 64자. 같은 번호면 같은 값이라 같은 계좌 두 번 등록을 막는 열쇠로 쓴다
// 키 값 · 계좌번호 원문은 예외 메시지 · 로그에 넣지 않는다
public class AccountNumberCipher {

	private static final int KEY_BYTES = 32;
	private static final int IV_BYTES = 12;
	private static final int TAG_BITS = 128;
	private static final SecureRandom RANDOM = new SecureRandom();

	private final SecretKeySpec encKey;
	private final SecretKeySpec hashKey;

	// 두 키 모두 base64로 32바이트(예: openssl rand -base64 32)
	public AccountNumberCipher(String encKeyBase64, String hashKeyBase64) {
		this.encKey = new SecretKeySpec(decodeKey(encKeyBase64, "계좌번호 암호화 키"), "AES");
		this.hashKey = new SecretKeySpec(decodeKey(hashKeyBase64, "계좌번호 해시 키"), "HmacSHA256");
	}

	public byte[] encrypt(String accountNum) {
		byte[] iv = new byte[IV_BYTES];
		RANDOM.nextBytes(iv);
		try {
			Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
			cipher.init(Cipher.ENCRYPT_MODE, encKey, new GCMParameterSpec(TAG_BITS, iv));
			byte[] body = cipher.doFinal(accountNum.getBytes(StandardCharsets.UTF_8));
			return ByteBuffer.allocate(IV_BYTES + body.length).put(iv).put(body).array();
		} catch (GeneralSecurityException e) {
			throw new IllegalStateException("계좌번호를 암호화하지 못했다", e);
		}
	}

	// 키가 다르거나 암호문이 바뀌었으면 GCM 태그가 맞지 않아 실패한다
	public String decrypt(byte[] encrypted) {
		if (encrypted == null || encrypted.length <= IV_BYTES) {
			throw new IllegalStateException("계좌번호 암호문 길이가 맞지 않다");
		}
		try {
			Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
			cipher.init(Cipher.DECRYPT_MODE, encKey,
					new GCMParameterSpec(TAG_BITS, Arrays.copyOfRange(encrypted, 0, IV_BYTES)));
			byte[] plain = cipher.doFinal(encrypted, IV_BYTES, encrypted.length - IV_BYTES);
			return new String(plain, StandardCharsets.UTF_8);
		} catch (GeneralSecurityException e) {
			throw new IllegalStateException("계좌번호 암호문을 풀지 못했다", e);
		}
	}

	// 지문에는 은행 계좌번호 모양 그대로(하이픈 포함) 넣는다. 모양을 바꾸면 같은 계좌의 지문이 달라져 중복 등록을 못 막는다
	public String hash(String accountNum) {
		try {
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(hashKey);
			return HexFormat.of().formatHex(mac.doFinal(accountNum.getBytes(StandardCharsets.UTF_8)));
		} catch (GeneralSecurityException e) {
			throw new IllegalStateException("계좌번호 지문을 만들지 못했다", e);
		}
	}

	// base64 오류 메시지에 키 글자가 들어갈 수 있어 원래 예외를 붙이지 않는다
	private static byte[] decodeKey(String base64, String label) {
		byte[] key;
		try {
			key = Base64.getDecoder().decode(base64 == null ? "" : base64.strip());
		} catch (IllegalArgumentException e) {
			throw new IllegalArgumentException(label + "가 base64가 아니다");
		}
		if (key.length != KEY_BYTES) {
			throw new IllegalArgumentException(label + "는 base64로 32바이트여야 한다");
		}
		return key;
	}

}
