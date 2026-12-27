package com.sleekydz86.support.task;

import com.sleekydz86.core.common.exception.custom.ValidationException;
import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsDatabase;
import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsReflection;
import com.sleekydz86.support.task.dto.TaskStatisticsResponse.AssigneeCount;
import com.sleekydz86.support.task.dto.TaskStatisticsResponse.Count;
import com.sleekydz86.support.task.dto.TaskStatisticsResponse.DailyCount;
import com.sleekydz86.support.task.repository.TaskStatisticsRepository;
import com.sleekydz86.support.task.repository.TaskTally;
import com.sleekydz86.support.task.service.TaskStatisticsService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class TaskStatisticsServiceTest {

    private final TaskStatisticsRepository repository = mock(TaskStatisticsRepository.class);
    private final StatisticsDatabase database = mock(StatisticsDatabase.class);
    private final TaskStatisticsService service = new TaskStatisticsService(repository, database);
    private final LocalDate day = LocalDate.of(2026, 12, 1);

    @Test
    @DisplayName("기간 안에 만든 업무와 완료한 업무를 따로 세고 상태와 종류와 담당자와 날짜마다 나눈다")
    void countsCreatedAndCompletedSeparately() {
        // given
        StatisticsReflection reflection = new StatisticsReflection(day.atTime(14, 31), true);
        when(database.reflection()).thenReturn(reflection);
        when(repository.tallies(day, day.plusDays(1))).thenReturn(List.of(
                new TaskTally(day, false, "GENERAL", "OPEN", 3L, "김하늘", 2),
                new TaskTally(day, false, "CALL", "DONE", null, null, 1),
                new TaskTally(day.plusDays(1), false, "CALL", "IN_PROGRESS", 2L, null, 1),
                new TaskTally(day.plusDays(1), true, "GENERAL", "DONE", 3L, "김하늘", 4)));

        // when
        var result = service.statistics(day, day.plusDays(1));

        // then
        assertThat(result.created()).isEqualTo(4);
        assertThat(result.completed()).isEqualTo(4);
        assertThat(result.openOfCreated()).isEqualTo(3);
        assertThat(result.byStatus()).containsExactly(new Count("DONE", 1), new Count("IN_PROGRESS", 1), new Count("OPEN", 2));
        assertThat(result.byType()).containsExactly(new Count("CALL", 2), new Count("GENERAL", 2));
        assertThat(result.byAssignee()).containsExactly(new AssigneeCount(2L, null, 1, 0), new AssigneeCount(3L, "김하늘", 2, 4));
        assertThat(result.daily()).containsExactly(new DailyCount(day, 3, 0), new DailyCount(day.plusDays(1), 1, 4));
        assertThat(result.reflection()).isEqualTo(reflection);
    }

    @Test
    @DisplayName("조회 기간이 92일을 넘으면 거부하고 조회하지 않는다")
    void periodOverLimitIsRejected() {
        // given
        LocalDate tooLate = day.plusDays(92);

        // when
        // then
        assertThatThrownBy(() -> service.statistics(day, tooLate)).isInstanceOf(ValidationException.class);
        verifyNoInteractions(repository, database);
    }
}
