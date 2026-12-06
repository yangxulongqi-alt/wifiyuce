package com.wifidiag.fingerprint;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** 第一阶段 AP 列表适配器：只展示真实扫描字段。 */
public class ApListAdapter extends RecyclerView.Adapter<ApListAdapter.Holder> {

    private final List<WifiAp> items = new ArrayList<>();

    public void setItems(List<WifiAp> aps) {
        items.clear();
        if (aps != null) {
            items.addAll(aps);
        }
        notifyDataSetChanged();
    }

    public int itemCount() {
        return items.size();
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_ap, parent, false);
        return new Holder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        WifiAp ap = items.get(position);
        String name = ap.ssid == null || ap.ssid.isEmpty() ? "(隐藏 SSID)" : ap.ssid;
        holder.ssid.setText(name);
        holder.rssi.setText(String.format(Locale.US, "%d dBm", ap.rssi));
        holder.bssid.setText(ap.bssid);

        StringBuilder meta = new StringBuilder();
        if (ap.channel > 0) {
            meta.append("ch ").append(ap.channel);
        }
        if (ap.band != null && !ap.band.isEmpty()) {
            if (meta.length() > 0) meta.append(" · ");
            meta.append(ap.band);
        }
        if (ap.frequency > 0) {
            if (meta.length() > 0) meta.append(" · ");
            meta.append(ap.frequency).append(" MHz");
        }
        holder.meta.setText(meta);

        StringBuilder security = new StringBuilder("安全: ").append(ap.security);
        int widthMhz = ScanMath.channelWidthMhz(ap.channelWidth);
        if (widthMhz > 0) {
            security.append(" · 带宽 ").append(widthMhz).append(" MHz");
        }
        holder.security.setText(security);
        holder.timestamp.setText("扫描时间戳: " + ap.timestamp + " μs");
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class Holder extends RecyclerView.ViewHolder {
        final TextView ssid;
        final TextView rssi;
        final TextView bssid;
        final TextView meta;
        final TextView security;
        final TextView timestamp;

        Holder(@NonNull View itemView) {
            super(itemView);
            ssid = itemView.findViewById(R.id.txt_ssid);
            rssi = itemView.findViewById(R.id.txt_rssi);
            bssid = itemView.findViewById(R.id.txt_bssid);
            meta = itemView.findViewById(R.id.txt_meta);
            security = itemView.findViewById(R.id.txt_security);
            timestamp = itemView.findViewById(R.id.txt_timestamp);
        }
    }
}
