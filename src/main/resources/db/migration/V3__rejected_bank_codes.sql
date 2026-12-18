-- 바로바로 openbank_db V3 (2026-12-18) · 거절(REJECTED) 때 응답 코드를 API 명세의 거절 코드 5개로 좁힘
-- 거절 코드 404 · 410 · 422 · 423 · 429 (API INT-OB-01 · 02, 12-18 trade 담당 답). 429(하루 한도)는 은행을 부르지 않고 오픈뱅킹이 직접 낸다.
-- 400(처리 중, 다시 조회)은 결과가 아니라 저장하지 않는다. 전에는 000 · 813만 아니면 거절로 받았고, 응답 코드 없는 거절도 받았다.
-- 옛 규칙에서 응답 코드 없이 저장된 거절은 하루 한도 거절이었으므로 429로 채운다. 그 밖의 코드가 든 거절 행이 있으면 마지막 규칙에서 멈춘다.
ALTER TABLE tb_opbk_dlng_t DROP CONSTRAINT ck_opbk_dlng_rspns;
UPDATE tb_opbk_dlng_t SET bank_rspns_cd = '429' WHERE stts_cd = 'REJECTED' AND bank_rspns_cd IS NULL;
ALTER TABLE tb_opbk_dlng_t ADD CONSTRAINT ck_opbk_dlng_rspns CHECK ((stts_cd = 'RECEIVED' AND bank_rspns_cd IS NULL) OR (stts_cd = 'SUCCEEDED' AND bank_rspns_cd IS NOT NULL AND bank_rspns_cd = '000') OR (stts_cd = 'CLOSED' AND bank_rspns_cd IS NOT NULL AND bank_rspns_cd = '813') OR (stts_cd = 'REJECTED' AND bank_rspns_cd IS NOT NULL AND bank_rspns_cd IN ('404', '410', '422', '423', '429')));
