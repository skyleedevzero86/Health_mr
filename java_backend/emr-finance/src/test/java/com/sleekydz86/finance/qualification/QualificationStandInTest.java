package com.sleekydz86.finance.qualification;

import com.sleekydz86.finance.qualification.standin.QualificationStandInConfig;
import com.sleekydz86.finance.qualification.standin.QualificationStandInServer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class QualificationStandInTest {

    private final HttpClient client = HttpClient.newHttpClient();
    private final String address = "http://127.0.0.1:" + freePort();
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(QualificationStandInConfig.class)
            .withPropertyValues("qualification.mock-api-url=" + address);

    @ParameterizedTest
    @CsvSource({"/health,0,일반", "/health,5,일반", "/medical-assistance,6,1종", "/medical-assistance,7,2종", "/basic-livelihood,8,생계급여"})
    @DisplayName("주민번호 끝자리에 따라 정해진 자격으로 답한다")
    void answersByLastDigit(String path, int digit, String type) throws Exception {
        // given
        try (QualificationStandInServer desk = new QualificationStandInServer(address)) {
            desk.start();

            // when
            HttpResponse<String> answer = ask(path, "900101-100000" + digit);

            // then
            assertThat(answer.statusCode()).isEqualTo(200);
            assertThat(answer.body()).isEqualTo("{\"eligible\":true,\"type\":\"" + type + "\"}");
        }
    }

    @Test
    @DisplayName("끝자리가 9 면 세 자격이 모두 없다고 답하고 형식이 틀리면 400 이다")
    void answersNoneAndRejectsBadRequest() throws Exception {
        // given
        try (QualificationStandInServer desk = new QualificationStandInServer(address)) {
            desk.start();

            // when
            HttpResponse<String> health = ask("/health", "9001011000009");
            HttpResponse<String> assistance = ask("/medical-assistance", "9001011000009");
            HttpResponse<String> livelihood = ask("/basic-livelihood", "9001011000009");
            HttpResponse<String> broken = ask("/health", "900101");

            // then
            assertThat(new String[]{health.body(), assistance.body(), livelihood.body()}).containsOnly("{\"eligible\":false}");
            assertThat(broken.statusCode()).isEqualTo(400);
        }
    }

    @Test
    @DisplayName("끄면 연결이 거절되고 다시 켜면 같은 주소로 답한다")
    void stopsAndReturns() throws Exception {
        // given
        try (QualificationStandInServer desk = new QualificationStandInServer(address)) {
            desk.start();

            // when
            desk.stop();

            // then
            assertThatThrownBy(() -> ask("/health", "9001011000000")).isInstanceOf(IOException.class);
            desk.start();
            assertThat(ask("/health", "9001011000000").statusCode()).isEqualTo(200);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://127.0.0.1:18099", "http://10.0.0.5:18099", "http://127.0.0.1:1", "http://127.0.0.1", "http://127.0.0.1:18099/api", "http://127.0.0.1:18099/"})
    @DisplayName("같은 서버 안의 주소가 아니면 켜지 않는다")
    void refusesOutsideAddress(String url) {
        // given when then
        assertThatThrownBy(() -> new QualificationStandInServer(url)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("설정으로 켜지 않으면 만들지 않고 운영 설정에서는 켜면 앱이 뜨지 않는다")
    void isOffByDefaultAndRefusedInProduction() {
        // given when then
        runner.run(context -> assertThat(context).doesNotHaveBean(QualificationStandInServer.class));
        runner.withPropertyValues("qualification.stand-in.enabled=true", "spring.profiles.active=dev")
                .run(context -> assertThat(context).hasSingleBean(QualificationStandInServer.class));
        for (String profiles : java.util.List.of("", "prod", "live", "dev,prod")) {
            runner.withPropertyValues("qualification.stand-in.enabled=true", "spring.profiles.active=" + profiles)
                    .run(context -> assertThat(context).hasFailed().getFailure().hasRootCauseInstanceOf(IllegalStateException.class));
        }
    }

    private HttpResponse<String> ask(String path, String rrn) throws IOException, InterruptedException {
        return client.send(HttpRequest.newBuilder(URI.create(address + path))
                .POST(HttpRequest.BodyPublishers.ofString("{\"patientRrn\":\"" + rrn + "\"}")).build(), HttpResponse.BodyHandlers.ofString());
    }

    private static int freePort() {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        } catch (IOException error) {
            throw new IllegalStateException(error);
        }
    }
}
