package com.sleekydz86.support.task;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.DuplicateException;
import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.common.exception.custom.ValidationException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.department.service.DepartmentService;
import com.sleekydz86.domain.notification.service.NotificationDraft;
import com.sleekydz86.domain.notification.service.NotificationPublisher;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.service.UserService;
import com.sleekydz86.domain.user.type.AccountStatus;
import com.sleekydz86.support.attendance.service.StaffStatusService;
import com.sleekydz86.support.task.dto.TaskDtos.ChangeRequest;
import com.sleekydz86.support.task.dto.TaskDtos.CreateRequest;
import com.sleekydz86.support.task.entity.WorkTaskEntity;
import com.sleekydz86.support.task.repository.WorkTaskHistoryRepository;
import com.sleekydz86.support.task.repository.WorkTaskRepository;
import com.sleekydz86.support.task.service.WorkTaskService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WorkTaskServiceTest {

    private WorkTaskRepository taskRepository;
    private WorkTaskHistoryRepository historyRepository;
    private UserService userService;
    private NotificationPublisher publisher;
    private AuditService auditService;
    private WorkTaskService service;

    @BeforeEach
    void setUp() {
        taskRepository = mock(WorkTaskRepository.class);
        historyRepository = mock(WorkTaskHistoryRepository.class);
        userService = mock(UserService.class);
        publisher = mock(NotificationPublisher.class);
        auditService = mock(AuditService.class);
        service = new WorkTaskService(taskRepository, historyRepository, userService, mock(DepartmentService.class),
                mock(StaffStatusService.class), auditService, publisher);
        TenantContext.clear();
        TenantContext.setTenantIds(List.of("T001"));
        TenantContext.setTenantId("T001");
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    private WorkTaskEntity task(String status, Long assignee, Long createdBy, long version) {
        return WorkTaskEntity.builder().inttCd("T001").taskType("OTHER").title("제목").priority("NORMAL")
                .status(status).assigneeUserId(assignee).createdBy(createdBy).now(LocalDateTime.now()).build();
    }

    private void givenTask(WorkTaskEntity t) {
        when(taskRepository.findOwned(9L, "T001")).thenReturn(Optional.of(t));
    }

    private void givenActiveUser(long id) {
        UserEntity u = mock(UserEntity.class);
        when(u.getAccountStatus()).thenReturn(AccountStatus.ACTIVE);
        when(userService.getUserInInstitution(id)).thenReturn(u);
    }

    private ChangeRequest req(Long version, Long assignee, String reason) {
        return new ChangeRequest(version, assignee, reason, null);
    }

    @Test
    @DisplayName("등록하면 미배정이고 담당자를 주면 배정 상태이며 이력과 알림이 생긴다")
    void createWithAssigneeSetsAssignedStatusAndRecordsHistoryAndNotification() {
        // given
        givenActiveUser(5L);
        when(taskRepository.saveAndFlush(any())).thenAnswer(c -> c.getArgument(0));

        // when
        service.create(1L, new CreateRequest("OTHER", "제목", null, null, 5L, null, null, null, null));

        // then
        ArgumentCaptor<WorkTaskEntity> saved = ArgumentCaptor.forClass(WorkTaskEntity.class);
        verify(taskRepository).saveAndFlush(saved.capture());
        assertEquals("ASSIGNED", saved.getValue().getStatus());
        assertEquals("T001", saved.getValue().getInttCd());
        verify(historyRepository).save(any());
        ArgumentCaptor<NotificationDraft> draft = ArgumentCaptor.forClass(NotificationDraft.class);
        verify(publisher).publish(draft.capture());
        assertTrue(draft.getValue().extraUserIds().contains(5L));
        assertTrue(!draft.getValue().body().contains("제목"));
    }

    @Test
    @DisplayName("같은 관련 업무로 열린 업무가 있으면 409다")
    void createRejectsDuplicateOpenTaskForSameRelatedTargetWithConflict() {
        // given
        when(taskRepository.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("uk_work_task_open_ref"));

        // when
        DuplicateException thrown = assertThrows(DuplicateException.class,
                () -> service.create(1L, new CreateRequest("PATIENT_FOLLOWUP", "제목", null, "HIGH", null, null, "PATIENT", "100", null)));

        // then
        assertNotNull(thrown);
        verify(historyRepository, never()).save(any());
    }

    @Test
    @DisplayName("관련 업무는 종류와 번호를 함께 받고 알 수 없는 유형은 400이다")
    void createRejectsIncompleteRelatedTargetUnknownTypeAndBlankTitle() {
        // when
        ValidationException missingRelatedId = assertThrows(ValidationException.class,
                () -> service.create(1L, new CreateRequest("OTHER", "제목", null, null, null, null, "PATIENT", null, null)));
        ValidationException unknownType = assertThrows(ValidationException.class,
                () -> service.create(1L, new CreateRequest("NOPE", "제목", null, null, null, null, null, null, null)));
        ValidationException blankTitle = assertThrows(ValidationException.class,
                () -> service.create(1L, new CreateRequest("OTHER", " ", null, null, null, null, null, null, null)));

        // then
        assertNotNull(missingRelatedId);
        assertNotNull(unknownType);
        assertNotNull(blankTitle);
    }

    @Test
    @DisplayName("가져가기는 미배정 업무를 본인에게만 할 수 있다")
    void assignAllowsSelfPickupOfUnassignedTask() {
        // given
        givenActiveUser(2L);
        givenTask(task("UNASSIGNED", null, 1L, 0));
        when(taskRepository.transition(eq(9L), eq("T001"), eq(0L), anyCollection(), eq("ASSIGNED"), eq(2L), any())).thenReturn(1);

        // when
        service.assign(2L, 9L, req(0L, null, null));

        // then
        verify(taskRepository).transition(eq(9L), eq("T001"), eq(0L), anyCollection(), eq("ASSIGNED"), eq(2L), any());
    }

    @Test
    @DisplayName("등록자가 아니면 다른 직원에게 배정할 수 없다")
    void assignRejectsAssigningToOtherStaffWhenNotCreator() {
        // given
        givenActiveUser(3L);
        givenTask(task("UNASSIGNED", null, 1L, 0));

        // when
        ForbiddenException thrown = assertThrows(ForbiddenException.class, () -> service.assign(2L, 9L, req(0L, 3L, null)));

        // then
        assertNotNull(thrown);
        verify(taskRepository, never()).transition(anyLong(), anyString(), anyLong(), anyCollection(), anyString(), any(), any());
    }

    @Test
    @DisplayName("이미 배정된 업무를 다시 가져가면 400이다")
    void assignRejectsPickupOfAlreadyAssignedTask() {
        // given
        givenActiveUser(2L);
        givenTask(task("ASSIGNED", 7L, 1L, 0));

        // when
        BusinessException thrown = assertThrows(BusinessException.class, () -> service.assign(2L, 9L, req(0L, null, null)));

        // then
        assertNotNull(thrown);
    }

    @Test
    @DisplayName("인수인계는 사유가 필수이고 담당자 또는 등록자만 하며 이력 감사 알림이 남는다")
    void handoverRequiresReasonAndAuthorizedActorAndRecordsHistoryAuditAndNotification() {
        // given
        givenActiveUser(8L);
        givenTask(task("IN_PROGRESS", 7L, 1L, 0));
        when(taskRepository.transition(eq(9L), eq("T001"), eq(0L), anyCollection(), eq("ASSIGNED"), eq(8L), any())).thenReturn(1);

        // when
        ValidationException blankReason = assertThrows(ValidationException.class, () -> service.handover(7L, 9L, req(0L, 8L, " ")));
        ForbiddenException unauthorizedActor = assertThrows(ForbiddenException.class, () -> service.handover(2L, 9L, req(0L, 8L, "사유")));
        service.handover(7L, 9L, req(0L, 8L, "교대"));

        // then
        assertNotNull(blankReason);
        assertNotNull(unauthorizedActor);
        verify(historyRepository).save(any());
        verify(auditService).logAudit(eq(7L), eq("WORK_TASK_HANDOVER"), eq("WorkTask"), eq("9"), any(), any(), any(), any(), eq("SUCCESS"));
        verify(publisher).publish(any(NotificationDraft.class));
    }

    @Test
    @DisplayName("같은 직원에게는 인수인계할 수 없다")
    void handoverRejectsTransferToSameAssignee() {
        // given
        givenActiveUser(7L);
        givenTask(task("ASSIGNED", 7L, 1L, 0));

        // when
        BusinessException thrown = assertThrows(BusinessException.class, () -> service.handover(7L, 9L, req(0L, 7L, "사유")));

        // then
        assertNotNull(thrown);
    }

    @Test
    @DisplayName("처리 시작 보류 재개 완료는 담당자만 할 수 있다")
    void startHoldAndCompleteAreRestrictedToAssigneeAndHoldRequiresReason() {
        // given
        givenTask(task("ASSIGNED", 7L, 1L, 0));

        // when
        ForbiddenException startByOther = assertThrows(ForbiddenException.class, () -> service.start(2L, 9L, req(0L, null, null)));
        ForbiddenException holdByOther = assertThrows(ForbiddenException.class, () -> service.hold(1L, 9L, req(0L, null, "사유")));
        ForbiddenException completeByOther = assertThrows(ForbiddenException.class, () -> service.complete(1L, 9L, req(0L, null, null)));
        ValidationException holdWithoutReason = assertThrows(ValidationException.class, () -> service.hold(7L, 9L, req(0L, null, null)));

        // then
        assertNotNull(startByOther);
        assertNotNull(holdByOther);
        assertNotNull(completeByOther);
        assertNotNull(holdWithoutReason);
    }

    @Test
    @DisplayName("허용되지 않는 전이는 400이다")
    void transitionsNotAllowedFromCurrentStatusAreRejectedWithBadRequest() {
        // given
        givenActiveUser(8L);
        givenTask(task("DONE", 7L, 1L, 0));

        // when
        BusinessException startFromDone = assertThrows(BusinessException.class, () -> service.start(7L, 9L, req(0L, null, null)));
        BusinessException handoverFromDone = assertThrows(BusinessException.class, () -> service.handover(7L, 9L, req(0L, 8L, "사유")));
        givenTask(task("ASSIGNED", 7L, 1L, 0));
        BusinessException completeFromAssigned = assertThrows(BusinessException.class, () -> service.complete(7L, 9L, req(0L, null, null)));
        BusinessException resumeFromAssigned = assertThrows(BusinessException.class, () -> service.resume(7L, 9L, req(0L, null, null)));

        // then
        assertNotNull(startFromDone);
        assertNotNull(handoverFromDone);
        assertNotNull(completeFromAssigned);
        assertNotNull(resumeFromAssigned);
    }

    @Test
    @DisplayName("버전이 다르면 409이고 이력과 알림을 남기지 않는다")
    void staleVersionReturnsConflictWithoutHistoryOrNotification() {
        // given
        WorkTaskEntity t = task("ASSIGNED", 7L, 1L, 0);
        givenTask(t);
        when(taskRepository.transition(anyLong(), anyString(), anyLong(), anyCollection(), anyString(), any(), any())).thenReturn(0);

        // when
        DuplicateException thrown = assertThrows(DuplicateException.class, () -> service.start(7L, 9L, req(5L, null, null)));

        // then
        assertNotNull(thrown);
        verify(historyRepository, never()).save(any());
    }

    @Test
    @DisplayName("버전이 없으면 400이다")
    void missingVersionIsRejectedWithBadRequest() {
        // given
        givenTask(task("ASSIGNED", 7L, 1L, 0));

        // when
        ValidationException thrown = assertThrows(ValidationException.class, () -> service.start(7L, 9L, req(null, null, null)));

        // then
        assertNotNull(thrown);
    }

    @Test
    @DisplayName("다른 기관 업무는 없는 업무와 같은 404다")
    void taskOfOtherInstitutionIsNotFoundLikeMissingTask() {
        // given
        when(taskRepository.findOwned(9L, "T001")).thenReturn(Optional.empty());

        // when
        NotFoundException startThrown = assertThrows(NotFoundException.class, () -> service.start(7L, 9L, req(0L, null, null)));
        NotFoundException getThrown = assertThrows(NotFoundException.class, () -> service.get(7L, 9L));

        // then
        assertNotNull(startThrown);
        assertNotNull(getThrown);
    }

    @Test
    @DisplayName("현재 기관이 없으면 관리자도 403이고 저장소를 부르지 않는다")
    void missingCurrentInstitutionIsForbiddenEvenForAdminAndSkipsRepository() {
        // given
        TenantContext.clear();
        TenantContext.setAdmin(true);

        // when
        ForbiddenException listThrown = assertThrows(ForbiddenException.class, () -> service.list(1L, WorkTaskService.Scope.OPEN, null, null, null, false, 0, 20));
        ForbiddenException summaryThrown = assertThrows(ForbiddenException.class, () -> service.summary(1L));
        ForbiddenException startThrown = assertThrows(ForbiddenException.class, () -> service.start(1L, 9L, req(0L, null, null)));

        // then
        assertNotNull(listThrown);
        assertNotNull(summaryThrown);
        assertNotNull(startThrown);
        verify(taskRepository, never()).findOwned(anyLong(), anyString());
    }

    @Test
    @DisplayName("다른 기관 직원을 담당자로 지정하면 404로 막힌다")
    void createRejectsAssigneeFromOtherInstitutionWithNotFound() {
        // given
        when(userService.getUserInInstitution(5L)).thenThrow(new NotFoundException("사용자를 찾을 수 없습니다."));

        // when
        NotFoundException thrown = assertThrows(NotFoundException.class,
                () -> service.create(1L, new CreateRequest("OTHER", "제목", null, null, 5L, null, null, null, null)));

        // then
        assertNotNull(thrown);
        verify(taskRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("비활성 계정에는 배정할 수 없다")
    void createRejectsAssigneeWithInactiveAccount() {
        // given
        UserEntity u = mock(UserEntity.class);
        when(u.getAccountStatus()).thenReturn(AccountStatus.SUSPENDED);
        when(userService.getUserInInstitution(5L)).thenReturn(u);

        // when
        BusinessException thrown = assertThrows(BusinessException.class,
                () -> service.create(1L, new CreateRequest("OTHER", "제목", null, null, 5L, null, null, null, null)));

        // then
        assertNotNull(thrown);
    }

    @Test
    @DisplayName("목록 쪽 크기는 100으로 제한되고 알 수 없는 상태는 400이다")
    void listCapsPageSizeAtOneHundredAndRejectsUnknownStatus() {
        // given
        when(taskRepository.search(any(), any(), any(), any(), any(), any(), anyBoolean(), anyBoolean(), any(), any()))
                .thenReturn(org.springframework.data.domain.Page.empty());

        // when
        service.list(1L, WorkTaskService.Scope.OPEN, null, null, null, false, -1, 9999);
        ValidationException thrown = assertThrows(ValidationException.class,
                () -> service.list(1L, WorkTaskService.Scope.OPEN, "NOPE", null, null, false, 0, 20));

        // then
        verify(taskRepository).search(eq("T001"), any(), any(), any(), any(), any(), eq(false), eq(true), any(),
                org.mockito.ArgumentMatchers.argThat(p -> p.getPageSize() == 100 && p.getPageNumber() == 0));
        assertNotNull(thrown);
    }

    @Test
    @DisplayName("같은 업무를 두 사람이 동시에 가져가도 조건부 갱신으로 한 명만 성공한다")
    void concurrentPickupByTwoUsersSucceedsForOnlyOneThroughConditionalUpdate() throws Exception {
        // given
        givenActiveUser(2L);
        givenActiveUser(3L);
        givenTask(task("UNASSIGNED", null, 1L, 0));
        AtomicLong version = new AtomicLong(0);
        CountDownLatch ready = new CountDownLatch(2);
        when(taskRepository.transition(eq(9L), eq("T001"), anyLong(), anyCollection(), eq("ASSIGNED"), any(), any()))
                .thenAnswer(call -> {
                    ready.countDown();
                    ready.await(2, TimeUnit.SECONDS);
                    long expected = call.getArgument(2);
                    return version.compareAndSet(expected, expected + 1) ? 1 : 0;
                });
        ExecutorService pool = Executors.newFixedThreadPool(2);

        // when
        int successes;
        try {
            var a = pool.submit(() -> attempt(2L));
            var b = pool.submit(() -> attempt(3L));
            successes = (a.get(5, TimeUnit.SECONDS) ? 1 : 0) + (b.get(5, TimeUnit.SECONDS) ? 1 : 0);
        } finally {
            pool.shutdownNow();
        }

        // then
        assertEquals(1, successes);
        verify(historyRepository, org.mockito.Mockito.times(1)).save(any());
    }

    private boolean attempt(Long actor) {
        TenantContext.setTenantIds(List.of("T001"));
        TenantContext.setTenantId("T001");
        try {
            service.assign(actor, 9L, req(0L, null, null));
            return true;
        } catch (DuplicateException | BusinessException e) {
            return false;
        } finally {
            TenantContext.clear();
        }
    }

    @Test
    @DisplayName("완료된 업무는 완료 조건부 갱신이 한 번만 성공해 중복 완료가 막힌다")
    void completeSucceedsOnlyOnceSoDuplicateCompletionIsBlocked() {
        // given
        givenTask(task("IN_PROGRESS", 7L, 1L, 0));
        when(taskRepository.complete(eq(9L), eq("T001"), eq(0L), any())).thenReturn(1).thenReturn(0);

        // when
        service.complete(7L, 9L, req(0L, null, null));
        BusinessException thrown = assertThrows(BusinessException.class, () -> service.complete(7L, 9L, req(0L, null, null)));

        // then
        assertNotNull(thrown);
        verify(historyRepository, org.mockito.Mockito.times(1)).save(any());
    }

    @Test
    @DisplayName("알림에는 제목과 설명을 넣지 않는다")
    void notificationExcludesTitleAndDescription() {
        // given
        givenActiveUser(8L);
        givenTask(task("ASSIGNED", 7L, 1L, 0));
        when(taskRepository.transition(anyLong(), anyString(), anyLong(), anyCollection(), anyString(), any(), any())).thenReturn(1);

        // when
        service.handover(7L, 9L, req(0L, 8L, "교대 환자 홍길동 전달"));

        // then
        ArgumentCaptor<NotificationDraft> drafts = ArgumentCaptor.forClass(NotificationDraft.class);
        verify(publisher, org.mockito.Mockito.atLeastOnce()).publish(drafts.capture());
        drafts.getAllValues().forEach(d -> assertTrue(!d.body().contains("홍길동") && !d.title().contains("홍길동")));
        assertEquals(Set.of(), drafts.getValue().roles());
    }
}
