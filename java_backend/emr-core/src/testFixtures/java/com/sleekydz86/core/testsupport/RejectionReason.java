package com.sleekydz86.core.testsupport;

import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class RejectionReason {

    private static final String TEXT = "\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"";
    private static final Pattern DETAILS = Pattern.compile("\"details\"\\s*:\\s*\\{([^}]*)}");
    private static final Pattern FIELD = Pattern.compile("\"([\\w.\\[\\]]+)\"" + TEXT);

    private RejectionReason() {
    }

    public static String of(String body, String sentError) {
        if (sentError != null) {
            return "본문 없음 " + sentError;
        }
        String code = value("errorCode", body);
        if (code == null) {
            String error = value("error", body);
            return "코드 없음 " + (error == null ? value("message", body) : error);
        }
        return code + " " + value("message", body) + fields(body);
    }

    private static String value(String name, String body) {
        Matcher matcher = Pattern.compile("\"" + name + "\"" + TEXT).matcher(body == null ? "" : body);
        return matcher.find() ? matcher.group(1) : null;
    }

    private static String fields(String body) {
        Matcher details = DETAILS.matcher(body);
        if (!details.find()) {
            return "";
        }
        Set<String> names = new TreeSet<>();
        Matcher field = FIELD.matcher(details.group(1));
        while (field.find()) {
            names.add(field.group(1));
        }
        return names.isEmpty() ? "" : " " + names;
    }
}
