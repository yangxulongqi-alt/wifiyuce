package com.wifidiag.fingerprint.data;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.util.ArrayList;
import java.util.List;

/** 上报日志持久化。 */
public class ReportLogRepository {

    private final Context context;

    public ReportLogRepository(Context context) {
        this.context = context.getApplicationContext();
    }

    private SQLiteDatabase db() {
        return AppDatabase.getInstance(context).getWritableDatabase();
    }

    public long save(ReportLog log) {
        ContentValues values = new ContentValues();
        values.put("protocol", log.protocol == null ? "" : log.protocol);
        values.put("target", log.target == null ? "" : log.target);
        values.put("success", log.success ? 1 : 0);
        values.put("message", log.message == null ? "" : log.message);
        values.put("latency_ms", log.latencyMs);
        values.put("reported_at", log.reportedAt > 0
                ? log.reportedAt : System.currentTimeMillis());
        return db().insert(AppDatabase.TABLE_REPORT_LOG, null, values);
    }

    public ReportLog latest() {
        List<ReportLog> logs = listRecent(1);
        return logs.isEmpty() ? null : logs.get(0);
    }

    public List<ReportLog> listRecent(int limit) {
        List<ReportLog> logs = new ArrayList<>();
        if (limit <= 0) {
            return logs;
        }
        String sql = "SELECT id, protocol, target, success, message, latency_ms, "
                + "reported_at FROM " + AppDatabase.TABLE_REPORT_LOG
                + " ORDER BY reported_at DESC, id DESC LIMIT " + limit;
        try (Cursor c = db().rawQuery(sql, null)) {
            while (c.moveToNext()) {
                ReportLog log = new ReportLog();
                log.id = c.getLong(c.getColumnIndexOrThrow("id"));
                log.protocol = c.getString(c.getColumnIndexOrThrow("protocol"));
                log.target = c.getString(c.getColumnIndexOrThrow("target"));
                log.success = c.getInt(c.getColumnIndexOrThrow("success")) == 1;
                log.message = c.getString(c.getColumnIndexOrThrow("message"));
                log.latencyMs = c.getLong(c.getColumnIndexOrThrow("latency_ms"));
                log.reportedAt = c.getLong(c.getColumnIndexOrThrow("reported_at"));
                logs.add(log);
            }
        }
        return logs;
    }
}
