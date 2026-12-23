package com.sleekydz86.support.task;

import com.sleekydz86.core.common.exception.custom.ValidationException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.support.attendance.service.StaffStatusService;
import com.sleekydz86.support.task.entity.WorkTaskEntity;
import com.sleekydz86.support.task.repository.WorkTaskRepository;
import com.sleekydz86.support.task.service.TaskStatisticsService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class TaskStatisticsServiceTest {

    private final WorkTaskRepository taskRepository = mock(WorkTaskRepository.class);
    private final StaffStatusService staffStatusService = mock(StaffStatusService.class);
    private final TaskStatisticsService service = new TaskStatisticsService(taskRepository, staffStatusService);
    private final LocalDate day = LocalDate.of(2026, 12, 1);

    @BeforeEach
    void tenant() {
        TenantContext.setTenantId("H001");
    }

    @AfterEach
    void clear() {
        TenantContext.clear();
    }

    private WorkTaskEntity task(String status, LocalDateTime createdAt, LocalDateTime completedAt) {
        WorkTaskEntity task = mock(WorkTaskEntity.class);
        when(task.getStatus()).thenReturn(status);
        when(task.getTaskType()).thenReturn("GENERAL");
        when(task.getAssigneeUserId()).thenReturn(3L);
        when(task.getCreatedAt()).thenReturn(createdAt);
        when(task.getCompletedAt()).thenReturn(completedAt);
        return task;
    }

    @Test
    @DisplayName("기간 안에 만든 업무와 완료한 업무를 따로 센다")
    void countsCreatedAndCompletedSeparately() {
        // given
        List<WorkTaskEntity> tasks = List.of(
                task("OPEN", day.atTime(9, 0), null),
                task("DONE", day.minusDays(3).atTime(9, 0), day.plusDays(1).atTime(10, 0)));
        when(taskRepository.findActiveBetween(eq("H001"), any(), any(), any())).thenReturn(tasks);

        // when
        var result = service.statistics(1L, day, day.plusDays(1));

        // then
        assertThat(result.created()).isEqualTo(1);
        assertThat(result.completed()).isEqualTo(1);
        assertThat(result.openOfCreated()).isEqualTo(1);
        assertThat(result.daily()).hasSize(2);
        assertThat(result.byAssignee().get(0).completed()).isEqualTo(1);
    }

    @Test
    @DisplayName("조회 기간이 92일을 넘으면 거부하고 조회하지 않는다")
    void periodOverLimitIsRejected() {
        // when then
        assertThatThrownBy(() -> service.statistics(1L, day, day.plusDays(92))).isInstanceOf(ValidationException.class);
        verifyNoInteractions(taskRepository);
    }
}
