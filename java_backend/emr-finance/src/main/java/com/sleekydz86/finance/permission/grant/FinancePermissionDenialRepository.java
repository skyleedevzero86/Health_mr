package com.sleekydz86.finance.permission.grant;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;

public interface FinancePermissionDenialRepository extends JpaRepository<FinancePermissionDenial, Long> {

    @Modifying
    @Query(value = "insert into finance_permission_denial "
            + "(intt_cd, user_id, permission, denied_on, attempt_count, first_denied_at, last_denied_at) "
            + "values (:inttCd, :userId, :permission, :deniedOn, 1, :at, :at) "
            + "on duplicate key update attempt_count = attempt_count + 1, last_denied_at = greatest(last_denied_at, :at)", nativeQuery = true)
    void recordAttempt(@Param("inttCd") String inttCd, @Param("userId") Long userId,
                       @Param("permission") String permission, @Param("deniedOn") LocalDate deniedOn,
                       @Param("at") LocalDateTime at);

    Optional<FinancePermissionDenial> findByInstitutionCodeAndUserIdAndPermissionAndDeniedOn(
            String institutionCode, Long userId, FinancePermission permission, LocalDate deniedOn);
}
