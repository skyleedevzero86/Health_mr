package com.sleekydz86.emrclinical.checkin.repository;

import com.sleekydz86.emrclinical.checkin.entity.CheckInReassignGrantEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface CheckInReassignGrantRepository extends JpaRepository<CheckInReassignGrantEntity, Long> {
    List<CheckInReassignGrantEntity> findByUserIdAndActiveMarker(Long userId, Integer activeMarker);
}
