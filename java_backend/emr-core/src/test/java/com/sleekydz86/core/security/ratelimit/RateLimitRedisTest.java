package com.sleekydz86.core.security.ratelimit;

import com.sleekydz86.core.config.PrefixedStringRedisSerializer;
import com.sleekydz86.core.security.ratelimit.RateLimitCounter.Limit;
import com.sleekydz86.core.testsupport.EnabledOnMySqlTarget;
import com.sleekydz86.core.testsupport.RedisTarget;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("요청 수를 Redis 로 함께 세기")
@EnabledOnMySqlTarget
class RateLimitRedisTest {

    private static final int MAX = 20;

    static final RedisTarget REDIS = RedisTarget.of("redis:7-alpine");

    private final List<LettuceConnectionFactory> factories = new ArrayList<>();
    private final String user = "user:" + UUID.randomUUID();
    private final String institution = "institution:" + UUID.randomUUID();
    private Relay relay;

    @AfterEach
    void close() throws IOException {
        factories.forEach(LettuceConnectionFactory::destroy);
        if (relay != null) {
            relay.stop();
        }
    }

    private RateLimitCounter server(RedisStandaloneConfiguration target, Duration window, Duration retry) {
        LettuceConnectionFactory factory = new LettuceConnectionFactory(target);
        factory.afterPropertiesSet();
        factory.start();
        factories.add(factory);
        StringRedisTemplate template = new StringRedisTemplate(factory);
        template.setKeySerializer(new PrefixedStringRedisSerializer());
        return new RateLimitCounter(template, new RateLimitProperties(1, 1, 1, 1, 1, window, Duration.ofMillis(300), retry, List.of()));
    }

    private List<Limit> limits() {
        return List.of(new Limit(user, MAX), new Limit(institution, MAX * 2));
    }

    private int allowed(RateLimitCounter server, int requests) {
        int allowed = 0;
        for (int i = 0; i < requests; i++) {
            if (server.count(limits()).allowed()) {
                allowed++;
            }
        }
        return allowed;
    }

    @Test
    @DisplayName("서버 둘에 동시에 나눠 보내도 합쳐서 상한만큼만 통과한다")
    void twoServersShareOneCount() throws Exception {
        // given
        List<RateLimitCounter> servers = List.of(
                server(REDIS.configuration(), Duration.ofSeconds(60), Duration.ofSeconds(10)),
                server(REDIS.configuration(), Duration.ofSeconds(60), Duration.ofSeconds(10)));
        List<Callable<Integer>> work = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            RateLimitCounter server = servers.get(i % 2);
            work.add(() -> allowed(server, 10));
        }

        // when
        int total = 0;
        try (var executor = Executors.newFixedThreadPool(8)) {
            for (Future<Integer> each : executor.invokeAll(work)) {
                total += each.get();
            }
        }

