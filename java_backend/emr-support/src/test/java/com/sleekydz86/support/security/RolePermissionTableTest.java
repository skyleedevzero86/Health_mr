package com.sleekydz86.support.security;

import com.sleekydz86.core.testsupport.RejectionReason;
import com.sleekydz86.core.common.annotation.AuthRole;
import com.sleekydz86.core.common.annotation.AuthUser;
import com.sleekydz86.core.common.exception.handler.GlobalExceptionHandler;
import com.sleekydz86.core.common.interceptor.AuthInterceptor;
import com.sleekydz86.domain.user.controller.UserController;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.service.UserService;
import com.sleekydz86.emrclinical.prescription.controller.PrescriptionController;
import com.sleekydz86.emrclinical.treatment.controller.TreatmentController;
import com.sleekydz86.support.disability.controller.DisabilityController;
import com.sleekydz86.support.doctortreatment.controller.DoctorTreatmentController;
import com.sleekydz86.support.equipment.controller.EquipmentController;
import com.sleekydz86.support.equipment.journal.controller.EquipmentJournalController;
import com.sleekydz86.support.examination.controller.ExaminationController;
import com.sleekydz86.support.examination.journal.controller.ExaminationJournalController;
import com.sleekydz86.support.examination.journal.controller.ExaminationScheduleController;
import com.sleekydz86.support.holiday.controller.HolidayController;
import com.sleekydz86.support.recess.controller.RecessController;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

class RolePermissionTableTest {

    private static final Map<String, Class<?>> CONTROLLERS = Map.ofEntries(
            Map.entry("ExaminationJournal", ExaminationJournalController.class),
            Map.entry("ExaminationSchedule", ExaminationScheduleController.class),
            Map.entry("Disability", DisabilityController.class),
            Map.entry("DoctorTreatment", DoctorTreatmentController.class),
            Map.entry("Examination", ExaminationController.class),
            Map.entry("Equipment", EquipmentController.class),
            Map.entry("EquipmentJournal", EquipmentJournalController.class),
            Map.entry("Holiday", HolidayController.class),
            Map.entry("Recess", RecessController.class),
            Map.entry("User", UserController.class),
            Map.entry("AccountSuspension", com.sleekydz86.domain.user.controller.AccountSuspensionController.class),
            Map.entry("Treatment", TreatmentController.class),
            Map.entry("Prescription", PrescriptionController.class)
    );

