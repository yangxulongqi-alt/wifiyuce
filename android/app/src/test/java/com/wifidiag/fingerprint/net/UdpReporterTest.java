package com.wifidiag.fingerprint.net;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;

public class UdpReporterTest {

    @Test
    public void sendsPayloadToUdpReceiver() throws Exception {
        try (DatagramSocket receiver = new DatagramSocket(0,
                InetAddress.getByName("127.0.0.1"))) {
            receiver.setSoTimeout(3000);
            int port = receiver.getLocalPort();
            String payload = "{\"device_id\":\"robot_001\",\"floor\":23}";

            UdpReporter.Outcome outcome = new UdpReporter().send(
                    "127.0.0.1", port, payload);
            assertTrue(outcome.message, outcome.success);

            byte[] buffer = new byte[1024];
            DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
            receiver.receive(packet);
            String received = new String(packet.getData(), 0, packet.getLength(),
                    StandardCharsets.UTF_8);
            assertEquals(payload, received);
        }
    }

    @Test
    public void invalidHostReturnsFailureWithoutThrowing() {
        UdpReporter.Outcome outcome = new UdpReporter().send(
                "not a valid host name!", 9999, "{}");
        assertTrue(!outcome.success);
        assertTrue(outcome.message.startsWith("UDP 发送失败"));
    }
}
