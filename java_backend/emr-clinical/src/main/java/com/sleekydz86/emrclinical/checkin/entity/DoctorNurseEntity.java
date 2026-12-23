package com.sleekydz86.emrclinical.checkin.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity(name = "DoctorNurse")
@Table(name = "doctor_nurse",
        uniqueConstraints = @UniqueConstraint(name = "uk_doctor_nurse", columnNames = {"intt_cd", "doctor_id", "nurse_id"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class DoctorNurseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "doctor_nurse_id")
    private Long doctorNurseId;

    @Column(name = "intt_cd", nullable = false, length = 10)
    private String inttCd;

    @Column(name = "doctor_id", nullable = false)
    private Long doctorId;

    @Column(name = "nurse_id", nullable = false)
    private Long nurseId;

    public DoctorNurseEntity(String inttCd, Long doctorId, Long nurseId) {
        this.inttCd = inttCd;
        this.doctorId = doctorId;
        this.nurseId = nurseId;
    }
}
