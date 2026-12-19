package com.sleekydz86.emrclinical;

import com.sleekydz86.core.event.domain.PatientRegisteredEvent;
import com.sleekydz86.domain.patient.dto.PatientRegisterRequest;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.domain.patient.numbering.PatientNumberCounterEntity;
import com.sleekydz86.domain.patient.numbering.PatientNumberCounterRepository;
import com.sleekydz86.domain.patient.service.PatientService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEvent;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.transaction.annotation.Transactional;

import java.lang.reflect.Field;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(classes = EmrClinicalApplicationTests.TestApp.class)
@ActiveProfiles("test")
@Transactional
@RecordApplicationEvents
@org.junit.jupiter.api.extension.ExtendWith(VerifiedTenant.class)
class PatientRegisteredEventPublishTest {

    private static final String RRN = "910202-2345678";
    private static final String NAME = "이벤트환자";

    @Autowired
    private PatientService patientService;

    @Autowired
    private PatientNumberCounterRepository counterRepository;

    @Autowired
    private ApplicationEvents applicationEvents;

    @Test
    @DisplayName("환자를 등록하면 환자 번호만 담은 등록 이벤트가 한 번 발행된다")
    void publishesEventWithPatientNumberOnly() throws IllegalAccessException {
        // given
        counterRepository.save(PatientNumberCounterEntity.start(PatientNumberCounterEntity.PATIENT, 9200000L));
        PatientRegisterRequest request = PatientRegisterRequest.of(
                NAME, RRN, "F", LocalDate.of(1991, 2, 2), "event-1@example.com", "010-7777-8888", "N", null);

        // when
        PatientEntity saved = patientService.registerPatient(request);

        // then
        List<PatientRegisteredEvent> events = applicationEvents.stream(PatientRegisteredEvent.class).toList();
        assertThat(events).hasSize(1);
        PatientRegisteredEvent event = events.get(0);
        assertThat(event.getPatientNo()).isEqualTo(saved.getPatientNoValue());
        StringBuilder everything = new StringBuilder(event.toString());
        for (Field field : PatientRegisteredEvent.class.getDeclaredFields()) {
            field.setAccessible(true);
            everything.append(field.get(event));
        }
        assertThat(everything.toString()).doesNotContain(NAME).doesNotContain(RRN).doesNotContain("9102022345678");
        assertThat(applicationEvents.stream(ApplicationEvent.class).map(Object::toString).toList())
                .noneMatch(text -> text.contains(RRN) || text.contains("9102022345678"));
    }
}
