package com.sleekydz86.core.testsupport;

import com.sleekydz86.core.config.PrefixedStringRedisSerializer;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.ScanOptions;
import org.testcontainers.containers.GenericContainer;

import java.util.ArrayList;
import java.util.List;

public final class RedisTarget implements TestTarget {

    private static final String DIRECT_HOST = "localhost";
    private static final int DIRECT_PORT = 6380;
    private static final int DIRECT_DATABASE = 15;
    private static final int CONTAINER_PORT = 6379;

    private final String image;
    private GenericContainer<?> container;
    private boolean started;

    private RedisTarget(String image) {
        this.image = image;
    }

    public static RedisTarget of(String image) {
        return new RedisTarget(image);
    }

    @Override
    public synchronized void start() {
        if (started) {
            return;
        }
        if (!MySqlTarget.direct()) {
            if (!MySqlTarget.containerAllowed()) {
                throw new IllegalStateException("임시 컨테이너가 허용되지 않아 시험을 중단한다.");
            }
            container = new GenericContainer<>(image).withExposedPorts(CONTAINER_PORT);
            container.start();
        }
        started = true;
        clearWithOwnConnection();
    }

    @Override
    public synchronized void stop() {
        if (!started) {
            return;
        }
        if (container != null) {
            container.stop();
        } else {
            clearWithOwnConnection();
        }
        started = false;
    }

    public RedisStandaloneConfiguration configuration() {
        start();
        if (container != null) {
            return new RedisStandaloneConfiguration(container.getHost(), container.getMappedPort(CONTAINER_PORT));
        }
        RedisStandaloneConfiguration direct = new RedisStandaloneConfiguration(DIRECT_HOST, DIRECT_PORT);
        direct.setDatabase(DIRECT_DATABASE);
        return direct;
    }

    public void clear(RedisConnectionFactory factory) {
        try (RedisConnection connection = factory.getConnection()) {
            List<byte[]> keys = new ArrayList<>();
            try (Cursor<byte[]> cursor = connection.keyCommands().scan(ScanOptions.scanOptions()
                    .match(PrefixedStringRedisSerializer.PREFIX + "*").count(500).build())) {
                cursor.forEachRemaining(keys::add);
            }
            if (!keys.isEmpty()) {
                connection.keyCommands().del(keys.toArray(byte[][]::new));
            }
            Long left = connection.serverCommands().dbSize();
            if (left != null && left != 0) {
                throw new IllegalStateException("시험이 만들지 않은 키가 Redis 시험 공간에 있어 시험을 중단한다. 개수=" + left);
            }
        }
    }

    private void clearWithOwnConnection() {
        LettuceConnectionFactory factory = new LettuceConnectionFactory(configuration());
        factory.afterPropertiesSet();
        factory.start();
        try {
            clear(factory);
        } finally {
            factory.destroy();
        }
    }
}
