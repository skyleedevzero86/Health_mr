package com.sleekydz86.care.signeddocument.service;

import com.sleekydz86.care.signeddocument.entity.SignedDocumentKind;
import com.sleekydz86.core.file.document.DocumentColumn.Align;
import com.sleekydz86.core.file.document.DocumentColumn;
import com.sleekydz86.core.file.document.PaperSheet.Cell;
import com.sleekydz86.core.file.document.PaperSheet;
import com.sleekydz86.core.security.masking.util.DataMaskingUtil;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.institution.entity.InstitutionEntity;
import com.sleekydz86.domain.institution.service.InstitutionService;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.service.ProfessionalLicenseQuery;
import com.sleekydz86.domain.user.service.UserMembershipQuery;
import com.sleekydz86.emrclinical.treatment.entity.TreatmentEntity;
import com.sleekydz86.emrclinical.treatment.service.TreatmentService;
import com.sleekydz86.emrclinical.types.TreatmentStatus;
import com.sleekydz86.support.examination.entity.ExaminationResultEntity;
import com.sleekydz86.support.examination.journal.service.ConfirmedResultQuery;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class ExamResultPaperSource implements PaperSource {

    private final ConfirmedResultQuery resultQuery;
    private final TreatmentService treatmentService;
    private final InstitutionService institutionService;
    private final UserMembershipQuery membershipQuery;
    private final ProfessionalLicenseQuery licenseQuery;

    @Override
    public SignedDocumentKind kind() {
        return SignedDocumentKind.EXAM_RESULT;
    }

    @Override
    public void lock(Long sourceId) {
        treatmentService.lockStatus(sourceId);
    }

    @Override
    public PaperDraft draft(Long sourceId) {
        TreatmentEntity treatment = treatmentService.getTreatmentById(sourceId);
        List<ExaminationResultEntity> results = resultQuery.of(sourceId);
        PatientEntity patient = treatment.getPatientEntity();
        UserEntity doctor = treatment.getTreatmentDoc();
        ProfessionalLicenseQuery.License license = licenseQuery.usable(doctor.getId());
        InstitutionEntity hospital = institutionService.getInstitutionEntityByCode(TenantContext.requireTenantId());
        Map<Long, String> names = membershipQuery.findAllById(results.stream().map(ExaminationResultEntity::getConfirmedBy)
                .distinct().toList()).stream().collect(Collectors.toMap(UserEntity::getId, UserEntity::getName));
        PaperSheet sheet = new PaperSheet("검사결과지", "진료 " + sourceId, PaperSheet.Style.STATEMENT, List.of(
                new PaperSheet.Grid(List.of(145, 185, 145, 185, 145, 195), List.of(
                        List.of(Cell.label("등록번호"), Cell.value(String.valueOf(patient.getPatientNoValue())),
                                Cell.label("성     명"), Cell.value(patient.getPatientName()),
                                Cell.label("주민번호"), Cell.value(PaperText.rrnFront(patient))),
                        List.of(Cell.label("의 뢰 과"), Cell.value(treatment.getDepartmentEntity() == null ? ""
                                        : treatment.getDepartmentEntity().getName()),
                                Cell.label("의뢰의사"), Cell.value(doctor.getName()),
                                Cell.label("진 료 일"), Cell.value(PaperText.day(treatment.getTreatmentDate().toLocalDate()))))),
                new PaperSheet.Table(List.of(DocumentColumn.center("검사일", 11), DocumentColumn.center("검사코드", 10),
                        DocumentColumn.left("검사항목", 17), DocumentColumn.left("결과", 23), DocumentColumn.center("단위", 8),
                        DocumentColumn.center("참고치", 11), DocumentColumn.center("정상 여부", 7), DocumentColumn.center("확정일", 7 + 4),
                        DocumentColumn.center("확정 의사", 9)),
                        results.stream().map(result -> List.of(String.valueOf(result.getExaminationDate()),
                                PaperText.kept(result.getExaminationEntity().getExaminationCode()),
                                result.getExaminationEntity().getExaminationName(), result.getExaminationResult(),
                                PaperText.kept(result.getResultUnit()), PaperText.kept(result.getReferenceRange()),
                                result.getExaminationNormal() == null ? PaperText.MISSING : result.getExaminationNormal() ? "정상" : "이상",
                                String.valueOf(result.getConfirmedAt().toLocalDate()),
                                names.getOrDefault(result.getConfirmedBy(), ""))).toList(), 10),
                new PaperSheet.Section("안내", "정상 여부는 의료진이 입력한 값이며 참고치로 자동 계산하지 않습니다. 미제공은 저장된 값이 없다는 뜻입니다.", false, 24),
                new PaperSheet.Grid(List.of(60, 12, 28), List.of(
                        List.of(Cell.plain("확정한 검사 결과를 위와 같이 알려드립니다.", Align.LEFT).across(3)),
                        List.of(Cell.plain("발급 일시", Align.RIGHT), Cell.issued(Align.LEFT).across(2)),
                        List.of(Cell.plain("", Align.LEFT), Cell.plain("담당의", Align.RIGHT), Cell.signature(doctor.getName())))),
                new PaperSheet.Grid(List.of(145, 185, 145, 185, 145, 195), List.of(
                        List.of(Cell.label("병 원 명"), Cell.value(hospital.getInstitutionName()),
                                Cell.label("전화번호"), Cell.value(hospital.getInstitutionTel()), Cell.label("면허번호"),
                                Cell.value(license.number() == null ? "" : license.number() + " 호")),
                        List.of(Cell.label("주     소"), Cell.value(hospital.getInstitutionAddress()).across(3),
                                Cell.label("병원 직인"), Cell.value(""))))),
                new PaperSheet.Signer(doctor.getName(), license.number(), hospital.getInstitutionName(),
                        hospital.getInstitutionAddress(), hospital.getInstitutionTel()));
        List<String> problems = new ArrayList<>();
        if (treatment.getTreatmentStatus() == TreatmentStatus.CANCELLED) {
            problems.add("취소된 진료의 검사결과지는 발급할 수 없습니다.");
        }
        if (results.isEmpty()) {
            problems.add("확정한 검사 결과가 없습니다. 결과를 먼저 확정해 주세요.");
        }
        return new PaperDraft(doctor.getId(), patient.getPatientNoValue(), sheet, problems);
    }
}
