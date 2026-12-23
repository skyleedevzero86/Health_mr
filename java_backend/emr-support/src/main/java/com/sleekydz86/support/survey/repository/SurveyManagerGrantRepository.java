package com.sleekydz86.support.survey.repository;

import com.sleekydz86.support.survey.entity.SurveyManagerGrantEntity;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SurveyManagerGrantRepository extends JpaRepository<SurveyManagerGrantEntity, Long> {

    boolean existsByInttCdAndUserIdAndActiveMarker(String inttCd, Long userId, Integer activeMarker);
}
