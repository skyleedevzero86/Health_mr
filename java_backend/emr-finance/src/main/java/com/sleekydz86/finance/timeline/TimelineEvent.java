package com.sleekydz86.finance.timeline;

import java.time.LocalDateTime;

public record TimelineEvent(TimelineType type, String typeLabel, LocalDateTime occurredAt, String title, String status, String refId) {
}
