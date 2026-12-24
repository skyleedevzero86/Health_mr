package com.sleekydz86.domain.favorite.repository;

import com.sleekydz86.domain.common.repository.BaseRepository;
import com.sleekydz86.domain.favorite.entity.WorkSiteEntity;
import org.springframework.data.jpa.repository.EntityGraph;

import java.util.List;

public interface WorkSiteRepository extends BaseRepository<WorkSiteEntity, Long> {

    @EntityGraph(attributePaths = "roles")
    List<WorkSiteEntity> findByInttCdOrderBySiteId(String inttCd);
}
