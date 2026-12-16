package com.sleekydz86.fhir.hl7v2.mllp;

import com.sleekydz86.domain.patient.service.PatientService;
import com.sleekydz86.fhir.hl7v2.Hl7v2AdtService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class MllpSocketTest {

    private static final int MAX_FRAME = 2000;
    private static final String MESSAGE = "MSH|^~\\&|A|F|R|F|20261216163005||ADT^A04|C1|P|2.5.1\rPID|1||1^^^X||홍길동|||M\r";

    private final Hl7v2AdtService adtService = new Hl7v2AdtService(mock(PatientService.class));
    private MllpServer server;

    @BeforeEach
    void setUp() throws IOException {
        server = new MllpServer(0, adtService::validate, MAX_FRAME, 600, 20, 30_000);
    }

    @AfterEach
    void tearDown() {
        server.close();
    }

    private MllpClient client() {
        return new MllpClient("127.0.0.1", server.port(), 3000, MAX_FRAME * 5);
    }

    private Socket rawSocket() throws IOException {
        Socket socket = new Socket("127.0.0.1", server.port());
        socket.setSoTimeout(3000);
        return socket;
    }

    @Test
    @DisplayName("정상 메시지를 보내면 AA 응답을 받는다")
    void roundTrip() throws Exception {
        // given when
        String ack = client().send(MESSAGE);

        // then
        assertThat(ack).contains("MSA|AA|C1");
    }

    @Test
    @DisplayName("한 연결에서 메시지를 여러 번 보내면 순서대로 응답한다")
    void multipleMessagesOnOneConnection() throws Exception {
        // given
        try (Socket socket = rawSocket()) {
            OutputStream out = socket.getOutputStream();
            InputStream in = socket.getInputStream();

            // when
            MllpFraming.write(out, MESSAGE.replace("|C1|", "|C1|"));
            String first = MllpFraming.read(in, 5000);
            MllpFraming.write(out, MESSAGE.replace("|C1|", "|C2|"));
            String second = MllpFraming.read(in, 5000);

            // then
            assertThat(first).contains("MSA|AA|C1");
            assertThat(second).contains("MSA|AA|C2");
        }
    }

    @Test
    @DisplayName("한 바이트씩 천천히 보내도 메시지를 이어 읽어 응답한다")
    void partialReadsAreReassembled() throws Exception {
        // given
        byte[] framed = frameOf(MESSAGE);
        try (Socket socket = rawSocket()) {
            socket.setTcpNoDelay(true);
            OutputStream out = socket.getOutputStream();

            // when
            for (int i = 0; i < framed.length; i++) {
                out.write(framed[i]);
                out.flush();
                if (i % 7 == 0) {
                    Thread.sleep(2);
                }
            }
            String ack = MllpFraming.read(socket.getInputStream(), 5000);

            // then
            assertThat(ack).contains("MSA|AA|C1");
        }
    }

    @Test
    @DisplayName("메시지 도중에 연결을 끊어도 서버는 살아 있고 다음 접속이 처리된다")
    void disconnectMidFrameDoesNotKillServer() throws Exception {
        // given
        try (Socket socket = rawSocket()) {
            socket.getOutputStream().write(new byte[]{0x0B, 'M', 'S', 'H'});
            socket.getOutputStream().flush();
        }

        // when
        String ack = client().send(MESSAGE);

        // then
        assertThat(ack).contains("MSA|AA|C1");
    }

    @Test
    @DisplayName("시작 바이트가 없는 쓰레기를 보내면 서버가 연결을 닫고 다음 접속은 정상이다")
    void garbageClosesConnectionOnly() throws Exception {
        // given
        try (Socket socket = rawSocket()) {
            socket.getOutputStream().write("GET / HTTP/1.1\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
            socket.getOutputStream().flush();

            // when
            int read = readOrReset(socket);

            // then
            assertThat(read).isEqualTo(-1);
        }
        assertThat(client().send(MESSAGE)).contains("MSA|AA|C1");
    }

    @Test
    @DisplayName("크기 제한을 넘는 메시지는 연결을 닫고 서버는 계속 동작한다")
    void oversizeClosesConnection() throws Exception {
        // given
        String huge = "MSH|" + "A".repeat(MAX_FRAME + 500);
        try (Socket socket = rawSocket()) {
            OutputStream out = socket.getOutputStream();
            out.write(frameOf(huge));
            out.flush();

            // when
            int read = readOrReset(socket);

            // then
            assertThat(read).isEqualTo(-1);
        }
        assertThat(client().send(MESSAGE)).contains("MSA|AA|C1");
    }

    @Test
    @DisplayName("아무것도 보내지 않으면 읽기 시간 제한 뒤에 서버가 연결을 닫는다")
    void idleConnectionIsClosed() throws Exception {
        // given
        try (Socket socket = rawSocket()) {
            long start = System.nanoTime();

            // when
            int read = socket.getInputStream().read();
            long elapsedMillis = (System.nanoTime() - start) / 1_000_000;

            // then
            assertThat(read).isEqualTo(-1);
            assertThat(elapsedMillis).isBetween(400L, 2500L);
        }
    }

    @Test
    @DisplayName("처리기에서 예외가 나면 AR 응답을 주고 연결은 계속 쓸 수 있다")
    void handlerFailureGivesArAndKeepsConnection() throws Exception {
        // given
        Function<String, String> failing = message -> {
            if (message.contains("|C1|")) {
                throw new IllegalStateException("내부 오류 환자 홍길동");
            }
            return adtService.validate(message);
        };
        try (MllpServer failingServer = new MllpServer(0, failing, MAX_FRAME, 600, 5, 30_000);
             Socket socket = new Socket("127.0.0.1", failingServer.port())) {
            socket.setSoTimeout(3000);

            // when
            MllpFraming.write(socket.getOutputStream(), MESSAGE);
            String first = MllpFraming.read(socket.getInputStream(), 5000);
            MllpFraming.write(socket.getOutputStream(), MESSAGE.replace("|C1|", "|C2|"));
            String second = MllpFraming.read(socket.getInputStream(), 5000);

            // then
            assertThat(first).contains("MSA|AR|C1|").doesNotContain("홍길동").doesNotContain("내부 오류");
            assertThat(second).contains("MSA|AA|C2");
        }
    }

    @Test
    @DisplayName("연결 수 제한에 걸린 접속은 바로 닫히고 자리가 나면 다시 접속된다")
    void connectionLimitIsEnforced() throws Exception {
        // given
        try (MllpServer limited = new MllpServer(0, adtService::validate, MAX_FRAME, 5000, 1, 30_000);
             Socket holder = new Socket("127.0.0.1", limited.port())) {
            holder.setSoTimeout(3000);
            MllpFraming.write(holder.getOutputStream(), MESSAGE);
            assertThat(MllpFraming.read(holder.getInputStream(), 5000)).contains("MSA|AA|C1");

            // when
            int rejected;
            try (Socket second = new Socket("127.0.0.1", limited.port())) {
                second.setSoTimeout(3000);
                rejected = second.getInputStream().read();
            }
            holder.close();
            String ack = sendWhenSlotFrees(limited.port());

            // then
            assertThat(rejected).isEqualTo(-1);
            assertThat(ack).contains("MSA|AA|C1");
        }
    }

    @Test
    @DisplayName("동시에 30개 클라이언트가 보내도 모두 자기 제어 번호의 AA를 받는다")
    void concurrentClientsEachGetOwnAck() throws Exception {
        // given
        try (MllpServer wide = new MllpServer(0, adtService::validate, MAX_FRAME, 3000, 50, 30_000)) {
            ExecutorService pool = Executors.newFixedThreadPool(30);
            CountDownLatch start = new CountDownLatch(1);
            List<Future<String>> futures = new ArrayList<>();

            // when
            for (int i = 0; i < 30; i++) {
                String message = MESSAGE.replace("|C1|", "|N" + i + "|");
                futures.add(pool.submit(() -> {
                    start.await();
                    return new MllpClient("127.0.0.1", wide.port(), 5000, MAX_FRAME * 5).send(message);
                }));
            }
            start.countDown();

            // then
            for (int i = 0; i < 30; i++) {
                assertThat(futures.get(i).get()).contains("MSA|AA|N" + i);
            }
            pool.shutdown();
        }
    }

    @Test
    @DisplayName("서버를 닫으면 열려 있던 연결도 끊기고 새 접속은 거부된다")
    void closeTerminatesEverything() throws Exception {
        // given
        Socket open = rawSocket();
        int port = server.port();

        // when
        server.close();
        int read;
        try {
            read = open.getInputStream().read();
        } catch (java.net.SocketException reset) {
            read = -1;
        }
        open.close();

        // then
        assertThat(read).isEqualTo(-1);
        assertThatThrownBy(() -> new MllpClient("127.0.0.1", port, 500, 1000).send(MESSAGE))
                .isInstanceOf(IOException.class);
    }

    @Test
    @DisplayName("응답 없이 연결을 닫는 서버를 만나면 클라이언트가 예외를 던진다")
    void clientFailsWhenServerHangsUp() throws Exception {
        // given
        try (java.net.ServerSocket fake = new java.net.ServerSocket(0, 5, java.net.InetAddress.getLoopbackAddress())) {
            Thread.ofVirtual().start(() -> {
                try (Socket accepted = fake.accept()) {
                    accepted.getInputStream().read();
                } catch (IOException ignored) {
                    return;
                }
            });
            MllpClient client = new MllpClient("127.0.0.1", fake.getLocalPort(), 1500, MAX_FRAME);

            // when then
            assertThatThrownBy(() -> client.send(MESSAGE)).isInstanceOf(IOException.class);
        }
    }

    @Test
    @DisplayName("응답이 오지 않으면 클라이언트는 시간 제한 뒤에 예외를 던진다")
    void clientTimesOutWhenNoReply() throws Exception {
        // given
        try (java.net.ServerSocket silent = new java.net.ServerSocket(0, 5, java.net.InetAddress.getLoopbackAddress())) {
            Thread.ofVirtual().start(() -> {
                try (Socket accepted = silent.accept()) {
                    Thread.sleep(3000);
                } catch (IOException | InterruptedException ignored) {
                    return;
                }
            });
            MllpClient client = new MllpClient("127.0.0.1", silent.getLocalPort(), 500, MAX_FRAME);

            // when then
            assertThatThrownBy(() -> client.send(MESSAGE)).isInstanceOf(java.net.SocketTimeoutException.class);
        }
    }

    @Test
    @DisplayName("처리기가 null을 돌려줘도 AR 응답을 주고 연결을 닫지 않는다")
    void nullReplyBecomesAr() throws Exception {
        // given
        try (MllpServer nullServer = new MllpServer(0, message -> null, MAX_FRAME, 600, 5, 30_000);
             Socket socket = new Socket("127.0.0.1", nullServer.port())) {
            socket.setSoTimeout(3000);

            // when
            MllpFraming.write(socket.getOutputStream(), MESSAGE);
            String ack = MllpFraming.read(socket.getInputStream(), 5000);

            // then
            assertThat(ack).contains("MSA|AR|");
        }
    }

    @Test
    @DisplayName("조금씩 계속 보내서 연결을 붙잡아도 최대 수명이 지나면 서버가 끊는다")
    void maxLifetimeCutsSlowSender() throws Exception {
        // given
        try (MllpServer shortLived = new MllpServer(0, adtService::validate, MAX_FRAME, 5000, 5, 700);
             Socket socket = new Socket("127.0.0.1", shortLived.port())) {
            socket.setSoTimeout(5000);
            OutputStream out = socket.getOutputStream();
            long start = System.nanoTime();

            // when
            out.write(0x0B);
            boolean cut = false;
            for (int i = 0; i < 40 && !cut; i++) {
                try {
                    out.write('A');
                    out.flush();
                    Thread.sleep(100);
                } catch (IOException closedByServer) {
                    cut = true;
                }
            }
            long elapsedMillis = (System.nanoTime() - start) / 1_000_000;

            // then
            assertThat(cut).isTrue();
            assertThat(elapsedMillis).isBetween(500L, 3500L);
        }
    }

    @Test
    @DisplayName("프레임 두 개를 한 번에 붙여 보내도 둘 다 순서대로 응답한다")
    void twoFramesInOneWrite() throws Exception {
        // given
        java.io.ByteArrayOutputStream both = new java.io.ByteArrayOutputStream();
        both.write(frameOf(MESSAGE.replace("|C1|", "|P1|")));
        both.write(frameOf(MESSAGE.replace("|C1|", "|P2|")));
        try (Socket socket = rawSocket()) {

            // when
            socket.getOutputStream().write(both.toByteArray());
            socket.getOutputStream().flush();
            String first = MllpFraming.read(socket.getInputStream(), 5000);
            String second = MllpFraming.read(socket.getInputStream(), 5000);

            // then
            assertThat(first).contains("MSA|AA|P1");
            assertThat(second).contains("MSA|AA|P2");
        }
    }

    @Test
    @DisplayName("최대 수명으로 끊긴 연결의 자리는 돌아와서 다음 접속이 처리된다")
    void slotReturnsAfterLifetimeCut() throws Exception {
        // given
        try (MllpServer shortLived = new MllpServer(0, adtService::validate, MAX_FRAME, 5000, 1, 500);
             Socket idle = new Socket("127.0.0.1", shortLived.port())) {
            idle.setSoTimeout(5000);

            // when
            int read = readOrReset(idle);
            String ack = sendWhenSlotFrees(shortLived.port());

            // then
            assertThat(read).isEqualTo(-1);
            assertThat(ack).contains("MSA|AA|C1");
        }
    }

    @Test
    @DisplayName("서버 설정 값이 올바르지 않으면 만들 때 거부한다")
    void rejectsInvalidSettings() {
        // given when then
        assertThatThrownBy(() -> new MllpServer(0, null, 100, 100, 1, 100)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new MllpServer(0, m -> m, 0, 100, 1, 100)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new MllpServer(0, m -> m, 100, 0, 1, 100)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new MllpServer(0, m -> m, 100, 100, 0, 100)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new MllpServer(0, m -> m, 100, 100, 1, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new MllpServer(0, m -> m, 99_999_999, 100, 1, 100)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("메시지 안에 프레임 제어 바이트가 있으면 보내지 않고 거부한다")
    void clientRefusesControlBytes() {
        // given
        MllpClient client = client();

        // when then
        assertThatThrownBy(() -> client.send("MSH|\u001C\rPID|")).isInstanceOf(MllpProtocolException.class);
    }

    private static int readOrReset(Socket socket) throws IOException {
        try {
            return socket.getInputStream().read();
        } catch (java.net.SocketException reset) {
            return -1;
        }
    }

    private String sendWhenSlotFrees(int port) throws Exception {
        long deadline = System.nanoTime() + 5_000_000_000L;
        IOException last = null;
        while (System.nanoTime() < deadline) {
            try {
                return new MllpClient("127.0.0.1", port, 3000, MAX_FRAME * 5).send(MESSAGE);
            } catch (IOException e) {
                last = e;
                Thread.sleep(100);
            }
        }
        throw last;
    }

    private static byte[] frameOf(String message) throws IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        MllpFraming.write(out, message);
        return out.toByteArray();
    }
}
