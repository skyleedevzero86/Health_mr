package com.sleekydz86.care.signeddocument.service;

import com.sleekydz86.care.signeddocument.entity.SignedDocumentKind;
import com.sleekydz86.care.visitconfirmation.entity.VisitConfirmationEntity;
import com.sleekydz86.care.visitconfirmation.repository.VisitConfirmationRepository;
import com.sleekydz86.care.visitconfirmation.service.VisitConfirmationService;
import com.sleekydz86.core.file.document.DocumentColumn.Align;
import com.sleekydz86.core.file.document.DocumentColumn;
import com.sleekydz86.core.file.document.PaperSheet.Cell;
import com.sleekydz86.core.file.document.PaperSheet;
import com.sleekydz86.core.security.masking.util.DataMaskingUtil;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.institution.entity.InstitutionEntity;
import com.sleekydz86.domain.institution.service.InstitutionService;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.domain.patient.service.PatientService;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.service.ProfessionalLicenseQuery;
import com.sleekydz86.domain.user.service.UserMembershipQuery;
import com.sleekydz86.emrclinical.treatment.entity.TreatmentEntity;
import com.sleekydz86.emrclinical.treatment.service.TreatmentService;
import com.sleekydz86.emrclinical.types.TreatmentType;
import java.util.List;
import java.util.stream.IntStream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class VisitConfirmationPaperSource implements PaperSource {

    private final VisitConfirmationRepository confirmationRepository;
    private final TreatmentService treatmentService;
    private final PatientService patientService;
    private final InstitutionService institutionService;
    private final UserMembershipQuery membershipQuery;
    private final ProfessionalLicenseQuery licenseQuery;

    @Override
    public SignedDocumentKind kind() {
        return SignedDocumentKind.VISIT_CONFIRMATION;
    }

    @Override
    public void lock(Long sourceId) {
        visits(find(sourceId)).stream().map(TreatmentEntity::getTreatmentId).sorted().forEach(treatmentService::lockStatus);
        confirmationRepository.lockConfirmation(sourceId, TenantContext.requireTenantId())
                .orElseThrow(VisitConfirmationService::notFound);
    }

    @Override
    public PaperDraft draft(Long sourceId) {
        VisitConfirmationEntity confirmation = find(sourceId);
        List<TreatmentEntity> visits = visits(confirmation);
        PatientEntity patient = patientService.getPatientInInstitution(confirmation.getPatientNo());
        UserEntity doctor = membershipQuery.requireMember(confirmation.getDoctorId());
        ProfessionalLicenseQuery.License license = licenseQuery.usable(doctor.getId());
        InstitutionEntity hospital = institutionService.getInstitutionEntityByCode(TenantContext.requireTenantId());
        PaperSheet sheet = new PaperSheet("진료확인서", confirmation.getCreatedAt().toLocalDate() + " 제 " + sourceId + " 호",
                PaperSheet.Style.OPINION, List.of(
                new PaperSheet.Grid(List.of(145, 185, 145, 185, 145, 195), List.of(
                        List.of(Cell.label("환자번호"), Cell.value(String.valueOf(patient.getPatientNoValue())),
                                Cell.label("성     명"), Cell.value(patient.getPatientName()),
                                Cell.label("성     별"), Cell.value(PaperText.gender(patient))),
                        List.of(Cell.label("주민등록번호"), Cell.value(PaperText.rrnFront(patient)).across(2),
                                Cell.label("담당의사"), Cell.value(doctor.getName()).across(2)),
                        List.of(Cell.label("주     소"), Cell.value(DataMaskingUtil.maskAddress(patient.getPatientAddress())).across(5)),
                        List.of(Cell.label("진료기간"),
                                Cell.value(PaperText.period(confirmation.getVisitFrom(), confirmation.getVisitTo())).across(3),
                                Cell.label("진료횟수"), Cell.value(visits.size() + "회")),
                        List.of(Cell.label("용     도"), Cell.value(confirmation.getPurpose()).across(5)))),
                new PaperSheet.Table(List.of(DocumentColumn.center("번호", 10), DocumentColumn.center("실제 진료일", 35),
                        DocumentColumn.center("구분", 20), DocumentColumn.center("진료과", 35)),
                        IntStream.range(0, visits.size()).mapToObj(i -> List.of(String.valueOf(i + 1),
                                PaperText.day(visits.get(i).getTreatmentDate().toLocalDate()), type(visits.get(i).getTreatmentType()),
                                visits.get(i).getDepartmentEntity() == null ? "" : visits.get(i).getDepartmentEntity().getName())).toList(), 8),
                new PaperSheet.Grid(List.of(60, 12, 28), List.of(
                        List.of(Cell.plain("위와 같이 진료 받았음을 확인합니다.", Align.LEFT).across(3)),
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
        return new PaperDraft(confirmation.getDoctorId(), confirmation.getPatientNo(), sheet,
                visits.isEmpty() ? List.of("이 기간에 담당 의사가 진료를 마친 기록이 없습니다.") : List.of());
    }

    private VisitConfirmationEntity find(Long sourceId) {
        return confirmationRepository.findByConfirmationIdAndInttCd(sourceId, TenantContext.requireTenantId())
                .orElseThrow(VisitConfirmationService::notFound);
    }

    private List<TreatmentEntity> visits(VisitConfirmationEntity confirmation) {
        return treatmentService.completedVisits(confirmation.getPatientNo(), confirmation.getDoctorId(),
                confirmation.getVisitFrom(), confirmation.getVisitTo());
    }

    private static String type(TreatmentType type) {
        return switch (type) {
            case OUTPATIENT -> "외래";
            case INPATIENT -> "입원";
            case EMERGENCY -> "응급";
        };
    }
}
