package com.sleekydz86.fhir.hl7v2.mllp;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;

public final class MllpClient {

    private final String host;
    private final int port;
    private final int timeoutMillis;
    private final int maxFrameBytes;

    public MllpClient(String host, int port, int timeoutMillis, int maxFrameBytes) {
        this.host = host;
        this.port = port;
        this.timeoutMillis = timeoutMillis;
        this.maxFrameBytes = maxFrameBytes;
    }

    public String send(String message) throws IOException {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), timeoutMillis);
            socket.setSoTimeout(timeoutMillis);
            MllpFraming.write(socket.getOutputStream(), message);
            String ack = MllpFraming.read(socket.getInputStream(), maxFrameBytes);
            if (ack == null) {
                throw new MllpProtocolException("응답 없이 연결이 닫혔습니다.");
            }
            return ack;
        }
    }
}
