package com.sleekydz86.finance.qualification.standin;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import lombok.extern.slf4j.Slf4j;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
public class QualificationStandInServer implements AutoCloseable {

    private static final int MAX_BODY_BYTES = 1_000;
    private static final Pattern RRN = Pattern.compile("\"patientRrn\"\\s*:\\s*\"\\d{6}-?\\d{6}(\\d)\"");
    private static final String NONE = "{\"eligible\":false}";

    private final int port;
    private HttpServer server;
    private ExecutorService workers;

    public QualificationStandInServer(String baseUrl) {
        URI address = URI.create(baseUrl.trim());
        if (!"http".equals(address.getScheme()) || !"127.0.0.1".equals(address.getHost()) || address.getPort() < 1024
                || !address.getRawPath().isEmpty() || address.getRawQuery() != null) {
            throw new IllegalStateException("자격 조회 대역은 qualification.mock-api-url 이 http://127.0.0.1:포트 일 때만 켤 수 있습니다.");
        }
        this.port = address.getPort();
    }

    public synchronized void start() {
        if (server != null) {
            return;
        }
        try {
            HttpServer opened = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), port), 0);
            workers = Executors.newVirtualThreadPerTaskExecutor();
            opened.setExecutor(workers);
            opened.createContext("/", this::answer);
            opened.start();
            server = opened;
        } catch (IOException e) {
            throw new IllegalStateException("자격 조회 대역을 켜지 못했습니다. 포트를 확인해 주세요.", e);
        }
        log.warn("자격 조회 대역을 켰습니다. 실제 공단의 답이 아니므로 실제 진료와 수납에 쓰면 안 됩니다. 포트={}", port);
    }

    public synchronized void stop() {
        if (server == null) {
            return;
        }
        server.stop(0);
        workers.shutdownNow();
        server = null;
        log.info("자격 조회 대역을 껐습니다");
    }

    @Override
    public void close() {
        stop();
    }

    private void answer(HttpExchange exchange) throws IOException {
        try (exchange) {
            String body = new String(exchange.getRequestBody().readNBytes(MAX_BODY_BYTES), StandardCharsets.UTF_8);
            Matcher found = RRN.matcher(body);
            if (!"POST".equals(exchange.getRequestMethod()) || !found.find()) {
                exchange.sendResponseHeaders(400, -1);
                return;
            }
            String reply = replyFor(exchange.getRequestURI().getPath(), found.group(1).charAt(0) - '0');
            if (reply == null) {
                exchange.sendResponseHeaders(404, -1);
                return;
            }
            byte[] bytes = reply.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
        }
    }

    static String replyFor(String path, int lastDigit) {
        return switch (path) {
            case "/health" -> lastDigit <= 5 ? "{\"eligible\":true,\"type\":\"일반\"}" : NONE;
            case "/medical-assistance" -> switch (lastDigit) {
                case 6 -> "{\"eligible\":true,\"type\":\"1종\"}";
                case 7 -> "{\"eligible\":true,\"type\":\"2종\"}";
                default -> NONE;
            };
            case "/basic-livelihood" -> lastDigit == 8 ? "{\"eligible\":true,\"type\":\"생계급여\"}" : NONE;
            default -> null;
        };
    }
}
