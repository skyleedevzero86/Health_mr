package com.sleekydz86.care.signeddocument.service;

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
import com.sleekydz86.domain.user.service.ProfessionalLicenseQuery;
import com.sleekydz86.emrclinical.diagnosis.entity.DiagnosisCertificateEntity;
import com.sleekydz86.emrclinical.diagnosis.entity.DiagnosisCertificateEntity.CertificateStatus;
import com.sleekydz86.emrclinical.diagnosis.service.DiagnosisCertificateService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class CertificatePaperSource implements PaperSource {

    private final DiagnosisCertificateService certificateService;
    private final InstitutionService institutionService;
    private final ProfessionalLicenseQuery licenseQuery;

    @Override
    public SignedDocumentKind kind() {
        return SignedDocumentKind.CERTIFICATE;
    }

    @Override
    public void lock(Long sourceId) {
        certificateService.lock(sourceId);
    }

    @Override
    public PaperDraft draft(Long sourceId) {
        DiagnosisCertificateEntity certificate = certificateService.findById(sourceId);
        PatientEntity patient = certificate.getPatient();
        UserEntity doctor = certificate.getDoctor();
        ProfessionalLicenseQuery.License license = licenseQuery.usable(doctor.getId());
        InstitutionEntity hospital = institutionService.getInstitutionEntityByCode(TenantContext.requireTenantId());
        PaperSheet sheet = new PaperSheet("진단서", certificate.getCertificateNumber(), PaperSheet.Style.OPINION, List.of(
                new PaperSheet.Grid(List.of(145, 185, 145, 185, 145, 195), List.of(
                        List.of(Cell.label("발급번호"), Cell.value(certificate.getCertificateNumber()).across(2),
                                Cell.label("환자번호"), Cell.value(String.valueOf(patient.getPatientNoValue())).across(2)),
                        List.of(Cell.label("환 자 명"), Cell.value(patient.getPatientName()),
                                Cell.label("생년월일"), Cell.value(PaperText.day(patient.getPatientBirth())),
                                Cell.label("성     별"), Cell.value(PaperText.gender(patient))),
                        List.of(Cell.label("주     소"), Cell.value(DataMaskingUtil.maskAddress(patient.getPatientAddress())).across(5)),
                        List.of(Cell.label("병     명"), Cell.value(certificate.getDiagnosisName()).across(3),
                                Cell.label("질병분류기호"), Cell.value(certificate.getKcdCode().getCode())),
                        List.of(Cell.label("진 단 일"), Cell.value(PaperText.day(certificate.getDiagnosisDate())),
                                Cell.label("용     도"), Cell.value(certificate.getPurpose()).across(3)))),
                new PaperSheet.Section("치료 내용과\n향후 소견", certificate.getClinicalFindings(), true, 260),
                new PaperSheet.Grid(List.of(60, 12, 28), List.of(
                        List.of(Cell.plain("위와 같이 진단합니다.", Align.LEFT).across(3)),
                        List.of(Cell.plain("발급 일시", Align.RIGHT), Cell.issued(Align.LEFT).across(2)),
                        List.of(Cell.plain("", Align.LEFT), Cell.plain("담당의", Align.RIGHT), Cell.signature(doctor.getName())))),
                new PaperSheet.Grid(List.of(145, 185, 145, 185, 145, 195), List.of(
                        List.of(Cell.label("병 원 명"), Cell.value(hospital.getInstitutionName()),
                                Cell.label("전화번호"), Cell.value(hospital.getInstitutionTel()), Cell.label("면허번호"),
                                Cell.value(license.number() == null ? "" : license.number() + " 호")),
                        List.of(Cell.label("주     소"), Cell.value(hospital.getInstitutionAddress()).across(5))))),
                new PaperSheet.Signer(doctor.getName(), license.number(), hospital.getInstitutionName(),
                        hospital.getInstitutionAddress(), hospital.getInstitutionTel()));
        return new PaperDraft(doctor.getId(), patient.getPatientNoValue(), sheet,
                certificate.getStatus() == CertificateStatus.REVOKED ? List.of("폐기한 진단서는 발급할 수 없습니다.") : List.of());
    }
}
