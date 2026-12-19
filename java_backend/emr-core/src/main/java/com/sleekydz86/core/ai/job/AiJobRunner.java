package com.sleekydz86.core.ai.job;

import lombok.extern.slf4j.Slf4j;

import java.util.Optional;
import java.util.function.ToIntFunction;

@Slf4j
public class AiJobRunner {

    private final AiJobRunService runService;

    public AiJobRunner(AiJobRunService runService) {
        this.runService = runService;
    }

    public Result run(String jobName, String windowKey, ToIntFunction<AiJobRunService.JobClaim> work) {
        Optional<AiJobRunService.JobClaim> claim;
        try {
            claim = runService.claim(jobName, windowKey);
        } catch (RuntimeException e) {
            log.error("작업을 맡지 못했습니다 job={} window={} 예외={} 조치=DB 연결과 ai_job_run 표 확인", jobName,
                    windowKey, e.getClass().getName());
            return Result.UNAVAILABLE;
        }
        if (claim.isEmpty()) {
            log.info("이미 끝났거나 다른 서버가 맡은 작업이라 건너뜁니다 job={} window={}", jobName, windowKey);
            return Result.SKIPPED;
        }
        AiJobRunService.JobClaim current = claim.get();
        try {
            int count = work.applyAsInt(current);
            if (runService.complete(current, count)) {
                log.info("작업을 마쳤습니다 job={} window={} attempt={} count={}", jobName, windowKey,
                        current.attempt(), count);
                return Result.SUCCEEDED;
            }
            log.warn("작업 맡은 기간이 지나 결과를 기록하지 못했습니다 job={} window={}", jobName, windowKey);
            return Result.LOST_LEASE;
        } catch (RuntimeException e) {
            log.error("작업이 실패했습니다 job={} window={} attempt={} 예외={}", jobName, windowKey,
                    current.attempt(), e.getClass().getName());
            try {
                runService.fail(current, e.getClass().getSimpleName());
            } catch (RuntimeException recordError) {
                log.error("작업 실패를 기록하지 못했습니다 job={} 예외={} 결과=맡은 기간이 지나면 다시 맡을 수 있음", jobName,
                        recordError.getClass().getName());
            }
            return Result.FAILED;
        }
    }

    public enum Result {
        SUCCEEDED,
        SKIPPED,
        FAILED,
        LOST_LEASE,
        UNAVAILABLE
    }
}
