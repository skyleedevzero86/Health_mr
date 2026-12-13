package com.sleekydz86.care.document.service;

public record DocumentContent(byte[] content, String contentType, int versionNo) {
}
