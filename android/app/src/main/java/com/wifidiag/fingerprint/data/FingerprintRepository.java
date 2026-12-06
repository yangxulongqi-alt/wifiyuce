package com.wifidiag.fingerprint.data;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.util.Log;

import com.wifidiag.fingerprint.ScanBatchBuilder;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** 指纹数据库统一访问入口，UI 层不得直接执行 SQL。 */
public class FingerprintRepository {

    private static final String TAG = "FingerprintRepository";

    private final Context context;

    public FingerprintRepository(Context context) {
        this.context = context.getApplicationContext();
    }

    private SQLiteDatabase db() {
        return AppDatabase.getInstance(context).getWritableDatabase();
    }

    // ---------------- 采集点 CRUD ----------------

    public List<FingerprintPoint> listPoints() {
        String sql = "SELECT p.*, "
                + "(SELECT COUNT(*) FROM " + AppDatabase.TABLE_SAMPLE + " s WHERE s.point_id=p.id) AS sample_count, "
                + "(SELECT MAX(s.collected_at) FROM " + AppDatabase.TABLE_SAMPLE + " s WHERE s.point_id=p.id) AS last_collected "
                + "FROM " + AppDatabase.TABLE_POINT + " p "
                + "ORDER BY p.floor_num ASC, p.name COLLATE NOCASE ASC";
        List<FingerprintPoint> points = new ArrayList<>();
        try (Cursor c = db().rawQuery(sql, null)) {
            while (c.moveToNext()) {
                points.add(readPoint(c));
            }
        }
        return points;
    }

    public FingerprintPoint getPoint(long id) {
        String sql = "SELECT p.*, "
                + "(SELECT COUNT(*) FROM " + AppDatabase.TABLE_SAMPLE + " s WHERE s.point_id=p.id) AS sample_count, "
                + "(SELECT MAX(s.collected_at) FROM " + AppDatabase.TABLE_SAMPLE + " s WHERE s.point_id=p.id) AS last_collected "
                + "FROM " + AppDatabase.TABLE_POINT + " p WHERE p.id=?";
        try (Cursor c = db().rawQuery(sql, new String[]{String.valueOf(id)})) {
            if (c.moveToFirst()) {
                return readPoint(c);
            }
        }
        return null;
    }

    public long insertPoint(FingerprintPoint point) {
        SQLiteDatabase db = db();
        long now = System.currentTimeMillis();
        if (point.createdAt <= 0) {
            point.createdAt = now;
        }
        point.updatedAt = now;
        long id = insertPointInternal(db, point);
        Log.i(TAG, "新建采集点 id=" + id + " name=" + point.name);
        return id;
    }

    public boolean updatePoint(FingerprintPoint point) {
        SQLiteDatabase db = db();
        ContentValues cv = new ContentValues();
        cv.put("name", point.name);
        cv.put("floor_num", point.floorNum);
        cv.put("description", point.description);
        cv.put("updated_at", System.currentTimeMillis());
        db.beginTransaction();
        try {
            int rows = db.update(AppDatabase.TABLE_POINT, cv,
                    "id=?", new String[]{String.valueOf(point.id)});
            if (rows > 0) {
                // 修正楼层后，历史样本的楼层也随之更新，保证训练标签一致。
                ContentValues sampleValues = new ContentValues();
                sampleValues.put("floor_num", point.floorNum);
                db.update(AppDatabase.TABLE_SAMPLE, sampleValues,
                        "point_id=?", new String[]{String.valueOf(point.id)});
            }
            db.setTransactionSuccessful();
            return rows > 0;
        } finally {
            db.endTransaction();
        }
    }

    public boolean deletePoint(long id) {
        SQLiteDatabase db = db();
        db.beginTransaction();
        try {
            db.delete(AppDatabase.TABLE_AP,
                    "sample_id IN (SELECT id FROM " + AppDatabase.TABLE_SAMPLE + " WHERE point_id=?)",
                    new String[]{String.valueOf(id)});
            db.delete(AppDatabase.TABLE_SAMPLE, "point_id=?",
                    new String[]{String.valueOf(id)});
            int rows = db.delete(AppDatabase.TABLE_POINT, "id=?",
                    new String[]{String.valueOf(id)});
            db.setTransactionSuccessful();
            return rows > 0;
        } finally {
            db.endTransaction();
        }
    }

