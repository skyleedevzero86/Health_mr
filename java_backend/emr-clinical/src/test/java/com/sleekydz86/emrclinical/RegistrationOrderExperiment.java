package com.sleekydz86.emrclinical;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.sleekydz86.core.common.exception.custom.DuplicateException;
import com.sleekydz86.core.security.encryption.BlindIndexService;
import com.sleekydz86.domain.common.valueobject.PatientNumber;
import com.sleekydz86.domain.patient.dto.PatientRegisterRequest;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.domain.patient.repository.PatientRepository;
import com.sleekydz86.domain.patient.service.PatientService;
import com.sleekydz86.domain.patient.service.generators.PatientNumberGenerator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

@org.junit.jupiter.api.extension.ExtendWith(VerifiedTenant.class)
abstract class RegistrationOrderExperiment {

    private static final String RRN = "900101-1234567";
    private static final int ROUNDS = 10;
    private static final int THREADS = 8;
    private static final int LOAD_PATIENTS = 200;
    private static final int LOAD_REPEATS = 3;

    @Autowired
    private PatientService patientService;

    @Autowired
    private PatientRepository patientRepository;

    @Autowired
    private PatientNumberGenerator patientNumberGenerator;

    @Autowired
    private BlindIndexService blindIndexService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    @Qualifier("mysqlDataSource")
    private DataSource dataSource;

    private ListAppender<ILoggingEvent> jdbcErrors;
    private Logger jdbcErrorLogger;

    protected abstract String expectedIsolation();

    private interface Registration {
        void register(PatientRegisterRequest request);
    }

    @BeforeEach
    void captureJdbcErrors() {
        jdbcErrorLogger = (Logger) LoggerFactory.getLogger("org.hibernate.orm.jdbc.error");
        jdbcErrors = new ListAppender<>();
        jdbcErrors.start();
        jdbcErrorLogger.addAppender(jdbcErrors);
    }

    @AfterEach
    void cleanUp() {
        jdbcErrorLogger.detachAppender(jdbcErrors);
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.update("DELETE FROM patient");
        jdbc.update("DELETE FROM patient_number_counter");
    }

