package com.sleekydz86.emrclinical.prescription.dur.service;

import java.io.BufferedReader;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class DurCsvReader implements Closeable {

    private static final Charset KOREAN_LEGACY = Charset.forName("MS949");

    private final BufferedReader reader;
    private final List<String> header;
    private int damagedRows;

    private DurCsvReader(BufferedReader reader, List<String> header) {
        this.reader = reader;
        this.header = header;
    }

    public static DurCsvReader open(Path path) throws IOException {
        Charset charset = hasUtf8Bom(path) ? StandardCharsets.UTF_8 : KOREAN_LEGACY;
        BufferedReader reader = new BufferedReader(new InputStreamReader(Files.newInputStream(path), charset), 1 << 16);
        String headerLine = reader.readLine();
        if (headerLine == null) {
            reader.close();
            throw new IOException("빈 파일입니다.");
        }
        if (headerLine.startsWith("﻿")) {
            headerLine = headerLine.substring(1);
        }
        List<String> header = new ArrayList<>();
        for (String name : splitRecord(headerLine)) {
            header.add(name.trim());
        }
        return new DurCsvReader(reader, header);
    }

    public List<String> header() {
        return header;
    }

    public int damagedRows() {
        return damagedRows;
    }

    public Map<String, String> next() throws IOException {
        String line = reader.readLine();
        while (line != null && line.isEmpty()) {
            line = reader.readLine();
        }
        if (line == null) {
            return null;
        }
        while (!hasBalancedQuotes(line)) {
            String more = reader.readLine();
            if (more == null) {
                break;
            }
            line = line + "\n" + more;
        }
        List<String> fields = splitRecord(line);
        if (fields.size() != header.size() || line.indexOf('\uFFFD') >= 0 || !hasBalancedQuotes(line)) {
            damagedRows++;
        }
        Map<String, String> record = new HashMap<>();
        for (int i = 0; i < header.size(); i++) {
            record.put(header.get(i), i < fields.size() ? fields.get(i) : "");
        }
        return record;
    }

    @Override
    public void close() throws IOException {
        reader.close();
    }

    static List<String> splitRecord(String line) {
        List<String> fields = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inQuotes = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < line.length() && line.charAt(i + 1) == '"') {
                        current.append('"');
                        i++;
                    } else {
                        inQuotes = false;
                    }
                } else {
                    current.append(c);
                }
            } else if (c == '"') {
                inQuotes = true;
            } else if (c == ',') {
                fields.add(current.toString());
                current.setLength(0);
            } else {
                current.append(c);
            }
        }
        fields.add(current.toString());
        return fields;
    }

    private static boolean hasBalancedQuotes(String line) {
        int count = 0;
        for (int i = 0; i < line.length(); i++) {
            if (line.charAt(i) == '"') {
                count++;
            }
        }
        return count % 2 == 0;
    }

    private static boolean hasUtf8Bom(Path path) throws IOException {
        try (InputStream in = Files.newInputStream(path)) {
            byte[] head = in.readNBytes(3);
            return head.length == 3 && (head[0] & 0xFF) == 0xEF && (head[1] & 0xFF) == 0xBB && (head[2] & 0xFF) == 0xBF;
        }
    }
}
