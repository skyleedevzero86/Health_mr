package com.sleekydz86.fhir.hl7v2;

import java.util.ArrayList;
import java.util.List;

public final class Hl7v2Writer {

    private static final String ENCODING = "^~\\&";
    private final List<String> lines = new ArrayList<>();

    public static String escape(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        for (char c : text.toCharArray()) {
            switch (c) {
                case '\\' -> out.append("\\E\\");
                case '|' -> out.append("\\F\\");
                case '^' -> out.append("\\S\\");
                case '&' -> out.append("\\T\\");
                case '~' -> out.append("\\R\\");
                default -> out.append(c < 0x20 || c == 0x7F ? ' ' : c);
            }
        }
        return out.toString();
    }

    public Hl7v2Writer msh(String[] fields) {
        StringBuilder line = new StringBuilder("MSH|").append(ENCODING);
        for (String field : fields) {
            line.append('|').append(field == null ? "" : field);
        }
        lines.add(line.toString());
        return this;
    }

    public Hl7v2Writer segment(String name, String... fields) {
        int last = fields.length;
        while (last > 0 && (fields[last - 1] == null || fields[last - 1].isEmpty())) {
            last--;
        }
        StringBuilder line = new StringBuilder(name);
        for (int i = 0; i < last; i++) {
            line.append('|').append(fields[i] == null ? "" : fields[i]);
        }
        lines.add(line.toString());
        return this;
    }

    public String build() {
        return String.join("\r", lines) + "\r";
    }
}
