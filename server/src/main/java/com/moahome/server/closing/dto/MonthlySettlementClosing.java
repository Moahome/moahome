package com.moahome.server.closing.dto;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

public record MonthlySettlementClosing(int revision, boolean closed, boolean locked, boolean canManage,
    boolean canClose, boolean canReopen, String latestClosedMonth, Integer reportRevision,
    List<Check> checks, List<Event> history) {

	public enum Action { CLOSE, REOPEN }

	public record Request(@NotNull UUID requestId, @NotNull Action action, @NotNull @PositiveOrZero Integer revision,
	    @Size(max = 500) String reason) { }

	public record Result(int revision, Action action) { }

	public record Event(int revision, Action action, String actorName, OffsetDateTime actedAt, String reason) { }

	public record Check(String code, int count, boolean blocking) { }
}