    private void resetRound() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.update("DELETE FROM patient");
        jdbc.update("DELETE FROM patient_number_counter");
        jdbc.update("INSERT INTO patient_number_counter (counter_name, current_value, updated_at) VALUES ('patient', 0, NOW(6))");
    }

    private PatientRegisterRequest sameRrn(int index) {
        return PatientRegisterRequest.of("실험환자" + index, RRN, "M", LocalDate.of(1990, 1, 1),
                "order-" + index + "@example.com", "010-8000-" + String.format("%04d", index), "N", null);
    }

    private PatientRegisterRequest ownRrn(int index) {
        return PatientRegisterRequest.of("부하환자" + index, String.format("850101-1%06d", index), "M",
                LocalDate.of(1985, 1, 1), "load-" + index + "@example.com",
                "010-9000-" + String.format("%04d", index), "N", null);
    }

    private void previousOrder(PatientRegisterRequest request) {
        try {
            new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                if (patientRepository.existsByRrnHmac(blindIndexService.hmacRrn(request.getPatientRrn()))) {
                    throw new DuplicateException("이미 등록된 주민등록번호입니다.");
                }
                PatientEntity patient = request.toEntity(PatientNumber.of(patientNumberGenerator.generate()));
                patient.updateLastVisit();
                patientRepository.persistNew(patient);
            });
        } catch (DataIntegrityViolationException e) {
            throw new DuplicateException("이미 등록된 주민등록번호입니다.");
        }
    }

    private long uniqueViolationLogs() {
        return jdbcErrors.list.stream()
                .filter(event -> event.getFormattedMessage().contains("uk_patient_rrn_hmac"))
                .count();
    }

    private long[] raceRounds(Registration registration) throws Exception {
        jdbcErrors.list.clear();
        long success = 0;
        long rejected = 0;
        long maxPatients = 0;
        for (int round = 0; round < ROUNDS; round++) {
            resetRound();
            ExecutorService pool = VerifiedTenant.pool(THREADS);
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Boolean>> results = new ArrayList<>();
            for (int i = 0; i < THREADS; i++) {
                int index = i;
                results.add(pool.submit(() -> {
                    start.await();
                    try {
                        registration.register(sameRrn(index));
                        return true;
                    } catch (DuplicateException e) {
                        return false;
                    }
                }));
            }
            start.countDown();
            for (Future<Boolean> result : results) {
                if (result.get()) {
                    success++;
                } else {
                    rejected++;
                }
            }
            pool.shutdown();
            Long patients = new JdbcTemplate(dataSource).queryForObject("SELECT COUNT(*) FROM patient", Long.class);
            maxPatients = Math.max(maxPatients, patients);
        }
        return new long[]{success, rejected, maxPatients, uniqueViolationLogs()};
    }

    private String load(Registration registration) throws Exception {
        List<Long> totals = new ArrayList<>();
        List<Long> latencies = Collections.synchronizedList(new ArrayList<>());
        for (int repeat = 0; repeat < LOAD_REPEATS; repeat++) {
            resetRound();
            ExecutorService pool = VerifiedTenant.pool(THREADS);
            CountDownLatch start = new CountDownLatch(1);
            AtomicInteger next = new AtomicInteger();
            List<Future<?>> workers = new ArrayList<>();
            for (int t = 0; t < THREADS; t++) {
                workers.add(pool.submit(() -> {
                    start.await();
                    for (int index = next.getAndIncrement(); index < LOAD_PATIENTS; index = next.getAndIncrement()) {
                        long begin = System.nanoTime();
                        registration.register(ownRrn(index));
                        latencies.add(System.nanoTime() - begin);
                    }
                    return null;
                }));
            }
            long begin = System.nanoTime();
            start.countDown();
            for (Future<?> worker : workers) {
                worker.get();
            }
            totals.add((System.nanoTime() - begin) / 1_000_000);
            pool.shutdown();
            Long patients = new JdbcTemplate(dataSource).queryForObject("SELECT COUNT(*) FROM patient", Long.class);
            assertThat(patients).isEqualTo(LOAD_PATIENTS);
        }
        List<Long> sorted = new ArrayList<>(latencies);
        Collections.sort(sorted);
        long p50 = sorted.get(sorted.size() / 2) / 1_000;
        long p95 = sorted.get((int) Math.ceil(sorted.size() * 0.95) - 1) / 1_000;
        return "totalsMs=" + totals + " p50Us=" + p50 + " p95Us=" + p95 + " samples=" + sorted.size();
    }

    @Test
    @DisplayName("이전 순서와 카운터 먼저 순서를 같은 격리 수준에서 비교하고 카운터 먼저 순서는 제약 위반 로그가 없다")
    void compareOrders() throws Exception {
        // given
        String isolation = new JdbcTemplate(dataSource).queryForObject("SELECT @@transaction_isolation", String.class);

        // when
        long[] previous = raceRounds(this::previousOrder);
        long[] current = raceRounds(patientService::registerPatient);
        String previousLoad = load(this::previousOrder);
        String currentLoad = load(patientService::registerPatient);

        // then
        System.out.println("EXPERIMENT isolation=" + isolation + " rounds=" + ROUNDS + " threads=" + THREADS);
        System.out.println("EXPERIMENT race previous success=" + previous[0] + " rejected=" + previous[1]
                + " maxPatients=" + previous[2] + " uniqueViolationLogs=" + previous[3]);
        System.out.println("EXPERIMENT race current success=" + current[0] + " rejected=" + current[1]
                + " maxPatients=" + current[2] + " uniqueViolationLogs=" + current[3]);
        System.out.println("EXPERIMENT load patients=" + LOAD_PATIENTS + " repeats=" + LOAD_REPEATS
                + " previous " + previousLoad);
        System.out.println("EXPERIMENT load patients=" + LOAD_PATIENTS + " repeats=" + LOAD_REPEATS
                + " current " + currentLoad);
        assertThat(isolation).isEqualTo(expectedIsolation());
        assertThat(previous[2]).isEqualTo(1L);
        assertThat(current[2]).isEqualTo(1L);
        assertThat(previous[0]).isEqualTo(ROUNDS);
        assertThat(current[0]).isEqualTo(ROUNDS);
        assertThat(previous[3]).isPositive();
        assertThat(current[3]).isZero();
    }
}
