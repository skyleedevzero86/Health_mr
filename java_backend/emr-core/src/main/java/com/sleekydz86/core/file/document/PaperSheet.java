package com.sleekydz86.core.file.document;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

public record PaperSheet(String title, String number, Style style, List<Block> blocks, Signer signer) {

    public static final String IMAGE_SIGNATURE_NOTE = "이 서명은 그림으로 넣은 것이며 인증서로 만든 전자서명이 아닙니다.";
    public static final String COPY_NOTE = "편집할 수 있는 사본입니다. 서명은 없으며 발급 원본은 병원이 보관한 PDF 입니다.";

    public enum Style { PRESCRIPTION, OPINION, STATEMENT, RECEIPT }

    public enum Kind { LABEL, VALUE, PLAIN, SIGNATURE, ISSUED }

    public sealed interface Block permits Grid, Table, Section {
    }

    public record Cell(Kind kind, String text, int columns, int rows, DocumentColumn.Align align) {
        public Cell {
            text = orEmpty(text);
        }

        public static Cell label(String text) {
            return new Cell(Kind.LABEL, text, 1, 1, DocumentColumn.Align.CENTER);
        }

        public static Cell value(String text) {
            return new Cell(Kind.VALUE, orEmpty(text).replaceAll("\\R+", " "), 1, 1, DocumentColumn.Align.LEFT);
        }

        public static Cell plain(String text, DocumentColumn.Align align) {
            return new Cell(Kind.PLAIN, text, 1, 1, align);
        }

        public static Cell signature(String name) {
            return new Cell(Kind.SIGNATURE, name, 1, 1, DocumentColumn.Align.LEFT);
        }

        public static Cell issued(DocumentColumn.Align align) {
            return new Cell(Kind.ISSUED, "", 1, 1, align);
        }

        public Cell across(int count) {
            return new Cell(kind, text, count, rows, align);
        }

        public Cell down(int count) {
            return new Cell(kind, text, columns, count, align);
        }
    }

    public record Grid(List<Integer> widths, List<List<Cell>> rows) implements Block {
        public Grid {
            widths = List.copyOf(widths);
            rows = rows.stream().map(List::copyOf).toList();
        }

        public static Grid line(Cell cell) {
            return new Grid(List.of(1), List.of(List.of(cell)));
        }
    }

    public record Table(List<DocumentColumn> columns, List<List<String>> rows, int leastRows) implements Block {
        public Table {
            columns = List.copyOf(columns);
            rows = rows.stream().map(row -> row.stream().map(PaperSheet::orEmpty).toList()).toList();
            int size = columns.size();
            if (rows.stream().anyMatch(row -> row.size() != size)) {
                throw new IllegalArgumentException("머리글과 칸의 수가 다릅니다.");
            }
        }
    }

    public record Section(String label, String value, boolean beside, int leastHeight) implements Block {
        public Section {
            value = orEmpty(value);
        }
    }

    public record Signer(String name, String license, String institution, String address, String tel) {
        public Signer {
            name = orEmpty(name);
            license = orEmpty(license);
            institution = orEmpty(institution);
            address = orEmpty(address);
            tel = orEmpty(tel);
        }
    }

    public PaperSheet {
        blocks = List.copyOf(blocks);
    }

    public String contentSha256() {
        List<String> values = new ArrayList<>(List.of(title, number, style.name()));
        for (Block block : blocks) {
            switch (block) {
                case Grid grid -> {
                    values.add("grid" + grid.rows().size());
                    grid.rows().forEach(row -> row.forEach(cell -> values.addAll(List.of(cell.kind().name(), cell.text()))));
                }
                case Table table -> {
                    values.add("table" + table.rows().size());
                    table.columns().forEach(column -> values.add(column.title()));
                    table.rows().forEach(values::addAll);
                }
                case Section section -> values.addAll(List.of("section", section.label(), section.value()));
            }
        }
        values.addAll(List.of(signer.name(), signer.license(), signer.institution(), signer.address(), signer.tel()));
        String joined = values.stream().map(value -> value.length() + ":" + value).collect(Collectors.joining());
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(joined.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public DocumentReport editableCopy(String issued) {
        List<List<DocumentCell>> lines = new ArrayList<>();
        addLine(lines, "안내", COPY_NOTE);
        addLine(lines, "문서 번호", number);
        for (Block block : blocks) {
            switch (block) {
                case Grid grid -> grid.rows().forEach(row -> addRow(lines, row, issued));
                case Table table -> table.rows().forEach(row -> addLine(lines, table.columns().get(0).title(),
                        row.get(0) + " / " + IntStream.range(1, row.size())
                                .mapToObj(i -> table.columns().get(i).title().replace('\n', ' ') + " " + row.get(i))
                                .collect(Collectors.joining(" / "))));
                case Section section -> section.value().lines().forEach(line -> addLine(lines, section.label(), line));
            }
        }
        return new DocumentReport(title + " 사본", COPY_NOTE, true, false, List.of(new DocumentTable(title + " 사본",
                COPY_NOTE, null, List.of(DocumentColumn.center("항목", 25), DocumentColumn.left("내용", 75)),
                lines, null, null)));
    }

    private static void addRow(List<List<DocumentCell>> lines, List<Cell> row, String issued) {
        String label = "";
        for (Cell cell : row) {
            if (cell.kind() == Kind.LABEL) {
                label = (label + " " + cell.text().replace('\n', ' ')).strip();
                continue;
            }
            addLine(lines, cell.kind() == Kind.ISSUED ? "발급" : label, cell.kind() == Kind.ISSUED ? issued : cell.text());
            label = "";
        }
    }

    private static void addLine(List<List<DocumentCell>> lines, String label, String value) {
        lines.add(List.of(DocumentCell.text(label.replace('\n', ' ')), DocumentCell.text(value)));
    }

    private static String orEmpty(String value) {
        return value == null ? "" : value;
    }
}