    /** 清空指定采集点的全部指纹样本，保留采集点本身。返回删除的样本数。 */
    public int deleteSamples(long pointId) {
        SQLiteDatabase db = db();
        db.beginTransaction();
        try {
            db.delete(AppDatabase.TABLE_AP,
                    "sample_id IN (SELECT id FROM " + AppDatabase.TABLE_SAMPLE
                            + " WHERE point_id=?)",
                    new String[]{String.valueOf(pointId)});
            int rows = db.delete(AppDatabase.TABLE_SAMPLE, "point_id=?",
                    new String[]{String.valueOf(pointId)});
            db.setTransactionSuccessful();
            return rows;
        } finally {
            db.endTransaction();
        }
    }

    public int countPoints() {
        return count("SELECT COUNT(*) FROM " + AppDatabase.TABLE_POINT);
    }

    public int countSamples() {
        return count("SELECT COUNT(*) FROM " + AppDatabase.TABLE_SAMPLE);
    }

    public int countAps() {
        return count("SELECT COUNT(*) FROM " + AppDatabase.TABLE_AP);
    }

    // ---------------- 样本保存与读取 ----------------

    public static final class SaveSummary {
        public int savedFrames;
        public int duplicateFrames;
        public int skippedFrames;
        public int savedAps;

        public int totalFrames() {
            return savedFrames + duplicateFrames + skippedFrames;
        }
    }

