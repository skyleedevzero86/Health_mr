package com.sleekydz86.care.signeddocument.service;

import com.sleekydz86.care.signeddocument.entity.SignedDocumentKind;
import com.sleekydz86.core.file.document.DocumentColumn;
import com.sleekydz86.core.file.document.DocumentColumn.Align;
import com.sleekydz86.core.file.document.PaperSheet;
import com.sleekydz86.core.file.document.PaperSheet.Cell;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.institution.entity.InstitutionEntity;
import com.sleekydz86.domain.institution.service.InstitutionService;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.service.ProfessionalLicenseQuery;
import com.sleekydz86.emrclinical.prescription.entity.PrescriptionEntity;
import com.sleekydz86.emrclinical.prescription.entity.PrescriptionItemEntity;
import com.sleekydz86.emrclinical.prescription.service.PrescriptionService;
import com.sleekydz86.emrclinical.types.PrescriptionStatus;
import com.sleekydz86.emrclinical.types.PrescriptionType;
import com.sleekydz86.emrclinical.types.TreatmentStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

@Component
@RequiredArgsConstructor
public class PrescriptionPaperSource implements PaperSource {

    private static final List<DocumentColumn> COLUMNS = List.of(
            DocumentColumn.left("처방 의약품의 명칭", 48), DocumentColumn.right("1회\n투약량", 11),
            DocumentColumn.right("1일\n투여횟수", 10), DocumentColumn.right("총\n투약일수", 10),
            DocumentColumn.left("용법", 21));
    private static final int DRUG_ROWS = 9;

    private final PrescriptionService prescriptionService;
    private final InstitutionService institutionService;
    private final ProfessionalLicenseQuery licenseQuery;

    @Override
    public SignedDocumentKind kind() {
        return SignedDocumentKind.PRESCRIPTION;
    }

    @Override
    public void lock(Long sourceId) {
        prescriptionService.lockWithTreatment(sourceId);
    }

