package com.sleekydz86.domain.user.repository;

import com.sleekydz86.domain.user.entity.AccountSuspensionEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface AccountSuspensionRepository extends JpaRepository<AccountSuspensionEntity, Long> {

    Optional<AccountSuspensionEntity> findByActiveOwner(String activeOwner);

    @Query("SELECT s.userId FROM AccountSuspension s WHERE s.suspensionId = :suspensionId AND s.inttCd = :inttCd")
    Optional<Long> findUserId(@Param("suspensionId") Long suspensionId, @Param("inttCd") String inttCd);

    List<AccountSuspensionEntity> findByUserIdAndActiveOwnerIsNotNull(Long userId);

    @Query("SELECT s FROM AccountSuspension s JOIN User u ON u.id = s.userId WHERE s.inttCd = :inttCd "
            + "AND (:activeOnly = false OR s.activeOwner IS NOT NULL) "
            + "AND (:includeAdmins = true OR u.role <> com.sleekydz86.domain.user.type.RoleType.ADMIN) "
            + "ORDER BY s.suspendedAt DESC, s.suspensionId DESC")
    Page<AccountSuspensionEntity> findList(@Param("inttCd") String inttCd, @Param("activeOnly") boolean activeOnly,
                                           @Param("includeAdmins") boolean includeAdmins, Pageable pageable);
}
