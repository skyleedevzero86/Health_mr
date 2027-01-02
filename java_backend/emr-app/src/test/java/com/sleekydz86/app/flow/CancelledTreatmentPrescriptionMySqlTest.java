package com.sleekydz86.app.flow;

import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.testsupport.EnabledOnMySqlTarget;
import com.sleekydz86.emrclinical.prescription.dto.PrescriptionCreateRequest;
import com.sleekydz86.emrclinical.prescription.dto.PrescriptionItemCreateRequest;
import com.sleekydz86.emrclinical.prescription.dto.PrescriptionUpdateRequest;
import com.sleekydz86.emrclinical.prescription.service.PrescriptionService;
import com.sleekydz86.emrclinical.treatment.dto.TreatmentCompleteRequest;
import com.sleekydz86.emrclinical.types.PrescriptionType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

@EnabledOnMySqlTarget
class CancelledTreatmentPrescriptionMySqlTest extends ConsistencyMySqlTestSupport {

    private static final String CANCELLED = "취소된 진료";

    @Autowired
    private PrescriptionService prescriptionService;

    @Test
    @DisplayName("확정한 처방이 있는 진료를 취소하면 조제가 거절되고 상태와 조제 기록이 그대로다")
    void prescribedOfCancelledTreatmentIsNotDispensed() {
        // given
        Long treatmentId = treatment(patient());
        Long prescriptionId = prescription(treatmentId);
        prescriptionService.prescribePrescription(prescriptionId);
        treatmentService.cancelTreatment(doctor(), treatmentId, "환자 요청");

        // when
        Throwable thrown = catchThrowable(() -> prescriptionService.dispensePrescription(doctor(), prescriptionId));

        // then
        assertThat(thrown).isInstanceOf(BusinessException.class).hasMessageContaining(CANCELLED);
        assertThat(status(prescriptionId)).isEqualTo("PRESCRIBED");
        assertThat(dispenseRecords(prescriptionId)).isZero();
    }