    private final AuthInterceptor authInterceptor = new AuthInterceptor();

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @ParameterizedTest(name = "{0}.{1} {2} 허용={3}")
    @CsvSource({
            "ExaminationJournal,getJournal,DOCTOR,true", "ExaminationJournal,getJournal,NURSE,true",
            "ExaminationJournal,getJournal,MEDICAL_RECORDS,true", "ExaminationJournal,getJournal,ADMIN,true",
            "ExaminationJournal,getJournal,STAFF,false", "ExaminationJournal,getJournal,PHARMACIST,false",
            "ExaminationJournal,getJournal,WAIT,false",
            "ExaminationJournal,registerJournal,NURSE,true", "ExaminationJournal,registerJournal,MEDICAL_RECORDS,false",
            "ExaminationJournal,registerJournal,STAFF,false",
            "ExaminationJournal,deleteJournal,DOCTOR,false", "ExaminationJournal,deleteJournal,ADMIN,true",
            "ExaminationSchedule,getSchedulesByDate,STAFF,true", "ExaminationSchedule,getSchedulesByDate,PHARMACIST,false",
            "ExaminationSchedule,deleteSchedule,STAFF,true", "ExaminationSchedule,deleteSchedule,DOCTOR,false",
            "Disability,getAllDisabilityInfo,MEDICAL_RECORDS,true", "Disability,getAllDisabilityInfo,ADMIN,true",
            "Disability,getAllDisabilityInfo,STAFF,false", "Disability,getAllDisabilityInfo,DOCTOR,false",
            "Disability,viewDisability,STAFF,true", "Disability,registerDisability,STAFF,true",
            "Disability,deleteDisability,STAFF,false", "Disability,viewDisability,PHARMACIST,false",
            "DoctorTreatment,registerDoctorTreatment,STAFF,true", "DoctorTreatment,registerDoctorTreatment,NURSE,false",
            "DoctorTreatment,getDoctorTreatmentStatistics,DOCTOR,true", "DoctorTreatment,getDoctorTreatmentStatistics,STAFF,true",
            "DoctorTreatment,getDoctorTreatmentStatistics,NURSE,false",
            "Examination,registerExamination,STAFF,true", "Examination,registerExamination,DOCTOR,false",
            "Examination,viewExamination,NURSE,true", "Examination,viewExamination,WAIT,false",
            "Equipment,registerEquipment,STAFF,true", "Equipment,registerEquipment,NURSE,false",
            "Equipment,viewEquipment,NURSE,true", "Equipment,viewEquipment,MEDICAL_RECORDS,false",
            "EquipmentJournal,getJournal,STAFF,true", "EquipmentJournal,deleteJournal,STAFF,true",
            "EquipmentJournal,deleteJournal,NURSE,false", "EquipmentJournal,getJournal,WAIT,false",
            "Holiday,register,STAFF,true", "Holiday,register,DOCTOR,false", "Holiday,list,WAIT,true",
            "Recess,update,STAFF,true", "Recess,update,NURSE,false", "Recess,list,WAIT,true",
            "User,getUserById,PHARMACIST,true", "User,getUserById,WAIT,false",
            "User,getUsersByRole,STAFF,true", "User,getUsersByRole,PHARMACIST,false",
            "User,changeDepartment,ADMIN,true", "User,changeDepartment,STAFF,true",
            "User,changeDepartment,NURSE,false", "User,deleteUser,STAFF,false",
            "AccountSuspension,list,STAFF,true", "AccountSuspension,list,NURSE,false", "AccountSuspension,explain,DOCTOR,false",
            "Treatment,exportTreatmentsToExcel,DOCTOR,true", "Treatment,exportTreatmentsToExcel,NURSE,true",
            "Treatment,exportTreatmentsToExcel,ADMIN,true", "Treatment,exportTreatmentsToExcel,STAFF,false",
            "Treatment,exportTreatmentsToExcel,PHARMACIST,false",
            "Prescription,exportPrescriptionsToExcel,DOCTOR,true", "Prescription,exportPrescriptionsToExcel,NURSE,true",
            "Prescription,exportPrescriptionsToExcel,PHARMACIST,true", "Prescription,exportPrescriptionsToExcel,ADMIN,true",
            "Prescription,exportPrescriptionsToExcel,STAFF,false"
    })
    @DisplayName("역할별 허용 여부가 권한 표와 같다")
    void rolesFollowPermissionTable(String controller, String method, String role, boolean allowed) throws Exception {
        // given
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "user", null, List.of(new SimpleGrantedAuthority("ROLE_" + role))));
        Class<?> type = CONTROLLERS.get(controller);
        Method target = Arrays.stream(type.getDeclaredMethods())
                .filter(m -> m.getName().equals(method)).findFirst().orElseThrow();
        MockHttpServletResponse response = new MockHttpServletResponse();

        // when
        boolean passed = authInterceptor.preHandle(new MockHttpServletRequest(), response,
                new HandlerMethod(mock(type), target));

        // then
        assertThat(passed).isEqualTo(allowed);
        if (!allowed) {
            assertThat(response.getStatus()).isEqualTo(403);
            assertThat(RejectionReason.of(response.getContentAsString(java.nio.charset.StandardCharsets.UTF_8), response.getErrorMessage()))
                    .isEqualTo("본문 없음 권한이 없습니다.");
        }
    }

    @Test
    @DisplayName("이 컨트롤러들에서 역할 검사가 없는 주소는 휴일과 휴직 목록뿐이다")
    void onlyListEndpointsAreOpen() {
        // given
        List<String> open = new ArrayList<>();

        // when
        for (Map.Entry<String, Class<?>> entry : CONTROLLERS.entrySet()) {
            for (Method m : entry.getValue().getDeclaredMethods()) {
                boolean mapped = m.isAnnotationPresent(GetMapping.class) || m.isAnnotationPresent(PostMapping.class)
                        || m.isAnnotationPresent(PutMapping.class) || m.isAnnotationPresent(DeleteMapping.class)
                        || m.isAnnotationPresent(PatchMapping.class);
                if (mapped && !m.isAnnotationPresent(AuthRole.class)) {
                    open.add(entry.getKey() + "." + m.getName());
                }
            }
        }

        // then
        assertThat(open).containsExactlyInAnyOrder("Holiday.list", "Recess.list", "User.updateUser", "User.changePassword",
                "User.getMyProfile", "User.withdraw", "User.sendEmailCode");
    }

    private MockMvc userMvc(UserService userService, Long actorId) {
        HandlerMethodArgumentResolver authUser = new HandlerMethodArgumentResolver() {
            @Override
            public boolean supportsParameter(MethodParameter parameter) {
                return parameter.hasParameterAnnotation(AuthUser.class);
            }

            @Override
            public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer,
                                          NativeWebRequest webRequest, WebDataBinderFactory binderFactory) {
                return actorId;
            }
        };
        return MockMvcBuilders.standaloneSetup(new UserController(userService, mock(com.sleekydz86.domain.user.service.AccountSuspensionService.class),
                mock(com.sleekydz86.domain.user.service.EmailOwnershipService.class)))
                .setCustomArgumentResolvers(authUser)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    private UsernamePasswordAuthenticationToken as(String role) {
        return new UsernamePasswordAuthenticationToken("user", null, List.of(new SimpleGrantedAuthority("ROLE_" + role)));
    }

    @Test
    @DisplayName("다른 직원의 정보는 일반 직원이 고칠 수 없다")
    void otherUserUpdateIs403() throws Exception {
        // given
        UserService userService = mock(UserService.class);

        // when
        MvcResult result = userMvc(userService, 9L).perform(put("/api/users/5")
                .principal(as("DOCTOR")).contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"변경\"}")).andReturn();

        // then
        assertThat(result.getResponse().getStatus()).isEqualTo(403);
        assertThat(RejectionReason.of(result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8), result.getResponse().getErrorMessage()))
                .isEqualTo("ACCESS_FORBIDDEN 본인 정보만 수정할 수 있습니다.");
        verify(userService, never()).updateUser(anyLong(), anyLong(), any());
    }

    @Test
    @DisplayName("본인 정보는 고칠 수 있다")
    void selfUpdateIsAllowed() throws Exception {
        // given
        UserService userService = mock(UserService.class);
        org.mockito.Mockito.when(userService.updateUser(anyLong(), anyLong(), any())).thenReturn(mock(UserEntity.class));

        // when
        userMvc(userService, 9L).perform(put("/api/users/9")
                .principal(as("NURSE")).contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"변경\"}")).andReturn();

        // then
        verify(userService).updateUser(anyLong(), anyLong(), any());
    }

    @Test
    @DisplayName("관리자는 다른 직원의 정보를 고칠 수 있다")
    void adminUpdatesOtherUser() throws Exception {
        // given
        UserService userService = mock(UserService.class);
        org.mockito.Mockito.when(userService.updateUser(anyLong(), anyLong(), any())).thenReturn(mock(UserEntity.class));

        // when
        userMvc(userService, 9L).perform(put("/api/users/5")
                .principal(as("ADMIN")).contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"변경\"}")).andReturn();

        // then
        verify(userService).updateUser(anyLong(), anyLong(), any());
    }

    @Test
    @DisplayName("다른 직원의 비밀번호는 관리자도 이 주소로 바꿀 수 없다")
    void passwordChangeOnlyForSelf() throws Exception {
        // given
        UserService userService = mock(UserService.class);
        String body = "{\"oldPassword\":\"old-pass1\",\"newPassword\":\"new-pass12\"}";

        // when
        MvcResult other = userMvc(userService, 9L).perform(post("/api/users/5/password")
                .principal(as("ADMIN")).contentType(MediaType.APPLICATION_JSON).content(body)).andReturn();
        MvcResult self = userMvc(userService, 9L).perform(post("/api/users/9/password")
                .principal(as("DOCTOR")).contentType(MediaType.APPLICATION_JSON).content(body)).andReturn();

        // then
        assertThat(other.getResponse().getStatus()).isEqualTo(403);
        assertThat(RejectionReason.of(other.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8), other.getResponse().getErrorMessage()))
                .isEqualTo("ACCESS_FORBIDDEN 본인 비밀번호만 바꿀 수 있습니다.");
        assertThat(self.getResponse().getStatus()).isEqualTo(200);
        verify(userService).changePassword(9L, "old-pass1", "new-pass12");
    }
}
