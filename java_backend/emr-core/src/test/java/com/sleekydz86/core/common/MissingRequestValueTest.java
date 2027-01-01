package com.sleekydz86.core.common;

import com.sleekydz86.core.common.exception.handler.GlobalExceptionHandler;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

class MissingRequestValueTest {

    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new Sample()).setControllerAdvice(new GlobalExceptionHandler()).build();

    @ParameterizedTest(name = "{0} 이름={1} 응답={2}")
    @CsvSource({"/day,day,400", "/day?day=,day,400", "/day?day=2026-12-01,-,200", "/header,X-Request-Key,400", "/file,file,400", "/broken,-,500"})
    @DisplayName("필수 값을 빼면 400 과 빠진 이름을 알려 주고 서버 안의 오류는 500 그대로다")
    void answersMissingValue(String path, String name, int status) throws Exception {
        // given
        var call = path.equals("/file") ? multipart(path) : request(HttpMethod.POST, java.net.URI.create(path));

        // when
        var response = mvc.perform(call).andReturn().getResponse();

        // then
        String body = response.getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertThat(response.getStatus()).isEqualTo(status);
        assertThat(body.contains("VALIDATION_ERROR")).isEqualTo(status == 400);
        if (status == 400) {
            assertThat(body).contains(name, "필수 값입니다.").doesNotContain("Exception");
        }
    }

    @RestController
    @RequestMapping
    static class Sample {
        @PostMapping("/day")
        String day(@RequestParam("day") LocalDate day) {
            return day.toString();
        }

        @PostMapping("/header")
        String header(@RequestHeader("X-Request-Key") String key) {
            return key;
        }

        @PostMapping("/file")
        String file(@RequestPart("file") MultipartFile file) {
            return file.getName();
        }

        @PostMapping("/broken")
        String broken() {
            throw new IllegalStateException("broken");
        }
    }
}