    @Override
    public PaperDraft draft(Long sourceId) {
        PrescriptionEntity prescription = prescriptionService.getPrescriptionById(sourceId);
        UserEntity doctor = prescription.getPrescriptionDoc();
        ProfessionalLicenseQuery.License license = licenseQuery.usable(doctor.getId());
        InstitutionEntity hospital = institutionService.getInstitutionEntityByCode(TenantContext.requireTenantId());
        List<String> problems = new ArrayList<>();
        if (prescription.getPrescriptionStatus() != PrescriptionStatus.PRESCRIBED
                && prescription.getPrescriptionStatus() != PrescriptionStatus.DISPENSED) {
            problems.add("확정한 처방만 정식으로 발급할 수 있습니다.");
        }
        if (prescription.getTreatmentEntity().getTreatmentStatus() == TreatmentStatus.CANCELLED) {
            problems.add("취소된 진료의 처방전은 발급할 수 없습니다.");
        }
        PatientEntity patient = prescription.getPatientEntity();
        String number = prescription.getPrescriptionDate().toLocalDate() + " 제 " + sourceId + " 호";
        PaperSheet sheet = new PaperSheet("처방전", number, PaperSheet.Style.PRESCRIPTION, List.of(
                new PaperSheet.Grid(List.of(70, 30), List.of(List.of(
                        Cell.plain("□ 의료보험  □ 의료급여  □ 산재보험  □ 자동차보험  □ 기타(          )", Align.LEFT),
                        Cell.plain("[약국제출용]", Align.RIGHT)))),
                new PaperSheet.Grid(List.of(6, 14, 28, 6, 14, 32), List.of(
                        List.of(Cell.label("교부번호").across(2), Cell.value(number),
                                Cell.label("의\n료\n기\n관").down(5), Cell.label("명칭"), Cell.value(hospital.getInstitutionName())),
                        List.of(Cell.label("환\n자").down(3), Cell.label("성명"), Cell.value(patient.getPatientName()),
                                Cell.label("요양기관번호"), Cell.value("")),
                        List.of(Cell.label("주민등록번호"), Cell.value(PaperText.rrnFront(patient)),
                                Cell.label("전화번호"), Cell.value(hospital.getInstitutionTel())),
                        List.of(Cell.label("환자번호"), Cell.value(String.valueOf(patient.getPatientNoValue())),
                                Cell.label("팩스번호"), Cell.value("")),
                        List.of(Cell.label("구분").across(2), Cell.value(type(prescription.getPrescriptionType())),
                                Cell.label("e-mail 주소"), Cell.value(hospital.getInstitutionEmail())),
                        List.of(Cell.label("질병분류기호").across(2), Cell.value(""),
                                Cell.label("처방의료인의 성명").across(2), Cell.signature(doctor.getName())),
                        List.of(Cell.label("의료기관 주소").across(2), Cell.value(hospital.getInstitutionAddress()),
                                Cell.label("면허종별 면허번호").across(2), Cell.value(license.kind().getTitle() + "  제 "
                                        + (license.number() == null ? "        " : license.number()) + " 호")))),
                PaperSheet.Grid.line(Cell.plain("※ 환자의 요구가 있는 때에는 질병분류기호를 기재하지 아니합니다.", Align.LEFT)),
                new PaperSheet.Table(COLUMNS, prescription.getPrescriptionItems().stream()
                        .sorted(Comparator.comparing(PrescriptionItemEntity::getPrescriptionItemId))
                        .map(PrescriptionPaperSource::row).toList(), DRUG_ROWS),
                new PaperSheet.Grid(List.of(1), List.of(
                        List.of(Cell.label("주사제 처방내역 (원내조제 □  원외처방 □)")), List.of(Cell.value("")))),
                new PaperSheet.Section("조제 시 참고사항", prescription.getPrescriptionMemo(), false, 30),
                new PaperSheet.Grid(List.of(14, 40, 46), List.of(List.of(Cell.label("사용기간"),
                        Cell.value("교부일로부터 (            ) 일간"), Cell.value("사용기간 내에 약국에 제출하여야 합니다.")))),
                new PaperSheet.Grid(List.of(6, 18, 34, 42), List.of(
                        List.of(Cell.label("의약품 조제내역").across(4)),
                        List.of(Cell.label("조\n제\n내\n역").down(4), Cell.label("조제기관의 명칭"), Cell.value(""),
                                Cell.label("처방의 변경 수정 확인 대체 시 그 내용 등")),
                        List.of(Cell.label("조제약사 성명"), Cell.value("                    (서명 또는 날인)"), Cell.value("").down(3)),
                        List.of(Cell.label("조제량"), Cell.value("")),
                        List.of(Cell.label("조제 연월일"), Cell.value("")))),
                new PaperSheet.Grid(List.of(12, 88), List.of(List.of(Cell.plain("발급 일시", Align.LEFT), Cell.issued(Align.LEFT))))),
                new PaperSheet.Signer(doctor.getName(), license.number(), hospital.getInstitutionName(),
                        hospital.getInstitutionAddress(), hospital.getInstitutionTel()));
        return new PaperDraft(doctor.getId(), prescription.getPatientEntity().getPatientNoValue(), sheet, problems);
    }

    private static List<String> row(PrescriptionItemEntity item) {
        String note = item.getSpecialNote();
        String name = item.getDrugCode() + "  " + item.getDrugName();
        return List.of(note == null || note.isBlank() ? name : name + "\n" + note,
                item.getDose() + " " + item.getUnit(), String.valueOf(item.getFrequency()),
                String.valueOf(item.getDays()), item.getDosage());
    }

    private static String type(PrescriptionType type) {
        return switch (type) {
            case OUTPATIENT -> "외래";
            case INPATIENT -> "입원";
            case EMERGENCY -> "응급";
        };
    }
}
