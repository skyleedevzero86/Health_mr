package com.sleekydz86.emrclinical.treatment.statistics.clickhouse;

import com.clickhouse.client.api.Client;
import com.clickhouse.client.api.http.ClickHouseHttpProto;
import com.clickhouse.client.api.internal.HttpAPIClientHelper;
import com.clickhouse.jdbc.ConnectionImpl;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.client5.http.protocol.HttpClientContext;
import org.apache.hc.core5.http.EntityDetails;
import org.apache.hc.core5.http.Header;
import org.apache.hc.core5.http.HttpException;
import org.apache.hc.core5.http.HttpResponse;
import org.apache.hc.core5.http.HttpStatus;
import org.apache.hc.core5.http.io.SocketConfig;
import org.apache.hc.core5.http.protocol.HttpContext;
import org.apache.hc.core5.io.CloseMode;
import org.apache.hc.core5.util.TimeValue;
import org.apache.hc.core5.util.Timeout;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.lang.reflect.Field;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.util.Properties;

public class SingleSendDataSource extends DriverManagerDataSource {

    private static final String SOCKET_TIMEOUT = "socket_timeout";

    private final Duration connectTimeout;
    private final Duration readTimeout;

    public SingleSendDataSource(String url, String username, String password, Duration connectTimeout, Duration readTimeout) {
        super(url, username, password);
        this.connectTimeout = connectTimeout;
        this.readTimeout = readTimeout;
        Properties properties = new Properties();
        properties.setProperty(SOCKET_TIMEOUT, String.valueOf(readTimeout.toMillis()));
        setConnectionProperties(properties);
    }

    @Override
    protected Connection getConnectionFromDriverManager(String url, Properties properties) throws SQLException {
        Connection connection = super.getConnectionFromDriverManager(url, properties);
        try {
            replaceHttpClient(connection.unwrap(ConnectionImpl.class).getClient());
            return connection;
        } catch (ReflectiveOperationException | RuntimeException | SQLException e) {
            connection.close();
            throw new SQLException("자동 재전송을 끈 접속을 만들지 못해 조회하지 않습니다", e);
        }
    }

    private void replaceHttpClient(Client client) throws ReflectiveOperationException {
        Object helper = field(Client.class, "httpClientHelper").get(client);
        Field httpClient = field(HttpAPIClientHelper.class, "httpClient");
        CloseableHttpClient before = (CloseableHttpClient) httpClient.get(helper);
        httpClient.set(helper, singleSendClient());
        before.close(CloseMode.IMMEDIATE);
    }

    private CloseableHttpClient singleSendClient() {
        return HttpClients.custom()
                .setConnectionManager(PoolingHttpClientConnectionManagerBuilder.create()
                        .setDefaultSocketConfig(SocketConfig.custom().setSoTimeout(Timeout.of(readTimeout)).build())
                        .setDefaultConnectionConfig(ConnectionConfig.custom()
                                .setConnectTimeout(Timeout.of(connectTimeout))
                                .setValidateAfterInactivity(TimeValue.ZERO_MILLISECONDS)
                                .build())
                        .build())
                .disableAutomaticRetries()
                .disableRedirectHandling()
                .addResponseInterceptorLast(SingleSendDataSource::requireClickHouseAnswer)
                .build();
    }

    private static void requireClickHouseAnswer(HttpResponse response, EntityDetails body, HttpContext context) throws HttpException {
        if (response.getCode() >= HttpStatus.SC_CLIENT_ERROR) {
            return;
        }
        Header answered = response.getFirstHeader(ClickHouseHttpProto.HEADER_QUERY_ID);
        Header sent = HttpClientContext.cast(context).getRequest().getFirstHeader(ClickHouseHttpProto.HEADER_QUERY_ID);
        boolean endKnown = body != null && (body.isChunked() || body.getContentLength() >= 0);
        if (response.getCode() != HttpStatus.SC_OK || !endKnown || answered == null
                || sent != null && !sent.getValue().equals(answered.getValue())) {
            throw new HttpException("ClickHouse 가 이 조회에 한 답인지 확인할 수 없습니다. 상태=" + response.getCode());
        }
    }

    private static Field field(Class<?> owner, String name) throws NoSuchFieldException {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }
}
