package com.sleekydz86.finance.timeline;

import java.util.List;
import java.util.Set;

public record TimelinePage(List<TimelineEvent> items, long total, int page, int size,
                           Set<TimelineType> allowedTypes, boolean truncated) {
}
