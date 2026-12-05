package com.moahome.server.closing.repo;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.moahome.server.closing.dto.MonthlySettlementClosing.Action;

@Repository
public class MonthlySettlementEventRepository {
	private final JdbcTemplate jdbc;

	public MonthlySettlementEventRepository(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	public record Event(LocalDate month, int revision, Action action, UUID actor, String actorNameEncrypted,
	    OffsetDateTime actedAt, String reasonEncrypted) { }

	public LocalDate latestClosedMonth(UUID property) {
		return jdbc.queryForObject("select latest_closed_settlement_month(?)", LocalDate.class, property);
	}

	/** 화면에는 변경 이력만 읽고 확정 자료 본문은 선택한 버전 한 건만 읽습니다. */
	public List<Event> history(UUID property, LocalDate month) {
		return jdbc.query("""
		    select month, revision, action, actor_id, actor_name_encrypted, acted_at, reason_encrypted
		    from monthly_settlement_events where property_id = ? and month = ? order by revision desc
		    """, (row, index) -> event(row), property, month);
	}

	public Optional<Event> findRequest(UUID property, UUID requestId) {
		return jdbc.query("""
		    select month, revision, action, actor_id, actor_name_encrypted, acted_at, reason_encrypted
		    from monthly_settlement_events where property_id = ? and request_id = ?
		    """, (row, index) -> event(row), property, requestId).stream().findFirst();
	}

	public String report(UUID property, LocalDate month, int revision) {
		return jdbc.queryForObject("""
		    select report_encrypted from monthly_settlement_events where property_id = ? and month = ? and revision = ?
		    """, String.class, property, month, revision);
	}

	/** 상태와 확정 자료를 하나의 이벤트로 저장해 이력이나 파일만 별도로 커밋되지 않게 합니다. */
	public void append(UUID property, UUID requestId, Event event, String reportEncrypted) {
		jdbc.update("""
		    insert into monthly_settlement_events (property_id, month, revision, action, actor_id, actor_name_encrypted,
		        acted_at, reason_encrypted, request_id, report_encrypted) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
		    """, property, event.month(), event.revision(), event.action().name(), event.actor(), event.actorNameEncrypted(),
		    event.actedAt(), event.reasonEncrypted(), requestId, reportEncrypted);
	}

	private Event event(ResultSet row) throws SQLException {
		return new Event(row.getObject("month", LocalDate.class), row.getInt("revision"), Action.valueOf(row.getString("action")),
		    row.getObject("actor_id", UUID.class), row.getString("actor_name_encrypted"),
		    row.getObject("acted_at", OffsetDateTime.class), row.getString("reason_encrypted"));
	}
}
