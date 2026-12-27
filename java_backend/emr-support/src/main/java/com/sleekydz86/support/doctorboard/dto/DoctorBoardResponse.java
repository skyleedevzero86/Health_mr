package com.sleekydz86.support.doctorboard.dto;

import com.sleekydz86.emrclinical.checkin.dto.DepartmentVisitResponse;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

public record DoctorBoardResponse(
        @Schema(description = "진료과별 오늘 접수와 예약 건수") List<DepartmentVisitResponse> departments,
        @Schema(description = "의사별 상태와 대기 환자") List<Doctor> doctors,
        @Schema(description = "검사 종류별 오늘 검사 대기") List<Exam> exams
) {
    public record Doctor(
            @Schema(description = "의사 사용자 번호") Long doctorId,
            @Schema(description = "의사 이름") String doctorName,
            @Schema(description = "진료과 이름") String departmentName,
            @Schema(description = "화면에 보이는 상태") String state,
            @Schema(description = "진찰 중인 환자 수") int inTreatmentCount,
            @Schema(description = "진료 대기 환자") List<Patient> waiting,
            @Schema(description = "진료 중이며 검사 결과가 올라온 환자") List<Patient> resultWaiting
    ) {
    }

    public record Patient(
            @Schema(description = "진료 번호") Long treatmentId,
            @Schema(description = "가린 환자 이름") String displayName,
            @Schema(description = "호출했는지 여부") boolean called
    ) {
    }

    public record Exam(
            @Schema(description = "검사 항목에 적은 종류") String examinationType,
            @Schema(description = "이 종류의 검사 항목에 적힌 장소") List<String> locations,
            @Schema(description = "오늘 검사 예정이고 검사 일지와 결과가 없는 환자") List<ExamPatient> waiting,
            @Schema(description = "검사 일지는 있고 결과가 없는 환자") List<ExamPatient> resultWaiting
    ) {
    }

    public record ExamPatient(
            @Schema(description = "검사 예정 번호") Long scheduleId,
            @Schema(description = "가린 환자 이름") String displayName
    ) {
    }
}
