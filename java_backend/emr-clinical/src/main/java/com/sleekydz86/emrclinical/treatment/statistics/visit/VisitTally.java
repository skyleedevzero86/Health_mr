package com.sleekydz86.emrclinical.treatment.statistics.visit;

record VisitTally(int bucket, String department, Long doctorId, String doctor, long received, long completed,
                  long cancelled, long waitSeconds, long waited, long treatmentSeconds, long treated) {

    static final VisitTally ZERO = new VisitTally(0, null, null, null, 0, 0, 0, 0, 0, 0, 0);

    VisitTally plus(VisitTally other) {
        return new VisitTally(bucket, department, doctorId, doctor, received + other.received, completed + other.completed,
                cancelled + other.cancelled, waitSeconds + other.waitSeconds, waited + other.waited,
                treatmentSeconds + other.treatmentSeconds, treated + other.treated);
    }
}
