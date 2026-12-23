package com.sleekydz86.support.recess.repository;

import com.sleekydz86.domain.common.repository.BaseRepository;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.support.recess.entity.RecessEntity;
import org.springframework.stereotype.Repository;
import java.util.List;


@Repository
public interface RecessRepository extends BaseRepository<RecessEntity, Long> {

    @org.springframework.data.jpa.repository.Query("SELECT r.userEntity.id FROM DoctorRecessEntity r WHERE r.inttCd = :inttCd "
            + "AND r.recessStart <= :now AND r.recessEnd > :now")
    List<Long> findUserIdsInRecess(@org.springframework.data.repository.query.Param("inttCd") String inttCd,
            @org.springframework.data.repository.query.Param("now") java.time.LocalDateTime now);

    List<RecessEntity> findByUserEntity_RoleAndInttCd(RoleType roleType, String inttCd);
}

