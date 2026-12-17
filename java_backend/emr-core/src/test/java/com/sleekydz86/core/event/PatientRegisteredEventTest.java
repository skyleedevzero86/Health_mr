package com.sleekydz86.core.event;

import com.sleekydz86.core.event.domain.PatientRegisteredEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PatientRegisteredEventTest {

    @Test
    @DisplayName("환자 등록 이벤트는 환자 번호와 이벤트 메타데이터만 필드로 가진다")
    void carriesOnlyPatientNumberAndMetadata() {
        // given
        Class<PatientRegisteredEvent> type = PatientRegisteredEvent.class;

        // when
        List<String> fields = Arrays.stream(type.getDeclaredFields()).map(Field::getName).toList();

        // then
        assertThat(fields).containsExactlyInAnyOrder("eventId", "occurredAt", "patientNo");
    }

    @Test
    @DisplayName("환자 등록 이벤트에는 주민번호와 이름을 꺼내는 접근자가 없다")
    void exposesNoRrnOrNameAccessor() {
        // given
        Class<PatientRegisteredEvent> type = PatientRegisteredEvent.class;

        // when
        List<String> methods = Arrays.stream(type.getDeclaredMethods()).map(Method::getName).toList();

        // then
        assertThat(methods).doesNotContain("getPatientRrn", "getPatientName");
    }

    @Test
    @DisplayName("환자 등록 이벤트의 생성자는 환자 번호 하나만 받는다")
    void constructorTakesOnlyPatientNumber() {
        // given
        Class<PatientRegisteredEvent> type = PatientRegisteredEvent.class;

        // when
        List<List<Class<?>>> signatures = Arrays.stream(type.getDeclaredConstructors())
                .map(constructor -> List.<Class<?>>of(constructor.getParameterTypes())).toList();

        // then
        assertThat(signatures).containsExactly(List.of(Long.class));
    }
}