        // then
        assertThat(total).isEqualTo(MAX);
        assertThat(servers).allSatisfy(server -> assertThat(server.localKeys()).isZero());
    }

    @Test
    @DisplayName("Redis 로 셀 때도 알린 시간이 지나면 다시 쓸 수 있다")
    void retryAfterComesFromRedis() throws Exception {
        // given
        RateLimitCounter server = server(REDIS.configuration(), Duration.ofSeconds(2), Duration.ofSeconds(10));
        allowed(server, MAX);

        // when
        RateLimitCounter.Result limited = server.count(limits());
        Thread.sleep(limited.retryAfterMillis() + 50);
        RateLimitCounter.Result afterWait = server.count(limits());

        // then
        assertThat(limited.exceeded()).isZero();
        assertThat(limited.retryAfterMillis()).isBetween(1L, 2000L);
        assertThat(afterWait.allowed()).isTrue();
        assertThat(server.localKeys()).isZero();
    }

    @Test
    @DisplayName("Redis 가 도중에 멈추면 오래 기다리지 않고 서버마다 따로 세며 살아나면 다시 합쳐 센다")
    void stoppedRedisFallsBackToEachServer() throws Exception {
        // given
        RedisStandaloneConfiguration real = REDIS.configuration();
        relay = new Relay(real.getHostName(), real.getPort());
        RedisStandaloneConfiguration through = new RedisStandaloneConfiguration("127.0.0.1", relay.port());
        through.setDatabase(real.getDatabase());
        List<RateLimitCounter> servers = List.of(
                server(through, Duration.ofSeconds(60), Duration.ofSeconds(1)),
                server(through, Duration.ofSeconds(60), Duration.ofSeconds(1)));
        assertThat(allowed(servers.get(0), 5) + allowed(servers.get(1), 5)).isEqualTo(10);
        assertThat(servers).allSatisfy(server -> assertThat(server.localKeys()).isZero());

        // when
        relay.stop();
        long startedAt = System.nanoTime();
        int first = allowed(servers.get(0), MAX + 5);
        int second = allowed(servers.get(1), MAX + 5);
        long elapsedMillis = (System.nanoTime() - startedAt) / 1_000_000;
        relay.start();
        int afterRecovery = 0;
        for (int i = 0; i < 40 && afterRecovery < 2; i++) {
            Thread.sleep(250);
            afterRecovery = (int) servers.stream().filter(server -> !server.isRedisDown() || recovered(server)).count();
        }

        // then
        assertThat(first).isEqualTo(MAX);
        assertThat(second).isEqualTo(MAX);
        assertThat(elapsedMillis).isLessThan(3000);
        assertThat(afterRecovery).isEqualTo(2);
    }

    @Test
    @DisplayName("Redis 가 한 번 늦은 것만으로 서버별 집계로 바꾸지 않고 세 번 이어서 실패하면 바꾼다")
    void oneSlowAnswerDoesNotSwitch() {
        // given
        RateLimitCounter once = failingFirst(1);
        RateLimitCounter repeatedly = failingFirst(3);

        // when
        for (int i = 0; i < 3; i++) {
            assertThat(once.count(limits()).allowed()).isTrue();
            assertThat(repeatedly.count(limits()).allowed()).isTrue();
        }

        // then
        assertThat(once.isRedisDown()).isFalse();
        assertThat(repeatedly.isRedisDown()).isTrue();
    }

    private RateLimitCounter failingFirst(int failures) {
        LettuceConnectionFactory factory = new LettuceConnectionFactory(REDIS.configuration());
        factory.afterPropertiesSet();
        factory.start();
        factories.add(factory);
        AtomicInteger calls = new AtomicInteger();
        StringRedisTemplate template = new StringRedisTemplate(factory) {
            @Override
            public <T> T execute(RedisScript<T> script, List<String> keys, Object... args) {
                if (calls.incrementAndGet() <= failures) {
                    throw new RedisConnectionFailureException("연결 실패");
                }
                return super.execute(script, keys, args);
            }
        };
        template.setKeySerializer(new PrefixedStringRedisSerializer());
        return new RateLimitCounter(template, new RateLimitProperties(1, 1, 1, 1, 1, Duration.ofSeconds(60),
                Duration.ofMillis(500), Duration.ofSeconds(10), List.of()));
    }

    private boolean recovered(RateLimitCounter server) {
        server.count(List.of(new Limit("user:" + UUID.randomUUID(), MAX)));
        return !server.isRedisDown();
    }

    @Test
    @DisplayName("서버 안에서 셀 때 끝난 기록은 지워 계속 쌓이지 않는다")
    void localCountsAreCleaned() throws Exception {
        // given
        RateLimitCounter server = server(new RedisStandaloneConfiguration("127.0.0.1", 1), Duration.ofSeconds(1), Duration.ofSeconds(60));
        for (int i = 0; i < 500; i++) {
            server.count(List.of(new Limit("address:" + i, MAX)));
        }
        int before = server.localKeys();

        // when
        Thread.sleep(1100);
        server.count(List.of(new Limit("address:last", MAX)));

        // then
        assertThat(before).isEqualTo(500);
        assertThat(server.localKeys()).isEqualTo(1);
    }

    static final class Relay {

        private final String host;
        private final int target;
        private final List<Socket> sockets = new CopyOnWriteArrayList<>();
        private volatile ServerSocket listener;
        private int port;

        Relay(String host, int target) throws IOException {
            this.host = host;
            this.target = target;
            start();
        }

        int port() {
            return port;
        }

        void start() throws IOException {
            ServerSocket opened = new ServerSocket(port, 50, InetAddress.getByName("127.0.0.1"));
            port = opened.getLocalPort();
            listener = opened;
            Thread.ofVirtual().start(() -> {
                while (!opened.isClosed()) {
                    try {
                        Socket client = opened.accept();
                        Socket server = new Socket(host, target);
                        sockets.addAll(List.of(client, server));
                        pump(client, server);
                        pump(server, client);
                    } catch (IOException exception) {
                        return;
                    }
                }
            });
        }

        private void pump(Socket from, Socket to) {
            Thread.ofVirtual().start(() -> {
                try (InputStream in = from.getInputStream(); OutputStream out = to.getOutputStream()) {
                    in.transferTo(out);
                } catch (IOException exception) {
                    closeQuietly(from);
                    closeQuietly(to);
                }
            });
        }

        void stop() throws IOException {
            listener.close();
            sockets.forEach(Relay::closeQuietly);
            sockets.clear();
        }

        private static void closeQuietly(Socket socket) {
            try {
                socket.close();
            } catch (IOException exception) {
                throw new java.io.UncheckedIOException(exception);
            }
        }
    }
}
