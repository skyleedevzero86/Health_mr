package com.sleekydz86.emrclinical.treatment.inpatient.statistics.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.UUID;

@Component
@RequiredArgsConstructor
@Slf4j
public class StatisticsCacheVersion {

    private static final String SUFFIX = "version";

    private final RedisTemplate<String, Object> redisTemplate;

    public String current(String cachePrefix) {
        Object version = redisTemplate.opsForValue().get(cachePrefix + SUFFIX);
        return version == null ? "" : version.toString();
    }

    public void renewAfterCommit(String cachePrefix) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                try {
                    redisTemplate.opsForValue().set(cachePrefix + SUFFIX, UUID.randomUUID().toString());
                } catch (RuntimeException e) {
                    log.warn("공공 통계는 저장했으나 보관된 조회 결과를 비우지 못해 최대 24시간 옛 결과가 보일 수 있습니다 종류={}",
                            e.getClass().getSimpleName());
                }
            }
        });
    }
}
