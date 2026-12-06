package com.wifidiag.fingerprint.ui;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.wifidiag.fingerprint.R;
import com.wifidiag.fingerprint.data.FingerprintPoint;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** 指纹建库页的采集点列表。 */
public class PointAdapter extends RecyclerView.Adapter<PointAdapter.Holder> {

    public interface Listener {
        void onPointClick(FingerprintPoint point);

        void onPointMore(FingerprintPoint point, View anchor);
    }

    private final List<FingerprintPoint> items = new ArrayList<>();
    private final Listener listener;
    private final SimpleDateFormat timeFormat =
            new SimpleDateFormat("MM-dd HH:mm", Locale.getDefault());

    public PointAdapter(Listener listener) {
        this.listener = listener;
    }

    public void setItems(List<FingerprintPoint> points) {
        items.clear();
        if (points != null) {
            items.addAll(points);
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
                .inflate(R.layout.item_point, parent, false);
        return new Holder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        FingerprintPoint point = items.get(position);
        holder.name.setText(point.name);
        holder.floor.setText(holder.itemView.getContext()
                .getString(R.string.point_floor_fmt, point.floorNum));
        if (point.description == null || point.description.isEmpty()) {
            holder.description.setVisibility(View.GONE);
        } else {
            holder.description.setVisibility(View.VISIBLE);
            holder.description.setText(point.description);
        }
        String last = point.lastCollectedAt > 0
                ? timeFormat.format(new Date(point.lastCollectedAt))
                : holder.itemView.getContext().getString(R.string.point_no_sample);
        holder.meta.setText(holder.itemView.getContext()
                .getString(R.string.point_samples_fmt, point.sampleCount)
                + " · " + holder.itemView.getContext().getString(
                R.string.point_last_fmt, last));
        holder.itemView.setOnClickListener(v -> {
            if (listener != null) {
                listener.onPointClick(point);
            }
        });
        holder.more.setOnClickListener(v -> {
            if (listener != null) {
                listener.onPointMore(point, v);
            }
        });
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class Holder extends RecyclerView.ViewHolder {
        final TextView name;
        final TextView floor;
        final TextView description;
        final TextView meta;
        final ImageButton more;

        Holder(@NonNull View itemView) {
            super(itemView);
            name = itemView.findViewById(R.id.txt_name);
            floor = itemView.findViewById(R.id.txt_floor);
            description = itemView.findViewById(R.id.txt_description);
            meta = itemView.findViewById(R.id.txt_meta);
            more = itemView.findViewById(R.id.btn_more);
        }
    }
}
