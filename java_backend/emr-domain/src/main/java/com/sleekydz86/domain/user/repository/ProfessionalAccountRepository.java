package com.sleekydz86.domain.user.repository;

import com.sleekydz86.domain.user.entity.ProfessionalAccountEntity;
import com.sleekydz86.domain.user.type.ProfessionalLinkStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ProfessionalAccountRepository extends JpaRepository<ProfessionalAccountEntity, Long> {

    Optional<ProfessionalAccountEntity> findByActiveUser(Long activeUser);

    Optional<ProfessionalAccountEntity> findTopByUserIdOrderByLinkIdDesc(Long userId);

    @Query("SELECT a FROM ProfessionalAccount a JOIN User u ON u.id = a.userId WHERE a.linkStatus = :linkStatus "
            + "AND (u.inttCd = :institution OR EXISTS (SELECT 1 FROM UserInstitution ui "
            + "WHERE ui.user = u AND ui.institution.institutionCode = :institution))")
    Page<ProfessionalAccountEntity> findStaffLinks(@Param("institution") String institution,
                                                   @Param("linkStatus") ProfessionalLinkStatus linkStatus, Pageable pageable);

    List<ProfessionalAccountEntity> findByProfessionalIdInAndLinkStatus(List<Long> professionalIds, ProfessionalLinkStatus linkStatus);

    @Query("SELECT a.userId FROM ProfessionalAccount a WHERE a.linkId = :linkId")
    Optional<Long> findUserId(@Param("linkId") Long linkId);
}
