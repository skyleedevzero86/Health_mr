package com.sleekydz86.app.flow;

import com.sleekydz86.core.common.exception.custom.DuplicateException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.testsupport.EnabledOnMySqlTarget;
import com.sleekydz86.finance.medicalfee.api.dto.NonPaymentItemHospDtlResponse;
import com.sleekydz86.finance.medicalfee.dto.MedicalFeeRequest;
import com.sleekydz86.finance.medicalfee.dto.MedicalFeeUpdateRequest;
import com.sleekydz86.finance.medicalfee.service.MedicalFeeService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@EnabledOnMySqlTarget
class MedicalFeeDuplicateMySqlTest extends ConsistencyMySqlTestSupport {

    private static final String INDEX = "uk_medical_fee_treatment_type";
    private static int typeSequence = 1;

    @Autowired
    private MedicalFeeService medicalFeeService;
    @MockitoBean
    private JavaMailSenderImpl mailSender;

    @Test
    @DisplayName("같은 진료비가 저장되는 중에 다시 들어온 등록은 기다렸다가 거절되고 한 건만 남는다")
    void secondRegistrationIsRefused() throws Exception {
        // given
        Long treatmentId = treatment(patient());
        Long typeId = type(10_000);

        // when
        Throwable thrown = whileOpen(() -> register(treatmentId, typeId, 1), () -> register(treatmentId, typeId, 1));

        // then
        assertThat(thrown).isInstanceOf(DuplicateException.class);
        assertThat(fees(treatmentId)).containsExactly(typeId + ":10000:1");
    }

    @Test
    @DisplayName("중복 금지 색인이 아직 없는 데이터베이스에서도 진료 잠금만으로 한 건만 남는다")
    void lockAloneIsEnough() throws Exception {
        // given
        Long treatmentId = treatment(patient());
        Long typeId = type(10_000);
        boolean indexed = jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema = DATABASE() "
                + "AND table_name = 'medical_fee' AND index_name = ?", Long.class, INDEX) > 0;
        if (indexed) {
            jdbc.execute("ALTER TABLE medical_fee DROP INDEX " + INDEX);
        }

        // when
        Throwable thrown = whileOpen(() -> register(treatmentId, typeId, 1), () -> register(treatmentId, typeId, 1));
        List<String> stored = fees(treatmentId);
        if (indexed) {
            jdbc.update("DELETE FROM medical_fee WHERE treatment_id = ?", treatmentId);
            jdbc.execute("ALTER TABLE medical_fee ADD UNIQUE INDEX " + INDEX + " (treatment_id, medical_type_id)");
        }

