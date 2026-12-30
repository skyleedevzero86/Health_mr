package com.sleekydz86.care.signeddocument.service;

import com.sleekydz86.care.opinion.entity.DiagnosisKind;
import com.sleekydz86.care.opinion.entity.MedicalOpinionEntity;
import com.sleekydz86.care.opinion.repository.MedicalOpinionRepository;
import com.sleekydz86.care.opinion.service.MedicalOpinionService;
import com.sleekydz86.care.signeddocument.entity.SignedDocumentKind;
import com.sleekydz86.core.file.document.DocumentColumn.Align;
import com.sleekydz86.core.file.document.PaperSheet;
import com.sleekydz86.core.file.document.PaperSheet.Cell;
import com.sleekydz86.core.security.masking.util.DataMaskingUtil;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.institution.entity.InstitutionEntity;
import com.sleekydz86.domain.institution.service.InstitutionService;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.service.UserMembershipQuery;
import com.sleekydz86.domain.user.service.ProfessionalLicenseQuery;
import com.sleekydz86.emrclinical.treatment.entity.TreatmentEntity;
import com.sleekydz86.emrclinical.treatment.service.TreatmentService;
import com.sleekydz86.emrclinical.types.TreatmentStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

@Component
@RequiredArgsConstructor
public class OpinionPaperSource implements PaperSource {

    private final MedicalOpinionRepository opinionRepository;
    private final TreatmentService treatmentService;
    private final InstitutionService institutionService;
    private final ProfessionalLicenseQuery licenseQuery;
    private final UserMembershipQuery membershipQuery;

    @Override
    public SignedDocumentKind kind() {
        return SignedDocumentKind.OPINION;
    }

    @Override
    public void lock(Long sourceId) {
        String institution = TenantContext.requireTenantId();
        treatmentService.lockStatus(opinionRepository.findTreatmentId(sourceId, institution)
                .orElseThrow(MedicalOpinionService::notFound));
        opinionRepository.lockOpinion(sourceId, institution).orElseThrow(MedicalOpinionService::notFound);
    }

    @Override
    public PaperDraft draft(Long sourceId) {
        String institution = TenantContext.requireTenantId();
        MedicalOpinionEntity opinion = opinionRepository.findByOpinionIdAndInttCd(sourceId, institution)
                .orElseThrow(MedicalOpinionService::notFound);
        TreatmentEntity treatment = treatmentService.getTreatmentById(opinion.getTreatmentId());
        UserEntity doctor = membershipQuery.requireMember(opinion.getDoctorId());
        ProfessionalLicenseQuery.License license = licenseQuery.usable(doctor.getId());
        InstitutionEntity hospital = institutionService.getInstitutionEntityByCode(institution);
        PatientEntity patient = treatment.getPatientEntity();
        PaperSheet sheet = new PaperSheet("의사소견서", opinion.getCreatedAt().toLocalDate() + " 제 " + sourceId + " 호",
                PaperSheet.Style.OPINION, List.of(
                new PaperSheet.Grid(List.of(145, 185, 145, 185, 145, 195), List.of(
                        List.of(Cell.label("환 자 명"), Cell.value(patient.getPatientName()),
                                Cell.label("생년월일"), Cell.value(PaperText.day(patient.getPatientBirth())),
                                Cell.label("성     별"), Cell.value(PaperText.gender(patient))),
                        List.of(Cell.label("주     소"), Cell.value(DataMaskingUtil.maskAddress(patient.getPatientAddress())).across(5)),
                        List.of(Cell.label("진 료 과"), Cell.value(treatment.getDepartmentEntity() == null ? ""
                                        : treatment.getDepartmentEntity().getName()),
                                Cell.label("작 성 자"), Cell.value(doctor.getName()),
                                Cell.label("작 성 일"), Cell.value(PaperText.day(opinion.getUpdatedAt().toLocalDate()))),
                        List.of(Cell.label("병     명\n" + PaperText.check(opinion.getDiagnosisKind() == DiagnosisKind.CLINICAL)
                                        + " 임상적\n" + PaperText.check(opinion.getDiagnosisKind() == DiagnosisKind.FINAL) + " 최   종").down(4),
                                Cell.value(opinion.getDiagnosis()).down(4), Cell.label("입원기간"),
                                Cell.value(PaperText.period(opinion.getAdmissionFrom(), opinion.getAdmissionTo())).across(3)),
                        List.of(Cell.label("통원기간"),
                                Cell.value(PaperText.period(opinion.getVisitFrom(), opinion.getVisitTo())).across(3)),
                        List.of(Cell.label("보조기명"), Cell.value(opinion.getDeviceName()).across(3)),
                        List.of(Cell.label("사용기간"),
                                Cell.value(PaperText.period(opinion.getDeviceFrom(), opinion.getDeviceTo())).across(3)),
                        List.of(Cell.label("발 병 일"), Cell.value(PaperText.day(opinion.getOnsetDate())),
                                Cell.label("제 출 처"), Cell.value(opinion.getSubmitTo()).across(3)))),
                new PaperSheet.Section("담 당 의\n소     견", opinion.getContent(), true, 190),
                new PaperSheet.Section("참고사항", opinion.getNote(), false, 60),
                new PaperSheet.Grid(List.of(60, 12, 28), List.of(
                        List.of(Cell.plain("", Align.LEFT).across(3)),
                        List.of(Cell.plain("발급 일시", Align.RIGHT), Cell.issued(Align.LEFT).across(2)),
                        List.of(Cell.plain("", Align.LEFT), Cell.plain("담당의", Align.RIGHT), Cell.signature(doctor.getName())))),
                new PaperSheet.Grid(List.of(145, 185, 145, 185, 145, 195), List.of(
                        List.of(Cell.label("병 원 명"), Cell.value(hospital.getInstitutionName()),
                                Cell.label("전화번호"), Cell.value(hospital.getInstitutionTel()), Cell.label("면허번호"),
                                Cell.value(license.number() == null ? "" : license.number() + " 호")),
                        List.of(Cell.label("주     소"), Cell.value(hospital.getInstitutionAddress()).across(5))))),
                new PaperSheet.Signer(doctor.getName(), license.number(), hospital.getInstitutionName(),
                        hospital.getInstitutionAddress(), hospital.getInstitutionTel()));
        List<String> problems = new ArrayList<>();
        if (treatment.getTreatmentStatus() == TreatmentStatus.CANCELLED) {
            problems.add("취소된 진료의 소견서는 발급할 수 없습니다.");
        }
        if (!treatment.getTreatmentDoc().getId().equals(opinion.getDoctorId())) {
            problems.add("담당 의사가 바뀐 진료입니다. 지금 담당 의사가 소견서를 새로 써야 합니다.");
        }
        return new PaperDraft(opinion.getDoctorId(), opinion.getPatientNo(), sheet, problems);
    }
}
