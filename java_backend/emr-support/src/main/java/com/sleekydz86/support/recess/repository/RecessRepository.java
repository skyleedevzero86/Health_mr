package com.sleekydz86.support.recess.repository;

import java.time.LocalDateTime;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Query;
import com.sleekydz86.domain.common.repository.BaseRepository;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.support.recess.entity.RecessEntity;
import org.springframework.stereotype.Repository;
import java.util.List;


@Repository
public interface RecessRepository extends BaseRepository<RecessEntity, Long> {

    @Query("SELECT r FROM DoctorRecessEntity r WHERE r.inttCd = :inttCd "
            + "AND r.userEntity.role = com.sleekydz86.domain.user.type.RoleType.DOCTOR "
            + "AND r.recessStart <= :to AND r.recessEnd > :from")
    List<RecessEntity> findOverlapping(@Param("inttCd") String inttCd, @Param("from") LocalDateTime from,
                                       @Param("to") LocalDateTime to);

    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("SELECT r FROM DoctorRecessEntity r WHERE r.inttCd = :inttCd AND r.userEntity.id = :userId "
            + "AND r.recessStart <= :to AND r.recessEnd > :from")
    List<RecessEntity> findOverlappingForShare(@Param("inttCd") String inttCd, @Param("userId") Long userId,
                                               @Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    List<RecessEntity> findByUserEntity_RoleAndInttCd(RoleType roleType, String inttCd);
}

