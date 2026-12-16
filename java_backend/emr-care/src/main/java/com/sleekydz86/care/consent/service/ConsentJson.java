package com.sleekydz86.care.consent.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

final class ConsentJson {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private ConsentJson() {
    }

    static String write(Object value) {
        try {
            return MAPPER.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("동의서 내용을 저장 형식으로 바꾸지 못했습니다", e);
        }
    }

    static <T> T read(String json, TypeReference<T> type) {
        try {
            return MAPPER.readValue(json, type);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("저장된 동의서 내용을 읽지 못했습니다", e);
        }
    }

    static ObjectMapper mapper() {
        return MAPPER;
    }
}
