package com.sleekydz86.fhir.hl7v2;

import java.util.ArrayList;
import java.util.List;

public final class Hl7v2Message {

    public static final int MAX_CHARS = 1_000_000;
    public static final int MAX_SEGMENTS = 5_000;
    private static final java.util.regex.Pattern SEGMENT_NAME = java.util.regex.Pattern.compile("[A-Z][A-Z0-9]{2}");

    private final char fieldSeparator;
    private final char componentSeparator;
    private final char repetitionSeparator;
    private final char escapeChar;
    private final char subcomponentSeparator;
    private final List<Hl7v2Segment> segments;

    Hl7v2Message(String encodingChars, char fieldSeparator, List<Hl7v2Segment> segments) {
        this.fieldSeparator = fieldSeparator;
        this.componentSeparator = encodingChars.charAt(0);
        this.repetitionSeparator = encodingChars.charAt(1);
        this.escapeChar = encodingChars.charAt(2);
        this.subcomponentSeparator = encodingChars.charAt(3);
        this.segments = List.copyOf(segments);
    }

    public static Hl7v2Message parse(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new Hl7v2Exception(Hl7v2Exception.Kind.MALFORMED, "메시지가 비어 있습니다.");
        }
        if (raw.length() > MAX_CHARS) {
            throw new Hl7v2Exception(Hl7v2Exception.Kind.MALFORMED, "메시지가 너무 큽니다.");
        }
        String text = stripFraming(raw);
        String[] lines = text.split("\r\n|\r|\n", -1);
        List<String> nonEmpty = new ArrayList<>();
        for (String line : lines) {
            if (!line.isEmpty()) {
                nonEmpty.add(line);
            }
        }
        if (nonEmpty.isEmpty() || nonEmpty.size() > MAX_SEGMENTS) {
            throw new Hl7v2Exception(Hl7v2Exception.Kind.MALFORMED, "세그먼트 수가 올바르지 않습니다.");
        }
        String msh = nonEmpty.get(0);
        if (msh.length() < 9 || !msh.startsWith("MSH")) {
            throw new Hl7v2Exception(Hl7v2Exception.Kind.MALFORMED, "첫 세그먼트는 MSH여야 합니다.");
        }
        char sep = msh.charAt(3);
        if (Character.isLetterOrDigit(sep) || Character.isWhitespace(sep)) {
            throw new Hl7v2Exception(Hl7v2Exception.Kind.MALFORMED, "필드 구분 문자가 올바르지 않습니다.");
        }
        int encEnd = msh.indexOf(sep, 4);
        String encoding = encEnd < 0 ? msh.substring(4) : msh.substring(4, encEnd);
        if (encoding.length() < 4 || encoding.length() > 5) {
            throw new Hl7v2Exception(Hl7v2Exception.Kind.MALFORMED, "인코딩 문자는 4자여야 합니다.");
        }
        if (encoding.chars().distinct().count() != encoding.length() || encoding.indexOf(sep) >= 0) {
            throw new Hl7v2Exception(Hl7v2Exception.Kind.MALFORMED, "구분 문자가 서로 겹칩니다.");
        }
        List<Hl7v2Segment> parsed = new ArrayList<>();
        for (String line : nonEmpty) {
            parsed.add(parseSegment(line, sep, encoding));
        }
        return new Hl7v2Message(encoding, sep, parsed);
    }

    private static String stripFraming(String raw) {
        String text = raw;
        if (text.startsWith("\uFEFF")) {
            text = text.substring(1);
        }
        if (text.startsWith("\u000B")) {
            text = text.substring(1);
        }
        int end = text.indexOf('\u001C');
        if (end >= 0) {
            text = text.substring(0, end);
        }
        return text;
    }

    private static Hl7v2Segment parseSegment(String line, char sep, String encoding) {
        if (line.length() < 3) {
            throw new Hl7v2Exception(Hl7v2Exception.Kind.MALFORMED, "세그먼트 이름이 올바르지 않습니다.");
        }
        String name = line.substring(0, 3);
        if (!SEGMENT_NAME.matcher(name).matches()) {
            throw new Hl7v2Exception(Hl7v2Exception.Kind.MALFORMED, "세그먼트 이름이 올바르지 않습니다.");
        }
        if (line.length() > 3 && line.charAt(3) != sep) {
            throw new Hl7v2Exception(Hl7v2Exception.Kind.MALFORMED, "세그먼트 이름 뒤에 필드 구분 문자가 없습니다.");
        }
        List<String> fields = new ArrayList<>();
        if ("MSH".equals(name)) {
            if (line.length() < 4 + encoding.length() || !line.startsWith(encoding, 4)) {
                throw new Hl7v2Exception(Hl7v2Exception.Kind.MALFORMED, "MSH 세그먼트가 올바르지 않습니다.");
            }
            fields.add(String.valueOf(sep));
            fields.add(encoding);
            String rest = line.substring(4 + encoding.length());
            if (!rest.isEmpty()) {
                String[] parts = rest.substring(1).split(java.util.regex.Pattern.quote(String.valueOf(sep)), -1);
                fields.addAll(List.of(parts));
            }
        } else if (line.length() > 4) {
            String[] parts = line.substring(4).split(java.util.regex.Pattern.quote(String.valueOf(sep)), -1);
            fields.addAll(List.of(parts));
        }
        return new Hl7v2Segment(name, fields);
    }

    public Hl7v2Segment segment(String name) {
        for (Hl7v2Segment segment : segments) {
            if (segment.name().equals(name)) {
                return segment;
            }
        }
        return null;
    }

    public List<Hl7v2Segment> segments() {
        return segments;
    }

    public char fieldSeparator() {
        return fieldSeparator;
    }

    public String component(String field, int number) {
        String first = repetition(field, 1);
        String[] parts = first.split(java.util.regex.Pattern.quote(String.valueOf(componentSeparator)), -1);
        if (number < 1 || number > parts.length) {
            return "";
        }
        return parts[number - 1];
    }

    public String repetition(String field, int number) {
        List<String> parts = repetitions(field);
        if (number < 1 || number > parts.size()) {
            return "";
        }
        return parts.get(number - 1);
    }

    public List<String> repetitions(String field) {
        return List.of(field.split(java.util.regex.Pattern.quote(String.valueOf(repetitionSeparator)), -1));
    }

    public String namespace(String raw) {
        int end = raw.indexOf(subcomponentSeparator);
        return end < 0 ? raw : raw.substring(0, end);
    }

    public boolean plain(String raw) {
        return raw.indexOf(escapeChar) < 0 && raw.indexOf(subcomponentSeparator) < 0;
    }

    public String text(String raw) {
        StringBuilder out = new StringBuilder();
        int i = 0;
        while (i < raw.length()) {
            char c = raw.charAt(i);
            if (c != escapeChar) {
                out.append(c);
                i++;
                continue;
            }
            int end = raw.indexOf(escapeChar, i + 1);
            if (end < 0) {
                throw new Hl7v2Exception(Hl7v2Exception.Kind.MALFORMED, "닫히지 않은 이스케이프가 있습니다.");
            }
            String token = raw.substring(i + 1, end);
            switch (token) {
                case "F" -> out.append(fieldSeparator);
                case "S" -> out.append(componentSeparator);
                case "T" -> out.append(subcomponentSeparator);
                case "R" -> out.append(repetitionSeparator);
                case "E" -> out.append(escapeChar);
                default -> {
                }
            }
            i = end + 1;
        }
        return out.toString();
    }
}
