package com.sleekydz86.domain.notification.service;

public record UnhandledNotice(String inttCd, String title, String refType, String refId, String dedupeKey) {
}
