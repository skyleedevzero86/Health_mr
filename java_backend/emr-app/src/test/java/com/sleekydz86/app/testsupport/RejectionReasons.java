package com.sleekydz86.app.testsupport;

import org.junit.jupiter.api.extension.AfterAllCallback;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;

public class RejectionReasons implements BeforeAllCallback, BeforeEachCallback, AfterEachCallback, AfterAllCallback {

    private static final String DEFECT = "결함 ";
    private static final String MAYBE = "? ";
    private static final String UNCHECKED = "미확인 ";
    private final Map<String, Set<String>> approved = new LinkedHashMap<>();
    private final Map<String, Set<String>> observed = new TreeMap<>();
    private final Set<String> unchecked = new TreeSet<>();
    private final Set<String> ran = new TreeSet<>();
    private final Set<String> defects = new TreeSet<>();
    private final Set<String> sometimes = new TreeSet<>();
    private final Set<String> accepted = new TreeSet<>();

    @Override
    public void beforeAll(ExtensionContext context) throws IOException {
        approved.clear();
        observed.clear();
        ran.clear();
        accepted.clear();
        defects.clear();
        sometimes.clear();
        unchecked.clear();
        try (InputStream file = getClass().getResourceAsStream("/rejections/" + context.getRequiredTestClass().getSimpleName() + ".txt")) {
            if (file == null) {
                return;
            }
            String test = "";
            for (String line : new String(file.readAllBytes(), StandardCharsets.UTF_8).lines().toList()) {
                if (line.startsWith("[")) {
                    test = line.substring(1, line.indexOf(']'));
                } else if (line.startsWith(UNCHECKED)) {
                    unchecked.add(test);
                } else if (!line.isBlank() && !line.startsWith("#")) {
                    Set<String> target = line.startsWith(DEFECT) ? defects : line.startsWith(MAYBE) ? sometimes : null;
                    String reason = line.replaceFirst("^(" + DEFECT + "\\S+ |" + java.util.regex.Pattern.quote(MAYBE) + ")", "");
                    approved.computeIfAbsent(test, name -> new TreeSet<>()).add(reason);
                    if (target != null) {
                        target.add(test + "\t" + reason);
                    }
                }
            }
        }
    }

    @Override
    public void beforeEach(ExtensionContext context) {
        RejectionRecordingFilter.clear();
    }

    @Override
    public void afterEach(ExtensionContext context) throws InterruptedException {
        String test = context.getRequiredTestMethod().getName();
        ran.add(test);
        Set<String> seen = RejectionRecordingFilter.seen();
        accepted.addAll(RejectionRecordingFilter.accepted());
        if (!seen.isEmpty()) {
            String title = context.getRequiredTestMethod().isAnnotationPresent(org.junit.jupiter.api.DisplayName.class)
                    ? context.getRequiredTestMethod().getAnnotation(org.junit.jupiter.api.DisplayName.class).value() : test;
            observed.computeIfAbsent("[" + test + "] " + title, name -> new TreeSet<>()).addAll(seen);
        }
        if (unchecked.contains(test)) {
            return;
        }
        assertThat(seen).as("승인한 거절 사유에 없는 거절이 나왔습니다. 다른 까닭으로 막혔는지 확인해 주세요.")
                .isSubsetOf(approved.getOrDefault(test, Set.of()));
    }

    @Override
    public void afterAll(ExtensionContext context) throws IOException {
        Map<String, Set<String>> missing = new TreeMap<>();
        observed.forEach((test, reasons) -> {
            Set<String> rest = new TreeSet<>(approved.getOrDefault(test.substring(1, test.indexOf(']')), Set.of()));
            rest.removeAll(reasons);
            rest.removeIf(reason -> sometimes.contains(test.substring(1, test.indexOf(']')) + "\t" + reason));
            if (!rest.isEmpty()) {
                missing.put(test, rest);
            }
        });
        approved.keySet().stream().filter(ran::contains)
                .filter(test -> observed.keySet().stream().noneMatch(seen -> seen.startsWith("[" + test + "]")))
                .forEach(test -> {
                    Set<String> rest = new TreeSet<>(approved.get(test));
                    rest.removeIf(reason -> sometimes.contains(test + "\t" + reason));
                    if (!rest.isEmpty()) {
                        missing.put("[" + test + "]", rest);
                    }
                });
        StringBuilder out = new StringBuilder();
        observed.forEach((test, reasons) -> out.append(test).append('\n').append(String.join("\n", reasons)).append("\n\n"));
        Path folder = Files.createDirectories(Path.of("build", "rejections"));
        Files.writeString(folder.resolve(context.getRequiredTestClass().getSimpleName() + ".txt"), out.toString(), StandardCharsets.UTF_8);
        Map<String, Set<String>> unproven = new TreeMap<>();
        observed.forEach((test, reasons) -> reasons.stream().map(reason -> reason.split("\t")[0])
                .filter(address -> !accepted.contains(address))
                .forEach(address -> unproven.computeIfAbsent(address, key -> new TreeSet<>()).add(test)));
        Files.writeString(folder.resolve(context.getRequiredTestClass().getSimpleName() + "-정상요청없음.txt"),
                unproven.entrySet().stream().map(entry -> entry.getKey() + "\n  " + String.join("\n  ", entry.getValue())).collect(java.util.stream.Collectors.joining("\n")),
                StandardCharsets.UTF_8);
        if (!defects.isEmpty()) {
            Files.writeString(folder.resolve(context.getRequiredTestClass().getSimpleName() + "-미해결결함.txt"), String.join("\n", defects), StandardCharsets.UTF_8);
        }
        assertThat(missing).as("막혀야 할 요청이 승인한 까닭으로 막히지 않았습니다.").isEmpty();
    }
}
