package com.wifidiag.fingerprint.net;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;

/** UDP 单次发送。纯 Java，便于 JVM 单元测试。 */
public final class UdpReporter {

    public static final class Outcome {
        public final boolean success;
        public final String message;
        public final long latencyMs;

        Outcome(boolean success, String message, long latencyMs) {
            this.success = success;
            this.message = message;
            this.latencyMs = latencyMs;
        }
    }

    public Outcome send(String host, int port, String payload) {
        long start = System.nanoTime();
        try (DatagramSocket socket = new DatagramSocket()) {
            InetAddress address = InetAddress.getByName(host);
            byte[] data = payload.getBytes(StandardCharsets.UTF_8);
            socket.send(new DatagramPacket(data, data.length, address, port));
            return new Outcome(true,
                    "UDP 已发送 " + data.length + " 字节", elapsedMs(start));
        } catch (Exception e) {
            String message = e.getMessage();
            return new Outcome(false, "UDP 发送失败："
                    + (message == null || message.isEmpty()
                    ? e.getClass().getSimpleName() : message), elapsedMs(start));
        }
    }

    private static long elapsedMs(long startNanos) {
        return Math.max(0L, (System.nanoTime() - startNanos) / 1_000_000L);
    }
}
