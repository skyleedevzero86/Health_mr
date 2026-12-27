package com.sleekydz86.emrclinical.treatment.statistics.visit;

import java.util.List;

public record VisitReport(VisitStatisticsResponse statistics, List<DoctorVisits> doctors) {
}
