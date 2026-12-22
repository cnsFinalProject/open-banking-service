-- Flyway V4 (2026-12-22): 공통 열 네 칸(최초등록자 · 생성일시 · 최종수정자 · 수정일시)을 모든 표에 맞춘다
--   강사님 DB 확인 의견: 행을 누가 만들고 바꿨는지, 사람이 아니라 서비스가 했으면 어느 서비스인지 남긴다.
--   값: MBR:<회원 ID(sn)> · OPTR:<운영자 ID(sn)> · SVC:<서비스 이름>. 요청한 회원 · 운영자를 적고, 예약 작업 · 이벤트 처리처럼
--   사람이 시키지 않은 일만 SVC. 앱이 비우면 기본값 SVC:open-banking-service이라, 이미 있는 행도 이 값으로 채워진다(자동으로 누구인지 알 수는 없다).
--   칸 순서는 등록자 → 생성일시 → 수정자 → 수정일시. 기록만 쌓던 표에도 수정자 · 수정일시를 둔다(값은 보통 등록 때와 같다).
--   shedlock은 라이브러리 표라 뺀다. 앞글자 · 대소문자는 ck_<표>_rgtr가 막는다.
ALTER TABLE tb_bank_stts_m
  ADD COLUMN frst_rgtr_id VARCHAR(50) NOT NULL DEFAULT 'SVC:open-banking-service' COMMENT '최초등록자아이디' AFTER chck_end_dt,
  ADD COLUMN last_mdfr_id VARCHAR(50) NOT NULL DEFAULT 'SVC:open-banking-service' COMMENT '최종수정자아이디' AFTER crt_dt,
  ADD CONSTRAINT ck_bank_stts_rgtr CHECK (frst_rgtr_id REGEXP '(?-i)^(MBR:[1-9][0-9]*|OPTR:[1-9][0-9]*|SVC:[a-z]+(-[a-z]+)*-service)\\z' AND last_mdfr_id REGEXP '(?-i)^(MBR:[1-9][0-9]*|OPTR:[1-9][0-9]*|SVC:[a-z]+(-[a-z]+)*-service)\\z');

ALTER TABLE tb_opbk_user_m
  ADD COLUMN frst_rgtr_id VARCHAR(50) NOT NULL DEFAULT 'SVC:open-banking-service' COMMENT '최초등록자아이디' AFTER user_nm,
  ADD COLUMN last_mdfr_id VARCHAR(50) NOT NULL DEFAULT 'SVC:open-banking-service' COMMENT '최종수정자아이디' AFTER crt_dt,
  ADD CONSTRAINT ck_opbk_user_rgtr CHECK (frst_rgtr_id REGEXP '(?-i)^(MBR:[1-9][0-9]*|OPTR:[1-9][0-9]*|SVC:[a-z]+(-[a-z]+)*-service)\\z' AND last_mdfr_id REGEXP '(?-i)^(MBR:[1-9][0-9]*|OPTR:[1-9][0-9]*|SVC:[a-z]+(-[a-z]+)*-service)\\z');

ALTER TABLE tb_fntc_bacnt_m
  ADD COLUMN frst_rgtr_id VARCHAR(50) NOT NULL DEFAULT 'SVC:open-banking-service' COMMENT '최초등록자아이디' AFTER stts_cd,
  ADD COLUMN last_mdfr_id VARCHAR(50) NOT NULL DEFAULT 'SVC:open-banking-service' COMMENT '최종수정자아이디' AFTER crt_dt,
  ADD CONSTRAINT ck_fntc_bacnt_rgtr CHECK (frst_rgtr_id REGEXP '(?-i)^(MBR:[1-9][0-9]*|OPTR:[1-9][0-9]*|SVC:[a-z]+(-[a-z]+)*-service)\\z' AND last_mdfr_id REGEXP '(?-i)^(MBR:[1-9][0-9]*|OPTR:[1-9][0-9]*|SVC:[a-z]+(-[a-z]+)*-service)\\z');

ALTER TABLE tb_opbk_dlng_t
  ADD COLUMN frst_rgtr_id VARCHAR(50) NOT NULL DEFAULT 'SVC:open-banking-service' COMMENT '최초등록자아이디' AFTER bank_rspns_cd,
  ADD COLUMN last_mdfr_id VARCHAR(50) NOT NULL DEFAULT 'SVC:open-banking-service' COMMENT '최종수정자아이디' AFTER crt_dt,
  ADD CONSTRAINT ck_opbk_dlng_rgtr CHECK (frst_rgtr_id REGEXP '(?-i)^(MBR:[1-9][0-9]*|OPTR:[1-9][0-9]*|SVC:[a-z]+(-[a-z]+)*-service)\\z' AND last_mdfr_id REGEXP '(?-i)^(MBR:[1-9][0-9]*|OPTR:[1-9][0-9]*|SVC:[a-z]+(-[a-z]+)*-service)\\z');

ALTER TABLE tb_issu_tkn_t
  ADD COLUMN frst_rgtr_id VARCHAR(50) NOT NULL DEFAULT 'SVC:open-banking-service' COMMENT '최초등록자아이디' AFTER issu_dt,
  ADD COLUMN last_mdfr_id VARCHAR(50) NOT NULL DEFAULT 'SVC:open-banking-service' COMMENT '최종수정자아이디' AFTER crt_dt,
  ADD CONSTRAINT ck_issu_tkn_rgtr CHECK (frst_rgtr_id REGEXP '(?-i)^(MBR:[1-9][0-9]*|OPTR:[1-9][0-9]*|SVC:[a-z]+(-[a-z]+)*-service)\\z' AND last_mdfr_id REGEXP '(?-i)^(MBR:[1-9][0-9]*|OPTR:[1-9][0-9]*|SVC:[a-z]+(-[a-z]+)*-service)\\z');

ALTER TABLE tb_sncn_cd_t
  ADD COLUMN frst_rgtr_id VARCHAR(50) NOT NULL DEFAULT 'SVC:open-banking-service' COMMENT '최초등록자아이디' AFTER use_dt,
  ADD COLUMN last_mdfr_id VARCHAR(50) NOT NULL DEFAULT 'SVC:open-banking-service' COMMENT '최종수정자아이디' AFTER crt_dt,
  ADD CONSTRAINT ck_sncn_cd_rgtr CHECK (frst_rgtr_id REGEXP '(?-i)^(MBR:[1-9][0-9]*|OPTR:[1-9][0-9]*|SVC:[a-z]+(-[a-z]+)*-service)\\z' AND last_mdfr_id REGEXP '(?-i)^(MBR:[1-9][0-9]*|OPTR:[1-9][0-9]*|SVC:[a-z]+(-[a-z]+)*-service)\\z');
