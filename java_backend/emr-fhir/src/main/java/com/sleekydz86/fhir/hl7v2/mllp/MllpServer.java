package com.sleekydz86.fhir.hl7v2.mllp;

import com.sleekydz86.fhir.hl7v2.Hl7v2Ack;
import com.sleekydz86.fhir.hl7v2.Hl7v2Exception;

import lombok.extern.slf4j.Slf4j;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.time.LocalDateTime;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

@Slf4j
public final class MllpServer implements AutoCloseable {

    private static final int MAX_FRAME_LIMIT = 10_000_000;

    private final Function<String, String> handler;
    private final int maxFrameBytes;
    private final int readTimeoutMillis;
    private final long maxLifetimeMillis;
    private final Semaphore connectionSlots;
    private final ServerSocket serverSocket;
    private final ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor();
    private final ScheduledExecutorService watchdog = newWatchdog();
    private final Set<Socket> open = ConcurrentHashMap.newKeySet();
    private volatile boolean closed;

    public MllpServer(int port, Function<String, String> handler, int maxFrameBytes, int readTimeoutMillis,
                      int maxConnections, long maxLifetimeMillis) throws IOException {
        if (handler == null || maxFrameBytes < 1 || maxFrameBytes > MAX_FRAME_LIMIT || readTimeoutMillis < 1
                || maxConnections < 1 || maxLifetimeMillis < 1) {
            throw new IllegalArgumentException("MLLP 서버 설정 값이 올바르지 않습니다.");
        }
        this.handler = handler;
        this.maxFrameBytes = maxFrameBytes;
        this.readTimeoutMillis = readTimeoutMillis;
        this.maxLifetimeMillis = maxLifetimeMillis;
        this.connectionSlots = new Semaphore(maxConnections);
        this.serverSocket = new ServerSocket(port, 50, InetAddress.getLoopbackAddress());
        Thread.ofPlatform().name("mllp-accept").daemon(true).start(this::acceptLoop);
        log.info("MLLP 수신을 시작했습니다. 포트={}", serverSocket.getLocalPort());
    }

    private static ScheduledExecutorService newWatchdog() {
        ScheduledThreadPoolExecutor executor = new ScheduledThreadPoolExecutor(1,
                Thread.ofPlatform().name("mllp-watchdog").daemon(true).factory());
        executor.setRemoveOnCancelPolicy(true);
        return executor;
    }

    public int port() {
        return serverSocket.getLocalPort();
    }

    private void acceptLoop() {
        while (!closed) {
            Socket socket;
            try {
                socket = serverSocket.accept();
            } catch (IOException e) {
                if (closed || serverSocket.isClosed()) {
                    return;
                }
                log.warn("MLLP 접속 수락 실패 {}", e.getClass().getSimpleName());
                pause();
                continue;
            }
            if (!connectionSlots.tryAcquire()) {
                log.warn("MLLP 접속이 최대 수에 닿아 새 접속을 닫았습니다");
                closeQuietly(socket);
                continue;
            }
            admit(socket);
        }
    }

    private void admit(Socket socket) {
        open.add(socket);
        if (closed) {
            open.remove(socket);
            closeQuietly(socket);
            connectionSlots.release();
            return;
        }
        ScheduledFuture<?> deadline = null;
        try {
            deadline = watchdog.schedule(() -> closeQuietly(socket), maxLifetimeMillis, TimeUnit.MILLISECONDS);
            ScheduledFuture<?> scheduled = deadline;
            workers.submit(() -> {
                try {
                    serve(socket);
                } finally {
                    scheduled.cancel(false);
                    open.remove(socket);
                    closeQuietly(socket);
                    connectionSlots.release();
                }
            });
        } catch (RuntimeException e) {
            if (deadline != null) {
                deadline.cancel(false);
            }
            open.remove(socket);
            closeQuietly(socket);
            connectionSlots.release();
            if (!(e instanceof RejectedExecutionException)) {
                log.warn("MLLP 연결 등록 실패 {}", e.getClass().getSimpleName());
            }
        }
    }

    private static void pause() {
        try {
            Thread.sleep(100);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void serve(Socket socket) {
        try {
            socket.setSoTimeout(readTimeoutMillis);
            InputStream in = new BufferedInputStream(socket.getInputStream(), 4096);
            OutputStream out = socket.getOutputStream();
            while (!closed) {
                String message = MllpFraming.read(in, maxFrameBytes);
                if (message == null) {
                    return;
                }
                MllpFraming.write(out, respond(message));
            }
        } catch (MllpProtocolException e) {
            log.warn("MLLP 규격 위반으로 연결을 닫음 {}", e.getMessage());
        } catch (IOException e) {
            log.debug("MLLP 연결 종료 {}", e.getClass().getSimpleName());
        }
    }

    private String respond(String message) {
        String reply = null;
        try {
            reply = handler.apply(message);
        } catch (RuntimeException e) {
            log.warn("MLLP 처리기 예외 {}", e.getClass().getSimpleName());
        }
        if (reply == null) {
            Hl7v2Exception failure = new Hl7v2Exception(Hl7v2Exception.Kind.MALFORMED, "처리 중 오류",
                    java.util.List.of(new com.sleekydz86.fhir.hl7v2.Hl7v2Error("PROCESSING_ERROR", "", 0, "처리 중 오류")),
                    controlIdOf(message));
            return Hl7v2Ack.forFailure(failure, "HMR" + UUID.randomUUID().toString().replace("-", "")
                    .substring(0, 16).toUpperCase(), LocalDateTime.now());
        }
        return reply;
    }

    private static String controlIdOf(String message) {
        String text = message.startsWith("\u000B") ? message.substring(1) : message;
        int end = text.indexOf('\r');
        String first = end >= 0 ? text.substring(0, end) : text;
        String[] fields = first.split("\\|", -1);
        if (fields.length <= 9 || !fields[0].equals("MSH") || fields[9].length() > 20) {
            return null;
        }
        return fields[9];
    }

    private static void closeQuietly(Socket socket) {
        try {
            socket.close();
        } catch (IOException ignored) {
            return;
        }
    }

    @Override
    public void close() {
        closed = true;
        try {
            serverSocket.close();
        } catch (IOException ignored) {
            return;
        } finally {
            open.forEach(MllpServer::closeQuietly);
            watchdog.shutdownNow();
            workers.shutdown();
            try {
                workers.awaitTermination(2, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