    @Test
    @DisplayName("취소된 진료에서는 대기 처방을 확정하거나 새 처방을 넣을 수 없고 남은 처방의 취소는 된다")
    void cancelledTreatmentAllowsOnlyCancellation() {
        // given
        Long treatmentId = treatment(patient());
        Long prescriptionId = prescription(treatmentId);
        treatmentService.cancelTreatment(doctor(), treatmentId, "환자 요청");

        // when
        Throwable prescribe = catchThrowable(() -> prescriptionService.prescribePrescription(prescriptionId));
        Throwable register = catchThrowable(() -> prescription(treatmentId));
        String kept = status(prescriptionId);
        prescriptionService.cancelPrescription(7L, prescriptionId, "진료 취소");

        // then
        assertThat(prescribe).isInstanceOf(BusinessException.class).hasMessageContaining(CANCELLED);
        assertThat(register).isInstanceOf(BusinessException.class).hasMessageContaining(CANCELLED);
        assertThat(kept).isEqualTo("PENDING");
        assertThat(status(prescriptionId)).isEqualTo("CANCELLED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM prescription WHERE treatment_id = ?", Long.class, treatmentId)).isEqualTo(1);
    }

    @Test
    @DisplayName("진행 중이거나 완료된 진료의 처방은 그대로 확정하고 조제할 수 있다")
    void openAndCompletedTreatmentsAreNotBlocked() {
        // given
        Long treatmentId = treatment(patient());
        treatmentService.startTreatment(treatmentId);
        Long prescriptionId = prescription(treatmentId);
        prescriptionService.prescribePrescription(prescriptionId);
        TreatmentCompleteRequest complete = new TreatmentCompleteRequest();
        complete.setComment("경과 양호");
        complete.setRevisionNo(0);
        treatmentService.completeTreatment(doctor(), treatmentId, complete);

        // when
        prescriptionService.dispensePrescription(doctor(), prescriptionId);

        // then
        assertThat(status(prescriptionId)).isEqualTo("DISPENSED");
        assertThat(dispenseRecords(prescriptionId)).isEqualTo(1);
    }

    @Test
    @DisplayName("진료 취소가 아직 저장되는 중에 들어온 조제는 기다렸다가 거절된다")
    void dispenseWaitsForOpenCancellation() throws Exception {
        // given
        Long doctor = doctor();
        Long treatmentId = treatment(patient());
        Long prescriptionId = prescription(treatmentId);
        prescriptionService.prescribePrescription(prescriptionId);

        // when
        Throwable thrown = whileOpen(() -> treatmentService.cancelTreatment(doctor, treatmentId, "환자 요청"),
                () -> prescriptionService.dispensePrescription(doctor, prescriptionId));

        // then
        assertThat(thrown).isInstanceOf(BusinessException.class).hasMessageContaining(CANCELLED);
        assertThat(status(prescriptionId)).isEqualTo("PRESCRIBED");
    }

    @Test
    @DisplayName("진료 취소가 아직 저장되는 중에 들어온 새 처방도 기다렸다가 거절되고 남지 않는다")
    void registrationWaitsForOpenCancellation() throws Exception {
        // given
        Long doctor = doctor();
        Long treatmentId = treatment(patient());

        // when
        Throwable thrown = whileOpen(() -> treatmentService.cancelTreatment(doctor, treatmentId, "환자 요청"),
                () -> prescription(treatmentId));

        // then
        assertThat(thrown).isInstanceOf(BusinessException.class).hasMessageContaining(CANCELLED);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM prescription WHERE treatment_id = ?", Long.class, treatmentId)).isZero();
    }

    @Test
    @DisplayName("확정이 저장되는 중에 들어온 수정은 거절되고 확정 상태와 약이 되돌아가지 않는다")
    void updateDoesNotRevertOpenConfirmation() throws Exception {
        // given
        Long prescriptionId = prescription(treatment(patient()));
        PrescriptionUpdateRequest request = new PrescriptionUpdateRequest();
        request.setPrescriptionMemo("용량 조정");
        request.setPrescriptionItems(List.of(item("이부프로펜정")));

        // when
        Throwable thrown = whileOpen(() -> prescriptionService.prescribePrescription(prescriptionId),
                () -> prescriptionService.updatePrescription(prescriptionId, request));

        // then
        assertThat(thrown).isInstanceOf(BusinessException.class);
        assertThat(status(prescriptionId)).isEqualTo("PRESCRIBED");
        assertThat(drugs(prescriptionId)).containsExactly("아세트아미노펜정");
    }

    @Test
    @DisplayName("수정이 저장되는 중에 들어온 확정은 기다렸다가 새로 바뀐 약을 확정했다고 답한다")
    void confirmationAnswersWithDrugsChangedMeanwhile() throws Exception {
        // given
        Long prescriptionId = prescription(treatment(patient()));
        PrescriptionUpdateRequest request = new PrescriptionUpdateRequest();
        request.setPrescriptionItems(List.of(item("이부프로펜정")));
        List<String> answered = new ArrayList<>();

        // when
        Throwable thrown = whileOpen(() -> prescriptionService.updatePrescription(prescriptionId, request),
                () -> prescriptionService.prescribePrescription(prescriptionId).getPrescriptionItems()
                        .forEach(confirmed -> answered.add(confirmed.getDrugName())));

        // then
        assertThat(thrown).isNull();
        assertThat(status(prescriptionId)).isEqualTo("PRESCRIBED");
        assertThat(answered).containsExactly("이부프로펜정");
        assertThat(drugs(prescriptionId)).containsExactly("이부프로펜정");
    }

    @Test
    @DisplayName("대기 처방의 메모와 약은 그대로 고칠 수 있다")
    void pendingPrescriptionIsStillEditable() {
        // given
        Long prescriptionId = prescription(treatment(patient()));
        PrescriptionUpdateRequest request = new PrescriptionUpdateRequest();
        request.setPrescriptionMemo("용량 조정");
        request.setPrescriptionItems(List.of(item("이부프로펜정")));

        // when
        prescriptionService.updatePrescription(prescriptionId, request);

        // then
        assertThat(status(prescriptionId)).isEqualTo("PENDING");
        assertThat(drugs(prescriptionId)).containsExactly("이부프로펜정");
        assertThat(jdbc.queryForObject("SELECT prescription_memo FROM prescription WHERE prescription_id = ?", String.class, prescriptionId))
                .isEqualTo("용량 조정");
    }

    @Test
    @DisplayName("다른 병원에서는 처방의 확정과 수정과 조제가 모두 찾을 수 없음으로 끝난다")
    void otherInstitutionCannotReachPrescription() {
        // given
        Long prescriptionId = prescription(treatment(patient()));
        PrescriptionUpdateRequest request = new PrescriptionUpdateRequest();
        request.setPrescriptionMemo("용량 조정");
        enter(OTHER);
        Long foreigner = doctor();

        // when
        List<Throwable> thrown = List.of(catchThrowable(() -> prescriptionService.prescribePrescription(prescriptionId)),
                catchThrowable(() -> prescriptionService.updatePrescription(prescriptionId, request)),
                catchThrowable(() -> prescriptionService.dispensePrescription(foreigner, prescriptionId)));

        // then
        assertThat(thrown).allSatisfy(error -> assertThat(error).isInstanceOf(NotFoundException.class));
        assertThat(status(prescriptionId)).isEqualTo("PENDING");
    }

    private Long prescription(Long treatmentId) {
        PrescriptionCreateRequest request = new PrescriptionCreateRequest();
        request.setTreatmentId(treatmentId);
        request.setPatientNo(jdbc.queryForObject("SELECT patient_no FROM treatments WHERE treatment_id = ?", Long.class, treatmentId));
        request.setPrescriptionDocId(doctor());
        request.setPrescriptionType(PrescriptionType.OUTPATIENT);
        request.setPrescriptionItems(List.of(item("아세트아미노펜정")));
        return prescriptionService.registerPrescription(request).getPrescriptionId();
    }

    private static PrescriptionItemCreateRequest item(String name) {
        PrescriptionItemCreateRequest item = new PrescriptionItemCreateRequest();
        item.setDrugCode("642100100");
        item.setDrugName(name);
        item.setDosage("식후 30분");
        item.setDose("1정");
        item.setFrequency(3);
        item.setDays(3);
        item.setTotalQuantity(9);
        item.setUnit("정");
        return item;
    }

    private String status(Long prescriptionId) {
        return jdbc.queryForObject("SELECT prescription_status FROM prescription WHERE prescription_id = ?", String.class, prescriptionId);
    }

    private List<String> drugs(Long prescriptionId) {
        return jdbc.queryForList("SELECT drug_name FROM prescription_item WHERE prescription_id = ?", String.class, prescriptionId);
    }

    private Long dispenseRecords(Long prescriptionId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE entity_type = 'Prescription' AND entity_id = ? AND action_type = 'UPDATE'",
                Long.class, String.valueOf(prescriptionId));
    }
}
