package com.sleekydz86.app.testsupport;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.AsyncEvent;
import jakarta.servlet.AsyncListener;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.WriteListener;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletResponseWrapper;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerMapping;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentSkipListSet;
import java.util.concurrent.atomic.AtomicInteger;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RejectionRecordingFilter extends OncePerRequestFilter {

    private static final int REJECTED = 400;
    private static final int KEPT = 16_384;
    private static final Set<String> SEEN = new ConcurrentSkipListSet<>();
    private static final Set<String> ACCEPTED = new ConcurrentSkipListSet<>();
    private static final Set<String> EVER_ACCEPTED = new ConcurrentSkipListSet<>();
    private static final AtomicInteger OPEN = new AtomicInteger();
    private static final ObjectMapper JSON = new ObjectMapper();

    static void clear() {
        SEEN.clear();
        ACCEPTED.clear();
    }

    static Set<String> seen() throws InterruptedException {
        for (int i = 0; i < 200 && OPEN.get() > 0; i++) {
            Thread.sleep(10);
        }
        return new TreeSet<>(SEEN);
    }

    static Set<String> accepted() {
        return new TreeSet<>(ACCEPTED);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Copy copy = new Copy(response);
        OPEN.incrementAndGet();
        try {
            chain.doFilter(request, copy);
        } finally {
            if (request.isAsyncStarted()) {
                request.getAsyncContext().addListener(new OnEnd(() -> finish(request, copy)));
            } else {
                finish(request, copy);
            }
        }
    }

    private static void finish(HttpServletRequest request, Copy copy) {
        try {
            if (copy.getStatus() >= REJECTED) {
                SEEN.add(String.join("\t", request.getMethod() + " " + address(request), String.valueOf(copy.getStatus()), copy.reason()));
            } else {
                String address = request.getMethod() + " " + address(request);
                ACCEPTED.add(address);
                if (EVER_ACCEPTED.add(address)) {
                    keep(address);
                }
            }
        } finally {
            OPEN.decrementAndGet();
        }
    }

    private static synchronized void keep(String address) {
        try {
            Path folder = Files.createDirectories(Path.of("build", "rejections"));
            Files.writeString(folder.resolve("정상성공-전체.txt"), address + "\n", StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    private static String address(HttpServletRequest request) {
        Object pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        String path = pattern == null || pattern.toString().contains("**") ? request.getRequestURI() : pattern.toString();
        return hide(path.replaceAll("/\\d+(?=/|$)", "/{번호}"));
    }

    static String hide(String value) {
        return value.replaceAll("\\b[0-9a-f]{32,}\\b", "{긴 값}")
                .replaceAll("[\\w.+-]+@[\\w-]+(\\.[\\w-]+)+", "{이메일}")
                .replaceAll("\\d{6}-?[1-8]\\d{6}", "{주민번호}")
                .replaceAll("01\\d-?\\d{3,4}-?\\d{4}", "{전화번호}")
                .replaceAll("\\b[A-Z]{1,2}\\d{7,8}\\b", "{여권번호}")
                .replaceAll("\\d{2,3}[가-힣] ?\\d{4}(?!\\d)", "{차량번호}")
                .replaceAll("eyJ[\\w.-]+", "{토큰}")
                .replaceAll("(?<![\\w-])(?=[\\w-]*\\d)[\\w-]{20,}", "{긴 값}")
                .replaceAll("\\d{5,}", "{번호}");
    }

    private static final class Copy extends HttpServletResponseWrapper {
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        private final StringBuilder text = new StringBuilder();
        private ServletOutputStream stream;
        private PrintWriter writer;
        private String sent;

        private Copy(HttpServletResponse response) {
            super(response);
        }

        private String reason() {
            if (sent != null) {
                return "본문 없음\t" + oneLine(sent);
            }
            String body = text.isEmpty() ? bytes.toString(StandardCharsets.UTF_8) : text.toString();
            try {
                JsonNode json = JSON.readTree(body);
                if (json != null && "OperationOutcome".equals(json.path("resourceType").asText())) {
                    return "FHIR\t" + oneLine(json.path("issue").path(0).path("code").asText("코드 없음"));
                }
                if (json == null || !json.hasNonNull("errorCode") && !json.hasNonNull("message") && !json.hasNonNull("error")) {
                    return "코드 없음\t" + (body.isBlank() ? "빈 본문" : "알 수 없는 본문");
                }
                Set<String> fields = new TreeSet<>();
                json.path("details").fieldNames().forEachRemaining(fields::add);
                return json.path("errorCode").asText("코드 없음") + "\t" + oneLine(json.path(json.hasNonNull("errorCode") || !json.hasNonNull("error") ? "message" : "error").asText(""))
                        + (fields.isEmpty() ? "" : " " + fields);
            } catch (IOException notJson) {
                return "코드 없음\t알 수 없는 본문";
            }
        }

        private static String oneLine(String value) {
            String line = hide(value.replaceAll("\\s+", " ").strip().replaceAll("(?<=(ID|Id|No|번호|사번): ?)\\d+", "{번호}"));
            return line.length() > 200 ? line.substring(0, 200) : line;
        }

        @Override
        public void sendError(int status, String message) throws IOException {
            sent = message;
            super.sendError(status, message);
        }

        @Override
        public void sendError(int status) throws IOException {
            sent = "사유 없음";
            super.sendError(status);
        }

        @Override
        public ServletOutputStream getOutputStream() throws IOException {
            if (stream == null) {
                ServletOutputStream target = super.getOutputStream();
                stream = new ServletOutputStream() {
                    @Override
                    public boolean isReady() {
                        return target.isReady();
                    }

                    @Override
                    public void setWriteListener(WriteListener listener) {
                        target.setWriteListener(listener);
                    }

                    @Override
                    public void write(int value) throws IOException {
                        target.write(value);
                        if (getStatus() >= REJECTED && bytes.size() < KEPT) {
                            bytes.write(value);
                        }
                    }

                    @Override
                    public void write(byte[] values, int from, int length) throws IOException {
                        target.write(values, from, length);
                        if (getStatus() >= REJECTED && bytes.size() < KEPT) {
                            bytes.write(values, from, length);
                        }
                    }

                    @Override
                    public void flush() throws IOException {
                        target.flush();
                    }

                    @Override
                    public void close() throws IOException {
                        target.close();
                    }
                };
            }
            return stream;
        }

        @Override
        public PrintWriter getWriter() throws IOException {
            if (writer == null) {
                PrintWriter target = super.getWriter();
                writer = new PrintWriter(new Writer() {
                    @Override
                    public void write(char[] values, int from, int length) {
                        target.write(values, from, length);
                        if (getStatus() >= REJECTED && text.length() < KEPT) {
                            text.append(values, from, length);
                        }
                    }

                    @Override
                    public void flush() {
                        target.flush();
                    }

                    @Override
                    public void close() {
                        target.close();
                    }
                });
            }
            return writer;
        }
    }

    private record OnEnd(Runnable task) implements AsyncListener {
        @Override
        public void onComplete(AsyncEvent event) {
            task.run();
        }

        @Override
        public void onTimeout(AsyncEvent event) {
        }

        @Override
        public void onError(AsyncEvent event) {
        }

        @Override
        public void onStartAsync(AsyncEvent event) {
        }
    }
}
