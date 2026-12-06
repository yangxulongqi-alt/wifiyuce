package com.wifidiag.fingerprint.data;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.wifidiag.fingerprint.ml.InferenceEngine;

import java.util.ArrayList;
import java.util.List;

/** 定位记录持久化。每个扫描批次只写入一次，不做去重以外的合并。 */
public class InferenceRepository {

    private final Context context;

    public InferenceRepository(Context context) {
        this.context = context.getApplicationContext();
    }

    private SQLiteDatabase db() {
        return AppDatabase.getInstance(context).getWritableDatabase();
    }

    public long save(InferenceEngine.Result result) {
        ContentValues values = new ContentValues();
        if (result.floor != null) {
            values.put("predicted_floor", result.floor);
            values.put("estimated_height", result.relativeHeight);
        } else {
            values.putNull("predicted_floor");
            values.putNull("estimated_height");
        }
        values.put("match_score", result.score);
        values.put("matched_ap_count", result.matchedApCount);
        values.put("scan_timestamp", result.scanTimeMillis);
        values.put("inferred_at", result.inferredAtMillis > 0
                ? result.inferredAtMillis : System.currentTimeMillis());
        values.put("status", result.status == null ? "" : result.status.key);
        return db().insert(AppDatabase.TABLE_INFERENCE, null, values);
    }

    public InferenceRecord latest() {
        List<InferenceRecord> records = listRecent(1);
        return records.isEmpty() ? null : records.get(0);
    }

    public List<InferenceRecord> listRecent(int limit) {
        List<InferenceRecord> records = new ArrayList<>();
        if (limit <= 0) {
            return records;
        }
        String sql = "SELECT id, predicted_floor, predicted_x, predicted_y, estimated_height, "
                + "match_score, matched_ap_count, scan_timestamp, inferred_at, status "
                + "FROM " + AppDatabase.TABLE_INFERENCE
                + " ORDER BY inferred_at DESC, id DESC LIMIT " + limit;
        try (Cursor c = db().rawQuery(sql, null)) {
            while (c.moveToNext()) {
                records.add(read(c));
            }
        }
        return records;
    }

    public int count() {
        String sql = "SELECT COUNT(*) FROM " + AppDatabase.TABLE_INFERENCE;
        try (Cursor c = db().rawQuery(sql, null)) {
            return c.moveToFirst() ? c.getInt(0) : 0;
        }
    }

    private InferenceRecord read(Cursor c) {
        InferenceRecord record = new InferenceRecord();
        record.id = c.getLong(c.getColumnIndexOrThrow("id"));
        int floorIndex = c.getColumnIndexOrThrow("predicted_floor");
        record.floor = c.isNull(floorIndex) ? null : c.getInt(floorIndex);
        record.predictedX = readDouble(c, "predicted_x");
        record.predictedY = readDouble(c, "predicted_y");
        record.estimatedHeight = readDouble(c, "estimated_height");
        record.matchScore = c.getDouble(c.getColumnIndexOrThrow("match_score"));
        record.matchedApCount = c.getInt(c.getColumnIndexOrThrow("matched_ap_count"));
        record.scanTimestamp = c.getLong(c.getColumnIndexOrThrow("scan_timestamp"));
        record.inferredAt = c.getLong(c.getColumnIndexOrThrow("inferred_at"));
        record.status = c.getString(c.getColumnIndexOrThrow("status"));
        return record;
    }

    private static Double readDouble(Cursor c, String column) {
        int index = c.getColumnIndexOrThrow(column);
        return c.isNull(index) ? null : c.getDouble(index);
    }
}
