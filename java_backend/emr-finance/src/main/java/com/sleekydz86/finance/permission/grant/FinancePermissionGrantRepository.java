package com.sleekydz86.finance.permission.grant;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface FinancePermissionGrantRepository extends JpaRepository<FinancePermissionGrant, Long> {

    boolean existsByInstitutionCodeAndUserIdAndPermissionAndActiveMarker(
            String institutionCode, Long userId, FinancePermission permission, Integer activeMarker);

    Optional<FinancePermissionGrant> findByGrantIdAndInstitutionCode(Long grantId, String institutionCode);

    List<FinancePermissionGrant> findByInstitutionCodeAndUserIdAndActiveMarker(
            String institutionCode, Long userId, Integer activeMarker);

    @Query("select g.userId as userId, g.permission as permission from FinancePermissionGrant g "
            + "where g.institutionCode = :inttCd and g.activeMarker = 1 order by g.grantId")
    List<ActiveGrant> findActiveByInstitution(@Param("inttCd") String inttCd);

    interface ActiveGrant {

        Long getUserId();

        FinancePermission getPermission();
    }

    boolean existsByUserIdAndPermissionInAndActiveMarker(
            Long userId, List<FinancePermission> permissions, Integer activeMarker);

    List<FinancePermissionGrant> findByUserIdAndActiveMarkerOrderByGrantId(Long userId, Integer activeMarker);

    List<FinancePermissionGrant> findByInstitutionCodeOrderByGrantIdDesc(String institutionCode);

    @Query("select g.grantId from FinancePermissionGrant g where g.institutionCode = :inttCd "
            + "and g.permission = :permission and g.activeMarker = 1 order by g.grantId")
    List<Long> findActiveIdsInLockOrder(@Param("inttCd") String inttCd,
                                        @Param("permission") FinancePermission permission);

    @Query("select g.userId from FinancePermissionGrant g where g.institutionCode = :inttCd "
            + "and g.permission = :permission and g.activeMarker = 1 order by g.userId")
    List<Long> findActiveHolders(@Param("inttCd") String inttCd, @Param("permission") FinancePermission permission);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select g from FinancePermissionGrant g where g.grantId = :grantId "
            + "and g.institutionCode = :inttCd and g.activeMarker = 1")
    Optional<FinancePermissionGrant> lockActiveById(@Param("grantId") Long grantId, @Param("inttCd") String inttCd);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update FinancePermissionGrant g set g.activeMarker = null, g.revokedBy = :revoker, g.revokedAt = :at "
            + "where g.grantId = :grantId and g.institutionCode = :inttCd and g.activeMarker = 1")
    int revokeIfActive(@Param("grantId") Long grantId, @Param("inttCd") String inttCd,
                       @Param("revoker") Long revoker, @Param("at") LocalDateTime at);
}
