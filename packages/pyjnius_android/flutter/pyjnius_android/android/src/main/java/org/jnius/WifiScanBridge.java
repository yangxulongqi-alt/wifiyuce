package org.jnius;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.wifi.WifiManager;
import android.os.Build;
import org.json.JSONObject;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class WifiScanBridge {
    private static final ExecutorService SENDER = Executors.newSingleThreadExecutor();
    private static volatile BroadcastReceiver receiver;
    private static volatile int udpPort;

    private WifiScanBridge() {
    }

    public static synchronized void start(Context context, int port) {
        stop(context);
        udpPort = port;
        final Context appContext = context.getApplicationContext();
        receiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context ignored, Intent intent) {
                boolean updated = intent.getBooleanExtra(
                        WifiManager.EXTRA_RESULTS_UPDATED, false);
                notifyScanResultsAvailable(updated);
            }
        };
        IntentFilter filter = new IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            appContext.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            appContext.registerReceiver(receiver, filter);
        }
    }

    public static synchronized void stop(Context context) {
        if (receiver == null) {
            return;
        }
        try {
            context.getApplicationContext().unregisterReceiver(receiver);
        } catch (Exception ignored) {
        }
        receiver = null;
    }

    private static void notifyScanResultsAvailable(final boolean updated) {
        if (udpPort <= 0) {
            return;
        }
        SENDER.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    sendDatagram(updated);
                } catch (Exception e) {
                    e.printStackTrace();
                }
            }
        });
    }

    private static void sendDatagram(boolean updated) throws Exception {
        JSONObject payload = new JSONObject();
        payload.put("updated", updated);
        byte[] data = payload.toString().getBytes("UTF-8");
        DatagramSocket socket = new DatagramSocket();
        try {
            DatagramPacket packet = new DatagramPacket(
                    data, data.length, InetAddress.getByName("127.0.0.1"), udpPort);
            socket.send(packet);
        } finally {
            socket.close();
        }
    }
}
