package com.wifidiag.fingerprint.net;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

public class HttpReporterTest {

    private TestHttpServer server;

    @After
    public void tearDown() throws Exception {
        if (server != null) {
            server.close();
            server = null;
        }
    }

    @Test
    public void postsJsonAndReceivesSuccess() throws Exception {
        AtomicReference<String> received = new AtomicReference<>("");
        server = new TestHttpServer((method, path, body) -> {
            received.set(method + " " + path + " " + body);
            return new TestHttpServer.Response(200, "{\"ok\":true}");
        });
        String payload = "{\"device_id\":\"robot_001\",\"floor\":23}";

        HttpReporter.Outcome outcome = new HttpReporter().send(
                server.url("/report"), payload, 2000, 0);

        assertTrue(outcome.message, outcome.success);
        assertEquals(200, outcome.statusCode);
        assertEquals(1, outcome.attempts);
        assertEquals("POST /report " + payload, received.get());
    }

    @Test
    public void retriesServerErrorsUntilSuccess() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        server = new TestHttpServer((method, path, body) -> {
            int call = calls.incrementAndGet();
            return new TestHttpServer.Response(call <= 2 ? 500 : 200,
                    "attempt-" + call);
        });

        HttpReporter.Outcome outcome = new HttpReporter().send(
                server.url("/retry"), "{}", 2000, 2);

        assertTrue(outcome.message, outcome.success);
        assertEquals(3, outcome.attempts);
        assertEquals(3, calls.get());
    }

    @Test
    public void doesNotRetryClientErrors() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        server = new TestHttpServer((method, path, body) -> {
            calls.incrementAndGet();
            return new TestHttpServer.Response(400, "bad request");
        });

        HttpReporter.Outcome outcome = new HttpReporter().send(
                server.url("/bad"), "{}", 2000, 5);

        assertFalse(outcome.success);
        assertEquals(400, outcome.statusCode);
        assertEquals(1, outcome.attempts);
        assertEquals(1, calls.get());
    }

    /** 极简 HTTP/1.1 测试服务器，避免依赖 JDK 的 com.sun.net.httpserver 模块。 */
    private static final class TestHttpServer implements AutoCloseable {

        interface Handler {
            Response handle(String method, String path, String body) throws IOException;
        }

        static final class Response {
            final int code;
            final String body;

            Response(int code, String body) {
                this.code = code;
                this.body = body == null ? "" : body;
            }
        }

        private final ServerSocket serverSocket;
        private final Thread thread;
        private volatile boolean running = true;

        TestHttpServer(Handler handler) throws IOException {
            serverSocket = new ServerSocket(0, 50,
                    InetAddress.getByName("127.0.0.1"));
            thread = new Thread(() -> {
                while (running) {
                    try (Socket socket = serverSocket.accept()) {
                        socket.setSoTimeout(3000);
                        handleConnection(socket, handler);
                    } catch (IOException e) {
                        if (running) {
                            // 测试服务器异常时退出循环，避免空转。
                            return;
                        }
                    }
                }
            }, "test-http-server");
            thread.setDaemon(true);
            thread.start();
        }

        String url(String path) {
            return "http://127.0.0.1:" + serverSocket.getLocalPort() + path;
        }

        @Override
        public void close() throws Exception {
            running = false;
            serverSocket.close();
            thread.join(1000);
        }

        private static void handleConnection(Socket socket, Handler handler)
                throws IOException {
            InputStream in = socket.getInputStream();
            ByteArrayOutputStream header = new ByteArrayOutputStream();
            int matched = 0;
            while (matched < 4 && header.size() < 16384) {
                int b = in.read();
                if (b == -1) {
                    return;
                }
                header.write(b);
                if ((matched == 0 || matched == 2) && b == '\r') {
                    matched++;
                } else if ((matched == 1 || matched == 3) && b == '\n') {
                    matched++;
                } else {
                    matched = 0;
                }
            }
            String headerText = new String(header.toByteArray(),
                    StandardCharsets.ISO_8859_1);
            String[] lines = headerText.split("\r\n");
            String[] requestLine = lines[0].split(" ");
            String method = requestLine.length > 0 ? requestLine[0] : "";
            String path = requestLine.length > 1 ? requestLine[1] : "/";
            int contentLength = 0;
            for (String line : lines) {
                int colon = line.indexOf(':');
                if (colon > 0 && "content-length".equalsIgnoreCase(
                        line.substring(0, colon).trim())) {
                    try {
                        contentLength = Integer.parseInt(line.substring(colon + 1).trim());
                    } catch (NumberFormatException ignored) {
                        contentLength = 0;
                    }
                }
            }
            byte[] body = new byte[Math.max(0, contentLength)];
            int offset = 0;
            while (offset < body.length) {
                int read = in.read(body, offset, body.length - offset);
                if (read == -1) {
                    break;
                }
                offset += read;
            }
            String bodyText = new String(body, 0, offset, StandardCharsets.UTF_8);
            Response response = handler.handle(method, path, bodyText);
            byte[] responseBody = response.body.getBytes(StandardCharsets.UTF_8);
            String reason = response.code >= 200 && response.code < 300
                    ? "OK" : "Error";
            String head = "HTTP/1.1 " + response.code + " " + reason + "\r\n"
                    + "Content-Type: application/json\r\n"
                    + "Content-Length: " + responseBody.length + "\r\n"
                    + "Connection: close\r\n\r\n";
            OutputStream out = socket.getOutputStream();
            out.write(head.getBytes(StandardCharsets.ISO_8859_1));
            out.write(responseBody);
            out.flush();
        }
    }
}
