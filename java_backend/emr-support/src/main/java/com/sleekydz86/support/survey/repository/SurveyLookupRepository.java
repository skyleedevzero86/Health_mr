package com.sleekydz86.support.survey.repository;

import com.sleekydz86.domain.user.type.AccountStatus;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.support.survey.entity.SurveyTargetEntity;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface SurveyLookupRepository extends Repository<SurveyTargetEntity, Long> {

    @Query("SELECT p.patientNo.value, p.patientName FROM Patient p WHERE p.patientNo.value IN :refs AND p.inttCd = :inttCd")
    List<Object[]> patientNames(@Param("refs") Collection<Long> refs, @Param("inttCd") String inttCd);

    @Query("SELECT u.id, u.name FROM User u WHERE u.id IN :ids")
    List<Object[]> userNames(@Param("ids") Collection<Long> ids);

    @Query("SELECT u.id FROM UserInstitution ui JOIN ui.user u WHERE ui.institution.institutionCode = :inttCd "
            + "AND u.id IN :ids AND u.accountStatus = :status AND u.role NOT IN :excluded")
    List<Long> staffIds(@Param("ids") Collection<Long> ids, @Param("inttCd") String inttCd,
                        @Param("status") AccountStatus status, @Param("excluded") Collection<RoleType> excluded);
}