        // then
        assertThat(thrown).isInstanceOf(DuplicateException.class);
        assertThat(stored).containsExactly(typeId + ":10000:1");
    }

    @Test
    @DisplayName("같은 진료비를 여덟 번 한꺼번에 보내면 한 번만 성공하고 나머지는 이미 등록됨으로 끝난다")
    void onlyOneOfEightSucceeds() throws Exception {
        // given
        Long treatmentId = treatment(patient());
        Long typeId = type(10_000);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(8);

        // when
        List<Future<Throwable>> sent = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            sent.add(pool.submit(() -> {
                start.await();
                return catchThrowable(() -> inHome(() -> register(treatmentId, typeId, 1)));
            }));
        }
        start.countDown();
        List<Throwable> refused = new ArrayList<>();
        for (Future<Throwable> one : sent) {
            Throwable error = one.get(60, TimeUnit.SECONDS);
            if (error != null) {
                refused.add(error);
            }
        }
        pool.shutdown();

        // then
        assertThat(refused).hasSize(7).allSatisfy(error -> assertThat(error).isInstanceOf(DuplicateException.class));
        assertThat(fees(treatmentId)).containsExactly(typeId + ":10000:1");
    }

    @Test
    @DisplayName("서로 다른 진료비 두 건을 동시에 같은 항목으로 바꾸면 한 건만 바뀐다")
    void twoUpdatesCannotMeetOnOneType() throws Exception {
        // given
        Long treatmentId = treatment(patient());
        Long firstType = type(1_000);
        Long secondType = type(2_000);
        Long sameType = type(3_000);
        Long first = register(treatmentId, firstType, 1);
        Long second = register(treatmentId, secondType, 1);
        MedicalFeeUpdateRequest request = new MedicalFeeUpdateRequest(sameType, null, null);

        // when
        Throwable thrown = whileOpen(() -> medicalFeeService.updateMedicalFee(first, request),
                () -> medicalFeeService.updateMedicalFee(second, request));

        // then
        assertThat(thrown).isInstanceOf(DuplicateException.class);
        assertThat(fees(treatmentId)).containsExactly(sameType + ":3000:1", secondType + ":2000:1");
    }

    @Test
    @DisplayName("프로그램을 거치지 않은 중복 저장도 데이터베이스가 막는다")
    void databaseRefusesDuplicateRow() {
        // given
        Long treatmentId = treatment(patient());
        Long typeId = type(10_000);
        register(treatmentId, typeId, 1);

        // when
        Throwable thrown = catchThrowable(() -> jdbc.update("INSERT INTO medical_fee (intt_cd, medical_fee_amount, quantity, medical_type_id, treatment_id) "
                + "VALUES (?, 10000, 1, ?, ?)", HOME, typeId, treatmentId));

        // then
        assertThat(thrown).isInstanceOf(DuplicateKeyException.class).hasMessageContaining(INDEX);
    }

    @Test
    @DisplayName("여러 번 받은 처치의 수량과 지운 뒤 다시 등록과 같은 환자의 다음 진료는 막지 않는다")
    void ordinaryRepeatedBillingIsAllowed() {
        // given
        Long typeId = type(10_000);
        Long firstVisit = treatment(patient());
        Long secondVisit = treatment(patient());

        // when
        Long removed = register(firstVisit, typeId, 1);
        com.sleekydz86.core.tenant.TenantContext.setAdmin(true);
        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
                new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(doctor(), null, List.of()));
        try {
            medicalFeeService.deleteMedicalFee(removed, "잘못 등록함");
        } finally {
            org.springframework.security.core.context.SecurityContextHolder.clearContext();
            com.sleekydz86.core.tenant.TenantContext.setAdmin(false);
        }
        register(firstVisit, typeId, 3);
        register(firstVisit, type(5_000), 1);
        register(secondVisit, typeId, 1);

        // then
        assertThat(fees(firstVisit)).hasSize(2).contains(typeId + ":10000:3");
        assertThat(fees(secondVisit)).containsExactly(typeId + ":10000:1");
    }

    @Test
    @DisplayName("금액이 없는 항목에 받은 외부 가격은 이번 진료비에만 쓰고 모든 병원이 함께 쓰는 수가는 바꾸지 않는다")
    void outsidePriceDoesNotChangeSharedPrice() {
        // given
        Long typeId = type(0);
        String code = jdbc.queryForObject("SELECT medical_type_code FROM medical_type WHERE medical_type_id = ?", String.class, typeId);
        when(priceClient.getNonPaymentItemHospDtlList(any(), any(), any(), any(), any(), anyInt(), anyInt()))
                .thenReturn(Mono.just(price(code, "한빛병원" + HOME, 35_000L)));
        Long treatmentId = treatment(patient());

        // when
        register(treatmentId, typeId, 1);

        // then
        assertThat(fees(treatmentId)).containsExactly(typeId + ":35000:1");
        assertThat(jdbc.queryForObject("SELECT medical_type_fee FROM medical_type WHERE medical_type_id = ?", Long.class, typeId)).isZero();
    }

    @Test
    @DisplayName("외부 가격을 묻는 동안과 안내 메일을 보내는 동안에는 진료를 잠그지 않는다")
    void slowOutsideCallsDoNotHoldTreatment() {
        // given
        Long typeId = type(0);
        String code = jdbc.queryForObject("SELECT medical_type_code FROM medical_type WHERE medical_type_id = ?", String.class, typeId);
        Long treatmentId = treatment(patient());
        List<Boolean> free = Collections.synchronizedList(new ArrayList<>());
        when(priceClient.getNonPaymentItemHospDtlList(any(), any(), any(), any(), any(), anyInt(), anyInt())).thenAnswer(call -> {
            free.add(isFree(treatmentId));
            return Mono.just(price(code, "한빛병원" + HOME, 35_000L));
        });
        doAnswer(call -> free.add(isFree(treatmentId))).when(mailSender).send(any(SimpleMailMessage.class));

        // when
        register(treatmentId, typeId, 1);

        // then
        verify(mailSender).send(any(SimpleMailMessage.class));
        assertThat(free).hasSizeGreaterThanOrEqualTo(2).containsOnly(true);
    }

    @Test
    @DisplayName("다른 병원의 진료에는 진료비를 넣거나 고치거나 지울 수 없다")
    void otherInstitutionCannotTouchFees() {
        // given
        Long treatmentId = treatment(patient());
        Long typeId = type(10_000);
        Long feeId = register(treatmentId, typeId, 1);
        Long otherType = type(20_000);
        enter(OTHER);

        // when
        List<Throwable> thrown = List.of(catchThrowable(() -> register(treatmentId, otherType, 1)),
                catchThrowable(() -> medicalFeeService.updateMedicalFee(feeId, new MedicalFeeUpdateRequest(null, 9, 1L))),
                catchThrowable(() -> medicalFeeService.deleteMedicalFee(feeId, "잘못 등록함")));

        // then
        assertThat(thrown).allSatisfy(error -> assertThat(error).isInstanceOf(NotFoundException.class));
        assertThat(fees(treatmentId)).containsExactly(typeId + ":10000:1");
    }

    private boolean isFree(Long treatmentId) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                jdbc.queryForObject("SELECT treatment_id FROM treatments WHERE treatment_id = ? FOR UPDATE NOWAIT", Long.class, treatmentId);
                return true;
            } catch (DataAccessException locked) {
                return false;
            }
        }).join();
    }

    private Long register(Long treatmentId, Long typeId, int quantity) {
        return medicalFeeService.createMedicalFee(new MedicalFeeRequest(typeId, quantity), treatmentId).getMedicalFeeId();
    }

    private Long type(long fee) {
        String code = "FEE-" + typeSequence++;
        jdbc.update("INSERT INTO medical_type (is_active, medical_type_code, medical_type_fee, medical_type_name) VALUES (1, ?, ?, ?)", code, fee, "처치 " + code);
        return jdbc.queryForObject("SELECT medical_type_id FROM medical_type WHERE medical_type_code = ?", Long.class, code);
    }

    private List<String> fees(Long treatmentId) {
        return jdbc.queryForList("SELECT CONCAT_WS(':', medical_type_id, medical_fee_amount, quantity) FROM medical_fee WHERE treatment_id = ? "
                + "ORDER BY medical_fee_id", String.class, treatmentId);
    }

    private static NonPaymentItemHospDtlResponse price(String code, String hospital, long amount) {
        NonPaymentItemHospDtlResponse.NonPaymentItemHospDtlItem item = new NonPaymentItemHospDtlResponse.NonPaymentItemHospDtlItem();
        item.setNpayCd(code);
        item.setYadmNm(hospital);
        item.setCurAmt(amount);
        NonPaymentItemHospDtlResponse.ItemsWrapper items = new NonPaymentItemHospDtlResponse.ItemsWrapper();
        items.setItem(List.of(item));
        NonPaymentItemHospDtlResponse.ResponseBody body = new NonPaymentItemHospDtlResponse.ResponseBody();
        body.setItems(items);
        NonPaymentItemHospDtlResponse response = new NonPaymentItemHospDtlResponse();
        response.setBody(body);
        return response;
    }
}
