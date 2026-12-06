package com.wifidiag.fingerprint.ui;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.wifidiag.fingerprint.R;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** 实时 AP 监视器：BSSID / SSID / RSSI / 频率 / 首见 / 最近见。 */
public class MonitorAdapter extends RecyclerView.Adapter<MonitorAdapter.Holder> {

    public static final class Entry {
        public String bssid = "";
        public String ssid = "";
        public int rssi;
        public int frequency;
        public int channel;
        public String band = "";
        public long firstSeen;
        public long lastSeen;
    }

    private final List<Entry> items = new ArrayList<>();
    private final SimpleDateFormat timeFormat =
            new SimpleDateFormat("HH:mm:ss", Locale.getDefault());

    public void setItems(List<Entry> entries) {
        items.clear();
        if (entries != null) {
            items.addAll(entries);
        }
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_monitor, parent, false);
        return new Holder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        Entry entry = items.get(position);
        holder.ssid.setText(entry.ssid == null || entry.ssid.isEmpty()
                ? "(隐藏 SSID)" : entry.ssid);
        holder.rssi.setText(String.format(Locale.US, "%d dBm", entry.rssi));

        Signal signal = signalFor(entry.rssi);
        holder.signal.setText(signal.label);
        holder.signal.setTextColor(ContextCompat.getColor(holder.itemView.getContext(),
                signal.colorRes));

        holder.bssid.setText(entry.bssid);

        StringBuilder meta = new StringBuilder();
        if (entry.channel > 0) {
            meta.append("ch ").append(entry.channel);
        }
        if (entry.band != null && !entry.band.isEmpty()) {
            if (meta.length() > 0) {
                meta.append(" · ");
            }
            meta.append(entry.band);
        }
        if (entry.frequency > 0) {
            if (meta.length() > 0) {
                meta.append(" · ");
            }
            meta.append(entry.frequency).append(" MHz");
        }
        holder.meta.setText(meta);

        holder.seen.setText("首见 " + timeFormat.format(new Date(entry.firstSeen))
                + " · 最近 " + timeFormat.format(new Date(entry.lastSeen)));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    private static Signal signalFor(int rssi) {
        if (rssi >= -55) {
            return new Signal("强", R.color.signal_strong);
        }
        if (rssi >= -67) {
            return new Signal("良好", R.color.signal_good);
        }
        if (rssi >= -80) {
            return new Signal("一般", R.color.signal_fair);
        }
        return new Signal("弱", R.color.signal_weak);
    }

    private static final class Signal {
        final String label;
        final int colorRes;

        Signal(String label, int colorRes) {
            this.label = label;
            this.colorRes = colorRes;
        }
    }

    static class Holder extends RecyclerView.ViewHolder {
        final TextView ssid;
        final TextView rssi;
        final TextView signal;
        final TextView bssid;
        final TextView meta;
        final TextView seen;

        Holder(@NonNull View itemView) {
            super(itemView);
            ssid = itemView.findViewById(R.id.txt_ssid);
            rssi = itemView.findViewById(R.id.txt_rssi);
            signal = itemView.findViewById(R.id.txt_signal);
            bssid = itemView.findViewById(R.id.txt_bssid);
            meta = itemView.findViewById(R.id.txt_meta);
            seen = itemView.findViewById(R.id.txt_seen);
        }
    }
}
