package com.sleekydz86.domain.patient.numbering;

import com.sleekydz86.core.common.exception.ConstraintViolationDiagnostics;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.util.Optional;

@Slf4j
@Component
@RequiredArgsConstructor
public class PatientNumberCounterStartupCheck implements ApplicationRunner {

    private final PatientNumberCounterRepository counterRepository;
    private final EntityManager entityManager;

    @Override
    public void run(ApplicationArguments args) {
        try {
            Optional<PatientNumberCounterEntity> counter = counterRepository.findById(PatientNumberCounterEntity.PATIENT);
            if (counter.isEmpty()) {
                log.error("환자 번호 카운터 줄이 없어 환자 등록이 모두 실패합니다. 새 데이터베이스는 ms5__insert.sql 을 실행하고 기존 데이터베이스는 db/upgrade/mysql/up2__base.sql 의 환자 번호 카운터 시작값 넣기 절을 실행해야 합니다.");
                return;
            }
            long current = counter.get().getCurrentValue();
            long maxPatientNo = ((Number) entityManager
                    .createNativeQuery("SELECT COALESCE(MAX(patient_no), 0) FROM patient")
                    .getSingleResult()).longValue();
            if (current < maxPatientNo) {
                log.error("환자 번호 카운터 {} 가 최대 환자 번호 {} 보다 낮아 등록이 실패합니다. db/upgrade/mysql/up2__base.sql 의 환자 번호 카운터 시작값 넣기 절을 다시 실행해야 합니다.",
                        current, maxPatientNo);
                return;
            }
            if (current >= PatientNumberCounterEntity.MAX_VALUE) {
                log.error("환자 번호 카운터가 발급 한도 {} 에 도달해 등록이 실패합니다.", PatientNumberCounterEntity.MAX_VALUE);
                return;
            }
            log.info("환자 번호 카운터 점검 정상 현재값 {} 최대 환자 번호 {}", current, maxPatientNo);
        } catch (RuntimeException exception) {
            log.warn("환자 번호 카운터 점검을 하지 못했습니다. {}", ConstraintViolationDiagnostics.from(exception).describe());
        }
    }
}
