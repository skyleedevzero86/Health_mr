package com.sleekydz86.core.common;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.sleekydz86.core.common.exception.handler.GlobalExceptionHandler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.slf4j.LoggerFactory;
import org.springframework.beans.ConversionNotSupportedException;
import org.springframework.beans.TypeMismatchException;
import org.springframework.http.HttpMethod;
import org.springframework.http.converter.HttpMessageConversionException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.time.DayOfWeek;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

class UnreadableRequestTest {

    private static final String SECRET = "0013001234567";

    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new Sample()).setControllerAdvice(new GlobalExceptionHandler()).build();
    private Logger logger;
    private ListAppender<ILoggingEvent> logs;

    @BeforeEach
    void capture() {
        logger = (Logger) LoggerFactory.getLogger(GlobalExceptionHandler.class);
        logs = new ListAppender<>();
        logs.start();
        logger.addAppender(logs);
    }

    @AfterEach
    void release() {
        logger.detachAppender(logs);
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', value = {
            "본문 없음|POST|/form|application/json||BAD_REQUEST",
            "JSON 이 아님|POST|/form|application/json|0013001234567{|BAD_REQUEST",
            "날짜가 아님|POST|/form|application/json|{\"day\":\"0013001234567\"}|BAD_REQUEST",
            "없는 선택값|POST|/form|application/json|{\"week\":\"0013001234567\"}|BAD_REQUEST",
            "다른 형식의 본문|POST|/form|text/plain|0013001234567|BAD_REQUEST",
            "숫자가 아닌 주소|GET|/item/0013001234567x|||VALIDATION_ERROR",
            "숫자가 아닌 조건|GET|/search?size=0013001234567x|||VALIDATION_ERROR"})
    @DisplayName("읽을 수 없는 요청은 400 으로 답하고 받은 값을 응답과 기록에 남기지 않는다")
    void answersBadRequest(String title, String method, String path, String type, String body, String code) throws Exception {
        // given
        var call = request(HttpMethod.valueOf(method), java.net.URI.create(path));
        if (type != null) {
            call.contentType(type);
        }
        if (body != null) {
            call.content(body);
        }

        // when
        var response = mvc.perform(call).andReturn().getResponse();

        // then
        String answer = response.getContentAsString(StandardCharsets.UTF_8);
        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(answer).contains("\"status\":400", "\"errorCode\":\"" + code + "\"", "\"message\"", "\"timestamp\"", "\"path\"")
                .doesNotContain("Exception").doesNotContain("java.");
        assertThat(answer.replace(path.split("\\?")[0], "")).doesNotContain(SECRET);
        assertThat(logs.list).hasSize(1);
        assertThat(logs.list.get(0).getLevel()).isEqualTo(Level.WARN);
        assertThat(logs.list.get(0).getFormattedMessage()).doesNotContain(SECRET);
        assertThat(logs.list.get(0).getThrowableProxy()).isNull();
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({"/broken/state", "/broken/convert", "/broken/mismatch", "/broken/definition"})
    @DisplayName("서버 안의 오류는 이름이 비슷한 변환 오류라도 500 으로 답하고 오류로 기록한다")
    void keepsServerError(String path) throws Exception {
        // given
        var call = request(HttpMethod.GET, java.net.URI.create(path));

        // when
        var response = mvc.perform(call).andReturn().getResponse();

        // then
        assertThat(response.getStatus()).isEqualTo(500);
        assertThat(response.getContentAsString(StandardCharsets.UTF_8)).contains("INTERNAL_SERVER_ERROR").doesNotContain(SECRET);
        assertThat(logs.list).hasSize(1);
        assertThat(logs.list.get(0).getLevel()).isEqualTo(Level.ERROR);
    }

    @Test
    @DisplayName("올바른 요청은 그대로 처리한다")
    void acceptsReadableRequest() throws Exception {
        // given
        var form = request(HttpMethod.POST, java.net.URI.create("/form")).contentType("application/json")
                .content("{\"day\":\"2026-12-01\",\"week\":\"MONDAY\"}");

        // when
        int posted = mvc.perform(form).andReturn().getResponse().getStatus();
        int read = mvc.perform(request(HttpMethod.GET, java.net.URI.create("/item/7"))).andReturn().getResponse().getStatus();
        int searched = mvc.perform(request(HttpMethod.GET, java.net.URI.create("/search?size=7"))).andReturn().getResponse().getStatus();

        // then
        assertThat(java.util.List.of(posted, read, searched)).containsOnly(200);
        assertThat(logs.list).isEmpty();
    }

    public record Form(LocalDate day, DayOfWeek week) {
    }

    @RestController
    static class Sample {
        @PostMapping("/form")
        String form(@RequestBody Form form) {
            return "ok";
        }

        @GetMapping("/item/{id}")
        String item(@PathVariable("id") Long id) {
            return "ok";
        }

        @GetMapping("/search")
        String search(@RequestParam("size") int size) {
            return "ok";
        }

        @GetMapping("/broken/{kind}")
        String broken(@PathVariable("kind") String kind) {
            throw switch (kind) {
                case "convert" -> new ConversionNotSupportedException("x", LocalDate.class, null);
                case "mismatch" -> new TypeMismatchException("x", LocalDate.class);
                case "definition" -> new HttpMessageConversionException("x");
                default -> new IllegalStateException("x");
            };
        }
    }
}
