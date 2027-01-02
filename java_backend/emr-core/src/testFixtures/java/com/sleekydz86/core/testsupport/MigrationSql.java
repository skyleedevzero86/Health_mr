package com.sleekydz86.core.testsupport;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

public final class MigrationSql {

    private static final Path NEW_DATABASE = Path.of("..", "emr-app", "src", "main", "resources", "db", "migration", "mysql");
    private static final Path UPGRADE = Path.of("..", "db", "upgrade", "mysql");
    private static final Path ROLLBACK = Path.of("..", "db", "rollback", "mysql");
    private static final Pattern SECTION = Pattern.compile("(?m)^-- ---\\R-- ([a-z0-9_]+): ");

    private MigrationSql() {
    }

    public static List<Path> newDatabase() {
        return files(NEW_DATABASE);
    }

    public static List<Path> upgradeFiles() {
        return files(UPGRADE);
    }

    public static List<Path> rollbackFiles() {
        return files(ROLLBACK);
    }

    public static Path upgrade(String section) {
        try {
            Path file = Files.createTempFile(section, ".sql");
            file.toFile().deleteOnExit();
            return Files.writeString(file, only(upgradeFiles(), section));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static String createTable(String table) {
        return only(List.of(NEW_DATABASE.resolve("ms2__create.sql")), table);
    }

    public static String tableIndexes(String table) {
        return only(List.of(NEW_DATABASE.resolve("ms3__column.sql")), table);
    }

    private static String only(List<Path> files, String section) {
        List<String> found = new ArrayList<>();
        for (Path file : files) {
            String text = read(file);
            Matcher matcher = SECTION.matcher(text);
            int start = -1;
            while (matcher.find()) {
                if (start >= 0) {
                    found.add(text.substring(start, matcher.start()));
                }
                start = matcher.group(1).equals(section) ? matcher.start() : -1;
            }
            if (start >= 0) {
                found.add(text.substring(start));
            }
        }
        if (found.size() != 1) {
            throw new IllegalArgumentException("SQL 절 " + section + " 은 하나여야 하는데 " + found.size() + "개를 찾음");
        }
        return found.get(0);
    }

    private static List<Path> files(Path directory) {
        try (Stream<Path> paths = Files.list(directory)) {
            return paths.filter(path -> path.toString().endsWith(".sql")).sorted(Comparator.comparingInt(MigrationSql::number)).toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static int number(Path file) {
        String name = file.getFileName().toString();
        return Integer.parseInt(name.substring(0, name.indexOf("__")).replaceAll("\\D", ""));
    }

    private static String read(Path file) {
        try {
            return Files.readString(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
