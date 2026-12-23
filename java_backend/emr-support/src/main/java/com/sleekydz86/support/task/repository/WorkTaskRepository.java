package com.sleekydz86.support.task.repository;

import com.sleekydz86.support.task.entity.WorkTaskEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface WorkTaskRepository extends JpaRepository<WorkTaskEntity, Long> {

    @Query("SELECT t FROM WorkTask t WHERE t.taskId = :taskId AND t.inttCd = :inttCd")
    Optional<WorkTaskEntity> findOwned(@Param("taskId") Long taskId, @Param("inttCd") String inttCd);

    @Query("SELECT t FROM WorkTask t WHERE t.inttCd = :inttCd "
            + "AND (:status IS NULL OR t.status = :status) "
            + "AND (:priority IS NULL OR t.priority = :priority) "
            + "AND (:type IS NULL OR t.taskType = :type) "
            + "AND (:assignee IS NULL OR t.assigneeUserId = :assignee) "
            + "AND (:department IS NULL OR t.departmentId = :department) "
            + "AND (:unassignedOnly = false OR t.status = 'UNASSIGNED') "
            + "AND (:openOnly = false OR t.status <> 'DONE') "
            + "AND (:overdueBefore IS NULL OR (t.dueAt IS NOT NULL AND t.dueAt < :overdueBefore AND t.status <> 'DONE')) "
            + "ORDER BY CASE t.priority WHEN 'URGENT' THEN 0 WHEN 'HIGH' THEN 1 WHEN 'NORMAL' THEN 2 ELSE 3 END, "
            + "t.dueAt ASC NULLS LAST, t.taskId DESC")
    Page<WorkTaskEntity> search(@Param("inttCd") String inttCd, @Param("status") String status,
                                @Param("priority") String priority, @Param("type") String type,
                                @Param("assignee") Long assignee, @Param("department") Long department,
                                @Param("unassignedOnly") boolean unassignedOnly, @Param("openOnly") boolean openOnly,
                                @Param("overdueBefore") LocalDateTime overdueBefore, Pageable pageable);

    @Query("SELECT t.status, COUNT(t) FROM WorkTask t WHERE t.inttCd = :inttCd GROUP BY t.status")
    List<Object[]> countByStatus(@Param("inttCd") String inttCd);

    @Query("SELECT COUNT(t) FROM WorkTask t WHERE t.inttCd = :inttCd AND t.status <> 'DONE' AND t.dueAt IS NOT NULL AND t.dueAt < :now")
    long countOverdue(@Param("inttCd") String inttCd, @Param("now") LocalDateTime now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE WorkTask t SET t.status = :to, t.assigneeUserId = :assignee, t.version = t.version + 1, t.updatedAt = :now "
            + "WHERE t.taskId = :taskId AND t.inttCd = :inttCd AND t.version = :version AND t.status IN :fromStatuses")
    int transition(@Param("taskId") Long taskId, @Param("inttCd") String inttCd, @Param("version") Long version,
                   @Param("fromStatuses") Collection<String> fromStatuses, @Param("to") String to,
                   @Param("assignee") Long assignee, @Param("now") LocalDateTime now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE WorkTask t SET t.status = 'DONE', t.openRefKey = NULL, t.completedAt = :now, "
            + "t.version = t.version + 1, t.updatedAt = :now "
            + "WHERE t.taskId = :taskId AND t.inttCd = :inttCd AND t.version = :version AND t.status = 'IN_PROGRESS'")
    int complete(@Param("taskId") Long taskId, @Param("inttCd") String inttCd, @Param("version") Long version,
                 @Param("now") LocalDateTime now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE WorkTask t SET t.priority = :priority, t.version = t.version + 1, t.updatedAt = :now "
            + "WHERE t.taskId = :taskId AND t.inttCd = :inttCd AND t.version = :version AND t.status <> 'DONE'")
    int changePriority(@Param("taskId") Long taskId, @Param("inttCd") String inttCd, @Param("version") Long version,
                       @Param("priority") String priority, @Param("now") LocalDateTime now);

    @Query("SELECT t FROM WorkTask t WHERE t.inttCd = :inttCd AND ((t.createdAt >= :from AND t.createdAt < :to) "
            + "OR (t.completedAt >= :from AND t.completedAt < :to))")
    List<WorkTaskEntity> findActiveBetween(@Param("inttCd") String inttCd, @Param("from") LocalDateTime from,
                                           @Param("to") LocalDateTime to, Pageable pageable);
}
