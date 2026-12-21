package com.sleekydz86.finance.parking;

import com.sleekydz86.core.common.exception.custom.ValidationException;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class VehicleNumber {

    private static final String REGIONS = "서울|부산|대구|인천|광주|대전|울산|세종|경기|강원|충북|충남|전북|전남|경북|경남|제주";
    private static final String LETTERS = "가나다라마거너더러머버서어저고노도로모보소오조구누두루무부수우주아바사자배하허호";
    private static final Pattern PATTERN = Pattern.compile(
            "^(?:(?:" + REGIONS + ")\\d{2}|\\d{2,3})[" + LETTERS + "]\\d{4}$");
    private static final Pattern SEPARATORS = Pattern.compile("[\\s\\-]");
    private static final String INVALID = "차량번호 형식이 올바르지 않습니다.";

    private VehicleNumber() {
    }

    public static String normalize(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new ValidationException(INVALID);
        }
        String normalized = SEPARATORS.matcher(raw).replaceAll("");
        Matcher matcher = PATTERN.matcher(normalized);
        if (!matcher.matches()) {
            throw new ValidationException(INVALID);
        }
        return normalized;
    }

    public static String mask(String normalized) {
        int length = normalized.length();
        return normalized.substring(0, length - 4) + "**" + normalized.substring(length - 2);
    }
}
