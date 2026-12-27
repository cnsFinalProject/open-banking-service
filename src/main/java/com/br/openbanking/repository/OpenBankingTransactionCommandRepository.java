package com.br.openbanking.repository;

import com.br.openbanking.entity.OpenBankingTransactionStatus;
import com.br.openbanking.entity.OpenBankingTransactionType;
import javax.sql.DataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.SQLErrorCodeSQLExceptionTranslator;
import org.springframework.stereotype.Repository;

// 이체 접수 대장을 바꾸는 SQL. 트랜잭션은 서비스가 연다
// TODO(결정필요): 접수 줄의 등록자 · 수정자는 지금 DB 기본값(SVC:open-banking-service)이다. trade가 요청한 회원을 넘기는 약속이 생기면 기록한다
@Repository
public class OpenBankingTransactionCommandRepository {

	private final JdbcTemplate jdbc;

	// 기본 변환기는 MariaDB 잠금 대기 초과(1205)를 잠금 예외로 알아보지 못해 오류 번호로 나누는 변환기를 쓴다
	public OpenBankingTransactionCommandRepository(DataSource dataSource) {
		this.jdbc = new JdbcTemplate(dataSource);
		this.jdbc.setExceptionTranslator(new SQLErrorCodeSQLExceptionTranslator(dataSource));
	}

	// 같은 사용자의 출금을 한 줄로 세운다. 1초 안에 못 잠그면 PessimisticLockingFailureException이다
	public void lockUser(String userSeqNo) {
		jdbc.queryForObject("select opbk_user_no from tb_opbk_user_m where opbk_user_no = ? for update wait 1",
				String.class, userSeqNo);
	}

	// 번호 선점(P3). 같은 번호가 있으면 DuplicateKeyException이다. JPA save()는 같은 번호를 덮어써서 쓰지 않는다
	public void insertReceived(String bankTranId, OpenBankingTransactionType type, String userSeqNo, String fintechUseNum,
			long amount) {
		jdbc.update("insert into tb_opbk_dlng_t (bank_dlng_id, dlng_type_cd, opbk_user_no, fntc_utztn_no, amt, stts_cd)"
				+ " values (?, ?, ?, ?, ?, 'RECEIVED')", bankTranId, type.name(), userSeqNo, fintechUseNum, amount);
	}

	// 접수한 적 없는 번호를 닫는다. 그 뒤에 늦게 온 이체는 A0326이다. 사용자와 등록 계좌는 알 수 없어 비운다
	// 그 사이 접수됐으면 DuplicateKeyException, 접수가 커밋되지 않아 1초 안에 못 넣으면 PessimisticLockingFailureException이다
	public void insertClosed(String bankTranId, OpenBankingTransactionType type, long amount, String rspCode) {
		jdbc.update("set statement innodb_lock_wait_timeout = 1 for"
				+ " insert into tb_opbk_dlng_t (bank_dlng_id, dlng_type_cd, amt, stts_cd, rspns_cd, bank_rspns_cd)"
				+ " values (?, ?, ?, 'CLOSED', ?, '813')", bankTranId, type.name(), amount, rspCode);
	}

	// 접수한 지 30초가 지났는지. 접수 시각을 DB가 넣으므로 비교도 앱 시계가 아니라 DB 시각으로 한다
	public boolean isReceivedLongAgo(String bankTranId) {
		return jdbc.queryForObject("select crt_dt <= current_timestamp(3) - interval 30 second"
				+ " from tb_opbk_dlng_t where bank_dlng_id = ?", Boolean.class, bankTranId);
	}

	// 방금 접수한 줄과 같은 날(한국 0시부터, crt_dt는 UTC) 그 사용자의 출금 합계. 접수한 줄도 들어간다
	// 날짜를 앱 시계가 아니라 접수한 줄의 시각으로 정해, 0시를 걸쳐도 자기 줄이 합계에서 빠지지 않는다
	// TODO(결정필요): 나중에 반환된 출금도 한도에 넣을지(계획서 5-2의 16, 팀 확인 전). 지금은 넣는다
	public long sumWithdrawalsOfSameDay(String bankTranId) {
		return jdbc.queryForObject("""
				select sum(t.amt)
				  from tb_opbk_dlng_t me
				  join tb_opbk_dlng_t t on t.opbk_user_no = me.opbk_user_no
				 where me.bank_dlng_id = ?
				   and t.dlng_type_cd = 'WITHDRAW'
				   and t.stts_cd in ('RECEIVED', 'SUCCEEDED')
				   and t.crt_dt >= timestamp(date(me.crt_dt + interval 9 hour)) - interval 9 hour""",
				Long.class, bankTranId);
	}

	// 접수 상태일 때만 결과를 저장한다(P4). 다른 처리가 먼저 확정했으면 바꾸지 않고 false
	public boolean finish(String bankTranId, OpenBankingTransactionStatus status, String rspCode, String bankRspCode) {
		return jdbc.update("update tb_opbk_dlng_t set stts_cd = ?, rspns_cd = ?, bank_rspns_cd = ?"
				+ " where bank_dlng_id = ? and stts_cd = 'RECEIVED'", status.name(), rspCode, bankRspCode, bankTranId) == 1;
	}

}
