package com.sleekydz86.finance.contract.repository;

import com.sleekydz86.domain.common.repository.BaseRepository;
import com.sleekydz86.finance.contract.entity.ContractRelayEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import java.util.List;
import java.util.Optional;

@Repository
public interface ContractRelayRepository extends BaseRepository<ContractRelayEntity, Long> {

    @Query("SELECT cr FROM Contract_relay cr WHERE cr.patientEntity.patientNo.value = :patientNo")
    List<ContractRelayEntity> findByPatientEntity_PatientNo(@Param("patientNo") Long patientNo);

    List<ContractRelayEntity> findByContractEntity_ContractCode(Long contractCode);

    @Query("SELECT cr FROM Contract_relay cr "
            + "WHERE cr.patientEntity.patientNo.value = :patientNo AND cr.contractEntity.contractCode = :contractCode")
    Optional<ContractRelayEntity> findByPatientEntity_PatientNoAndContractEntity_ContractCode(
            @Param("patientNo") Long patientNo, @Param("contractCode") Long contractCode);

    List<ContractRelayEntity> findByIsActive(Boolean isActive);

    Page<ContractRelayEntity> findAll(Pageable pageable);

    @Query(value = "SELECT cr FROM Contract_relay cr WHERE cr.patientEntity.patientNo.value = :patientNo",
            countQuery = "SELECT COUNT(cr) FROM Contract_relay cr WHERE cr.patientEntity.patientNo.value = :patientNo")
    Page<ContractRelayEntity> findByPatientEntity_PatientNo(@Param("patientNo") Long patientNo, Pageable pageable);

    List<ContractRelayEntity> findAllByOrderByCreatedDateDesc();

    @Query("SELECT cr FROM Contract_relay cr " +
            "WHERE cr.patientEntity.patientNo.value = :patientNo AND cr.isActive = true")
    List<ContractRelayEntity> findActiveContractRelaysByPatientNo(@Param("patientNo") Long patientNo);
}