    /** 逐帧保存；同一采集点的相同扫描时间戳只保留一条。 */
    public SaveSummary saveSamples(long pointId, int floorNum, List<FingerprintSample> frames) {
        SaveSummary summary = new SaveSummary();
        if (frames == null || frames.isEmpty()) {
            return summary;
        }
        SQLiteDatabase db = db();
        db.beginTransaction();
        try {
            saveSamplesInternal(db, pointId, floorNum, frames, summary);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        return summary;
    }

    public List<FingerprintSample> loadSamplesWithAps(long pointId) {
        return loadSamplesInternal(pointId, true);
    }

    /** 读取全部采集点的样本与 AP 明细，用于模型训练。 */
    public List<FingerprintSample> loadAllSamplesWithAps() {
        return loadSamplesInternal(0L, false);
    }

    private List<FingerprintSample> loadSamplesInternal(long pointId, boolean singlePoint) {
        String sql = "SELECT s.id AS sid, s.point_id AS point_id, s.floor_num AS floor_num, "
                + "s.scan_timestamp AS scan_ts, s.collected_at AS collected_at, "
                + "s.device_id AS device_id, s.ap_count AS ap_count, "
                + "a.id AS aid, a.bssid AS bssid, a.ssid AS ap_ssid, a.rssi AS rssi, "
                + "a.frequency AS frequency, a.ap_timestamp AS ap_ts "
                + "FROM " + AppDatabase.TABLE_SAMPLE + " s "
                + "LEFT JOIN " + AppDatabase.TABLE_AP + " a ON a.sample_id=s.id "
                + (singlePoint ? "WHERE s.point_id=? " : "")
                + "ORDER BY s.point_id ASC, s.collected_at ASC, s.id ASC, a.rssi DESC";
        Map<Long, FingerprintSample> samples = new LinkedHashMap<>();
        String[] args = singlePoint ? new String[]{String.valueOf(pointId)} : null;
        try (Cursor c = db().rawQuery(sql, args)) {
            int sidIdx = c.getColumnIndexOrThrow("sid");
            int aidIdx = c.getColumnIndexOrThrow("aid");
            while (c.moveToNext()) {
                long sampleId = c.getLong(sidIdx);
                FingerprintSample sample = samples.get(sampleId);
                if (sample == null) {
                    sample = new FingerprintSample();
                    sample.id = sampleId;
                    sample.pointId = c.getLong(c.getColumnIndexOrThrow("point_id"));
                    sample.floorNum = c.getInt(c.getColumnIndexOrThrow("floor_num"));
                    sample.scanTimestamp = c.getLong(c.getColumnIndexOrThrow("scan_ts"));
                    sample.collectedAt = c.getLong(c.getColumnIndexOrThrow("collected_at"));
                    sample.deviceId = c.getString(c.getColumnIndexOrThrow("device_id"));
                    sample.apCount = c.getInt(c.getColumnIndexOrThrow("ap_count"));
                    samples.put(sampleId, sample);
                }
                if (!c.isNull(aidIdx)) {
                    SampleAp ap = new SampleAp();
                    ap.id = c.getLong(aidIdx);
                    ap.sampleId = sampleId;
                    ap.bssid = c.getString(c.getColumnIndexOrThrow("bssid"));
                    ap.ssid = c.getString(c.getColumnIndexOrThrow("ap_ssid"));
                    ap.rssi = c.getInt(c.getColumnIndexOrThrow("rssi"));
                    ap.frequency = c.getInt(c.getColumnIndexOrThrow("frequency"));
                    ap.apTimestamp = c.getLong(c.getColumnIndexOrThrow("ap_ts"));
                    sample.aps.add(ap);
                }
            }
        }
        return new ArrayList<>(samples.values());
    }

    public QualityReport analyzePoint(long pointId) {
        return QualityAnalyzer.analyze(loadSamplesWithAps(pointId));
    }

    /** 查找与指定采集点平均指纹高度相似的其他采集点名称。 */
    public List<String> findSimilarPointNames(long pointId) {
        Map<Long, Map<String, Double>> means = new HashMap<>();
        String sql = "SELECT s.point_id AS pid, a.bssid AS bssid, AVG(a.rssi) AS mean_rssi "
                + "FROM " + AppDatabase.TABLE_AP + " a "
                + "JOIN " + AppDatabase.TABLE_SAMPLE + " s ON s.id=a.sample_id "
                + "GROUP BY s.point_id, a.bssid";
        try (Cursor c = db().rawQuery(sql, null)) {
            while (c.moveToNext()) {
                long pid = c.getLong(c.getColumnIndexOrThrow("pid"));
                Map<String, Double> vector = means.get(pid);
                if (vector == null) {
                    vector = new HashMap<>();
                    means.put(pid, vector);
                }
                vector.put(c.getString(c.getColumnIndexOrThrow("bssid")),
                        c.getDouble(c.getColumnIndexOrThrow("mean_rssi")));
            }
        }

        Map<String, Double> target = means.get(pointId);
        List<String> similar = new ArrayList<>();
        if (target == null || target.isEmpty()) {
            return similar;
        }
        for (FingerprintPoint point : listPoints()) {
            if (point.id == pointId) {
                continue;
            }
            if (QualityAnalyzer.areSimilar(target, means.get(point.id))) {
                similar.add(point.name);
            }
        }
        return similar;
    }

    // ---------------- JSON 导入导出 ----------------

    public String exportJson() {
        List<FingerprintJson.PointSamples> data = new ArrayList<>();
        for (FingerprintPoint point : listPoints()) {
            FingerprintJson.PointSamples ps = new FingerprintJson.PointSamples();
            ps.point = point;
            ps.samples.addAll(loadSamplesWithAps(point.id));
            data.add(ps);
        }
        return FingerprintJson.build(System.currentTimeMillis(), data);
    }

    public static final class ImportResult {
        public boolean success;
        public String message = "";
        public int pointsAdded;
        public int pointsMerged;
        public int samplesSaved;
        public int samplesDuplicate;
        public int samplesSkipped;

        public static ImportResult failure(String message) {
            ImportResult result = new ImportResult();
            result.success = false;
            result.message = message;
            return result;
        }
    }

    /** 先完整校验再写入；任何错误都会回滚，不破坏原有数据库。 */
    public ImportResult importJson(String json) {
        final FingerprintJson.ExportData data;
        try {
            data = FingerprintJson.parse(json);
        } catch (IllegalArgumentException e) {
            return ImportResult.failure(e.getMessage());
        }

        SQLiteDatabase db = db();
        ImportResult result = new ImportResult();
        db.beginTransaction();
        try {
            for (FingerprintJson.PointSamples ps : data.points) {
                long pointId = findPointId(db, ps.point.name, ps.point.floorNum);
                if (pointId > 0) {
                    result.pointsMerged++;
                } else {
                    pointId = insertPointInternal(db, ps.point);
                    result.pointsAdded++;
                }
                SaveSummary summary = new SaveSummary();
                saveSamplesInternal(db, pointId, ps.point.floorNum, ps.samples, summary);
                result.samplesSaved += summary.savedFrames;
                result.samplesDuplicate += summary.duplicateFrames;
                result.samplesSkipped += summary.skippedFrames;
            }
            db.setTransactionSuccessful();
            result.success = true;
            StringBuilder message = new StringBuilder();
            message.append("导入完成：新增采集点 ").append(result.pointsAdded)
                    .append("，合并 ").append(result.pointsMerged)
                    .append("，新增样本 ").append(result.samplesSaved);
            if (result.samplesDuplicate > 0) {
                message.append("，重复样本 ").append(result.samplesDuplicate);
            }
            if (result.samplesSkipped > 0) {
                message.append("，跳过无效样本 ").append(result.samplesSkipped);
            }
            result.message = message.toString();
            Log.i(TAG, result.message);
        } catch (Exception e) {
            result = ImportResult.failure("导入失败，已回滚：" + e.getMessage());
            Log.e(TAG, "导入指纹数据失败", e);
        } finally {
            db.endTransaction();
        }
        return result;
    }

    // ---------------- 数据库备份与恢复 ----------------

    public boolean backupTo(OutputStream out) throws IOException {
        File dbFile = context.getDatabasePath(AppDatabase.NAME);
        if (!dbFile.exists()) {
            return false;
        }
        try {
            db().execSQL("PRAGMA wal_checkpoint(TRUNCATE)");
        } catch (Exception e) {
            Log.w(TAG, "备份前 WAL checkpoint 失败，继续复制主库", e);
        }
        try (InputStream in = new FileInputStream(dbFile)) {
            copyStream(in, out);
        }
        return true;
    }

    /** 恢复数据库。先校验备份文件，失败时保留原库。 */
    public ImportResult restoreFrom(InputStream in) {
        File dbFile = context.getDatabasePath(AppDatabase.NAME);
        File parent = dbFile.getParentFile();
        if (parent != null) {
            parent.mkdirs();
        }
        File temp = new File(context.getCacheDir(),
                "restore-" + System.currentTimeMillis() + ".db");
        File safety = new File(context.getCacheDir(), "pre-restore.db");
        try {
            try (OutputStream out = new FileOutputStream(temp)) {
                copyStream(in, out);
            }
        } catch (IOException e) {
            temp.delete();
            return ImportResult.failure("读取备份文件失败：" + e.getMessage());
        }

        if (!isValidDatabaseFile(temp)) {
            temp.delete();
            return ImportResult.failure("所选文件不是有效的指纹数据库备份");
        }

        try {
            try {
                db().execSQL("PRAGMA wal_checkpoint(TRUNCATE)");
            } catch (Exception e) {
                Log.w(TAG, "恢复前 WAL checkpoint 失败", e);
            }
            AppDatabase.closeInstance();

            if (dbFile.exists()) {
                try (InputStream old = new FileInputStream(dbFile);
                     OutputStream out = new FileOutputStream(safety)) {
                    copyStream(old, out);
                }
            }
            deleteSidecar(dbFile, "-wal");
            deleteSidecar(dbFile, "-shm");

            try (InputStream restored = new FileInputStream(temp);
                 OutputStream out = new FileOutputStream(dbFile)) {
                copyStream(restored, out);
            }

            try (SQLiteDatabase check = SQLiteDatabase.openDatabase(
                    dbFile.getPath(), null, SQLiteDatabase.OPEN_READONLY)) {
                check.getVersion();
            }

            ImportResult result = new ImportResult();
            result.success = true;
            int points = countPoints();
            int samples = countSamples();
            result.pointsAdded = points;
            result.samplesSaved = samples;
            result.message = String.format(Locale.US,
                    "数据库已恢复：采集点 %d，样本 %d", points, samples);
            Log.i(TAG, result.message);
            return result;
        } catch (Exception e) {
            Log.e(TAG, "恢复数据库失败，尝试回滚", e);
            AppDatabase.closeInstance();
            try {
                if (safety.exists()) {
                    try (InputStream old = new FileInputStream(safety);
                         OutputStream out = new FileOutputStream(dbFile)) {
                        copyStream(old, out);
                    }
                }
            } catch (Exception rollbackError) {
                Log.e(TAG, "回滚数据库失败", rollbackError);
            }
            return ImportResult.failure("恢复失败，已尝试回滚：" + e.getMessage());
        } finally {
            temp.delete();
            safety.delete();
        }
    }

    private boolean isValidDatabaseFile(File file) {
        SQLiteDatabase check = null;
        try {
            check = SQLiteDatabase.openDatabase(file.getPath(), null,
                    SQLiteDatabase.OPEN_READONLY);
            try (Cursor integrity = check.rawQuery("PRAGMA integrity_check", null)) {
                if (!integrity.moveToFirst()
                        || !"ok".equalsIgnoreCase(integrity.getString(0))) {
                    return false;
                }
            }
            String[] required = {
                    AppDatabase.TABLE_POINT, AppDatabase.TABLE_SAMPLE,
                    AppDatabase.TABLE_AP, AppDatabase.TABLE_MODEL,
                    AppDatabase.TABLE_INFERENCE};
            for (String table : required) {
                try (Cursor c = check.rawQuery(
                        "SELECT name FROM sqlite_master WHERE type='table' AND name=?",
                        new String[]{table})) {
                    if (!c.moveToFirst()) {
                        return false;
                    }
                }
            }
            return true;
        } catch (Exception e) {
            Log.w(TAG, "备份文件校验失败", e);
            return false;
        } finally {
            if (check != null) {
                try {
                    check.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    private static void deleteSidecar(File dbFile, String suffix) {
        File sidecar = new File(dbFile.getPath() + suffix);
        if (sidecar.exists()) {
            //noinspection ResultOfMethodCallIgnored
            sidecar.delete();
        }
    }

    // ---------------- 内部实现 ----------------

    private long findPointId(SQLiteDatabase db, String name, int floorNum) {
        try (Cursor c = db.query(AppDatabase.TABLE_POINT, new String[]{"id"},
                "name=? AND floor_num=?",
                new String[]{name, String.valueOf(floorNum)},
                null, null, "id ASC", "1")) {
            return c.moveToFirst() ? c.getLong(0) : -1L;
        }
    }

    private long insertPointInternal(SQLiteDatabase db, FingerprintPoint point) {
        long now = System.currentTimeMillis();
        ContentValues cv = new ContentValues();
        cv.put("name", point.name);
        cv.put("floor_num", point.floorNum);
        putNullable(cv, "x", point.x);
        putNullable(cv, "y", point.y);
        putNullable(cv, "z", point.z);
        cv.put("description", point.description == null ? "" : point.description);
        cv.put("created_at", point.createdAt > 0 ? point.createdAt : now);
        cv.put("updated_at", point.updatedAt > 0 ? point.updatedAt : now);
        long id = db.insertOrThrow(AppDatabase.TABLE_POINT, null, cv);
        point.id = id;
        return id;
    }

    private void saveSamplesInternal(SQLiteDatabase db, long pointId, int floorNum,
                                     List<FingerprintSample> frames, SaveSummary summary) {
        if (frames == null) {
            return;
        }
        for (FingerprintSample frame : frames) {
            if (frame == null || frame.scanTimestamp <= 0) {
                summary.skippedFrames++;
                continue;
            }
            List<SampleAp> aps = sanitizeAps(frame.aps, frame.scanTimestamp);
            if (aps.isEmpty()) {
                summary.skippedFrames++;
                continue;
            }
            long collectedAt = frame.collectedAt > 0
                    ? frame.collectedAt : System.currentTimeMillis();
            String deviceId = frame.deviceId == null ? "" : frame.deviceId;

            ContentValues sampleValues = new ContentValues();
            sampleValues.put("point_id", pointId);
            sampleValues.put("floor_num", floorNum);
            sampleValues.put("scan_timestamp", frame.scanTimestamp);
            sampleValues.put("collected_at", collectedAt);
            sampleValues.put("device_id", deviceId);
            sampleValues.put("ap_count", aps.size());
            long sampleId = db.insertWithOnConflict(AppDatabase.TABLE_SAMPLE, null,
                    sampleValues, SQLiteDatabase.CONFLICT_IGNORE);
            if (sampleId == -1L) {
                summary.duplicateFrames++;
                continue;
            }
            for (SampleAp ap : aps) {
                ContentValues apValues = new ContentValues();
                apValues.put("sample_id", sampleId);
                apValues.put("bssid", ap.bssid);
                apValues.put("ssid", ap.ssid == null ? "" : ap.ssid);
                apValues.put("rssi", ap.rssi);
                apValues.put("frequency", ap.frequency);
                apValues.put("ap_timestamp", ap.apTimestamp);
                db.insertOrThrow(AppDatabase.TABLE_AP, null, apValues);
            }
            summary.savedFrames++;
            summary.savedAps += aps.size();
        }
    }

    private List<SampleAp> sanitizeAps(List<SampleAp> raw, long fallbackTimestamp) {
        Map<String, SampleAp> byBssid = new LinkedHashMap<>();
        if (raw == null) {
            return new ArrayList<>();
        }
        for (SampleAp ap : raw) {
            if (ap == null) {
                continue;
            }
            String bssid = ap.bssid == null
                    ? "" : ap.bssid.trim().toUpperCase(Locale.US);
            if (!ScanBatchBuilder.isValidBssid(bssid)) {
                continue;
            }
            if (ap.rssi >= 0 || ap.rssi < -126) {
                continue;
            }
            SampleAp copy = new SampleAp();
            copy.bssid = bssid;
            copy.ssid = ap.ssid == null ? "" : ap.ssid;
            copy.rssi = ap.rssi;
            copy.frequency = Math.max(0, ap.frequency);
            copy.apTimestamp = ap.apTimestamp > 0 ? ap.apTimestamp : fallbackTimestamp;
            SampleAp existing = byBssid.get(bssid);
            if (existing == null || copy.rssi > existing.rssi) {
                byBssid.put(bssid, copy);
            }
        }
        return new ArrayList<>(byBssid.values());
    }

    private FingerprintPoint readPoint(Cursor c) {
        FingerprintPoint point = new FingerprintPoint();
        point.id = c.getLong(c.getColumnIndexOrThrow("id"));
        point.name = c.getString(c.getColumnIndexOrThrow("name"));
        point.floorNum = c.getInt(c.getColumnIndexOrThrow("floor_num"));
        int xIdx = c.getColumnIndexOrThrow("x");
        point.x = c.isNull(xIdx) ? null : c.getDouble(xIdx);
        int yIdx = c.getColumnIndexOrThrow("y");
        point.y = c.isNull(yIdx) ? null : c.getDouble(yIdx);
        int zIdx = c.getColumnIndexOrThrow("z");
        point.z = c.isNull(zIdx) ? null : c.getDouble(zIdx);
        point.description = c.getString(c.getColumnIndexOrThrow("description"));
        point.createdAt = c.getLong(c.getColumnIndexOrThrow("created_at"));
        point.updatedAt = c.getLong(c.getColumnIndexOrThrow("updated_at"));
        point.sampleCount = c.getInt(c.getColumnIndexOrThrow("sample_count"));
        int lastIdx = c.getColumnIndexOrThrow("last_collected");
        point.lastCollectedAt = c.isNull(lastIdx) ? 0L : c.getLong(lastIdx);
        return point;
    }

    private int count(String sql) {
        try (Cursor c = db().rawQuery(sql, null)) {
            return c.moveToFirst() ? c.getInt(0) : 0;
        }
    }

    private static void putNullable(ContentValues cv, String key, Double value) {
        if (value == null) {
            cv.putNull(key);
        } else {
            cv.put(key, value);
        }
    }

    private static void copyStream(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[8192];
        int read;
        while ((read = in.read(buffer)) != -1) {
            out.write(buffer, 0, read);
        }
        out.flush();
    }
}
