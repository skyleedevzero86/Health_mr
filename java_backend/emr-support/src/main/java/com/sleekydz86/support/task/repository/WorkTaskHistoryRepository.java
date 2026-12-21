package com.sleekydz86.support.task.repository;

import com.sleekydz86.support.task.entity.WorkTaskHistoryEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface WorkTaskHistoryRepository extends JpaRepository<WorkTaskHistoryEntity, Long> {

    @Query("SELECT h FROM WorkTaskHistory h WHERE h.taskId = :taskId AND h.inttCd = :inttCd ORDER BY h.createdAt DESC, h.historyId DESC")
    List<WorkTaskHistoryEntity> findByTask(@Param("taskId") Long taskId, @Param("inttCd") String inttCd);
}
