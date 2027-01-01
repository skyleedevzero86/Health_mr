package com.sleekydz86.domain.common.page;

import com.sleekydz86.core.common.exception.custom.ValidationException;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.domain.user.entity.UserEntity;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

class StablePageTest {

    @Test
    @DisplayName("고른 정렬 뒤에 번호를 같은 방향으로 붙이고 쪽 번호와 쪽 크기는 그대로 둔다")
    void addsIdInSameDirection() {
        // given
        Pageable newest = PageRequest.of(3, 7, Sort.by(Sort.Direction.DESC, "createdDate"));
        Pageable unsorted = PageRequest.of(0, 20);

        // when
        Pageable stable = StablePage.of(newest, UserEntity.class, "id");
        Pageable plain = StablePage.of(unsorted, UserEntity.class, "id");

        // then
        assertThat(stable).isEqualTo(PageRequest.of(3, 7, Sort.by(Sort.Order.desc("createdDate"), Sort.Order.desc("id"))));
        assertThat(plain.getSort()).isEqualTo(Sort.by(Sort.Order.asc("id")));
    }

    @Test
    @DisplayName("번호로 이미 정렬했거나 쪽을 나누지 않는 요청은 바꾸지 않는다")
    void keepsRequestWithIdOrUnpaged() {
        // given
        Pageable byId = PageRequest.of(0, 5, Sort.by(Sort.Order.desc("id"), Sort.Order.asc("name")));

        // when
        Pageable kept = StablePage.of(byId, UserEntity.class, "id");
        Pageable unpaged = StablePage.of(Pageable.unpaged(), UserEntity.class, "id");

        // then
        assertThat(kept).isSameAs(byId);
        assertThat(unpaged.isUnpaged()).isTrue();
    }

    @Test
    @DisplayName("번호 항목의 이름이 id 가 아니어도 id 로 정렬하면 번호순으로 읽는다")
    void readsIdAsIdentifier() {
        // given
        Pageable requested = PageRequest.of(1, 5, Sort.by(Sort.Order.desc("id")));

        // when
        Pageable stable = StablePage.of(requested, PatientEntity.class, "patientNo.value");

        // then
        assertThat(stable).isEqualTo(PageRequest.of(1, 5, Sort.by(Sort.Order.desc("patientNo.value"))));
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"nothing", "patientName.length", "patientNo.nothing", "p.patientName", "1=1", "class", "patientRrnValue", "patientNoValue"})
    @DisplayName("없는 항목으로 정렬하면 400 으로 거절하고 요청한 글자를 안내에 되돌려 주지 않는다")
    void refusesUnknownProperty(String property) {
        // given
        Pageable requested = PageRequest.of(0, 5, Sort.by(property));

        // when
        Throwable refused = catchThrowable(() -> StablePage.of(requested, PatientEntity.class, "patientNo.value"));

        // then
        assertThat(refused).isInstanceOf(ValidationException.class).hasMessage("정렬 기준이 올바르지 않습니다.");
        assertThat(((ValidationException) refused).getHttpStatus()).isEqualTo(400);
    }

    @Test
    @DisplayName("마지막 묶음이 꽉 차도 다음 묶음을 한 번 더 확인하고 모든 줄을 순서대로 한 번씩 넘긴다")
    void readsEveryChunk() {
        // given
        List<Long> stored = LongStream.rangeClosed(1, 1000).boxed().toList();
        List<Long> starts = new ArrayList<>();
        List<Long> read = new ArrayList<>();

        // when
        RowChunks.<Long>forEach(last -> {
            long from = last == null ? 0 : last;
            starts.add(from);
            return stored.stream().filter(id -> id > from).limit(RowChunks.SIZE).toList();
        }, read::add);

        // then
        assertThat(read).isEqualTo(stored);
        assertThat(starts).containsExactly(0L, 500L, 1000L);
    }
}
