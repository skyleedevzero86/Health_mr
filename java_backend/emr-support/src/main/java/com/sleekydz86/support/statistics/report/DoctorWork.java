package com.sleekydz86.support.statistics.report;

import java.time.LocalDateTime;

record DoctorWork(Long doctorId, String name, long days, LocalDateTime started, LocalDateTime finished) {
}
