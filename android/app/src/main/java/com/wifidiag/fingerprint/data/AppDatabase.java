package com.wifidiag.fingerprint.data;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

/** 指纹定位数据库。所有表结构与索引集中在这里维护。 */
public final class AppDatabase extends SQLiteOpenHelper {

    public static final String NAME = "fingerprint.db";
    public static final int VERSION = 2;

    public static final String TABLE_POINT = "fingerprint_point";
    public static final String TABLE_SAMPLE = "fingerprint_sample";
    public static final String TABLE_AP = "fingerprint_sample_ap";
    public static final String TABLE_MODEL = "model_info";
    public static final String TABLE_INFERENCE = "inference_record";
    public static final String TABLE_REPORT_LOG = "report_log";

    private static volatile AppDatabase instance;

    private AppDatabase(Context context) {
        super(context, NAME, null, VERSION);
    }

    public static AppDatabase getInstance(Context context) {
        if (instance == null) {
            synchronized (AppDatabase.class) {
                if (instance == null) {
                    instance = new AppDatabase(context.getApplicationContext());
                }
            }
        }
        return instance;
    }

    /** 数据库恢复前必须关闭，确保文件句柄释放。 */
    public static synchronized void closeInstance() {
        if (instance != null) {
            try {
                instance.close();
            } finally {
                instance = null;
            }
        }
    }

    @Override
    public void onConfigure(SQLiteDatabase db) {
        super.onConfigure(db);
        db.setForeignKeyConstraintsEnabled(true);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE " + TABLE_POINT + " ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + "name TEXT NOT NULL,"
                + "floor_num INTEGER NOT NULL,"
                + "x REAL,"
                + "y REAL,"
                + "z REAL,"
                + "description TEXT NOT NULL DEFAULT '',"
                + "created_at INTEGER NOT NULL,"
                + "updated_at INTEGER NOT NULL)");
        db.execSQL("CREATE INDEX idx_point_floor ON " + TABLE_POINT + "(floor_num)");

        db.execSQL("CREATE TABLE " + TABLE_SAMPLE + " ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + "point_id INTEGER NOT NULL REFERENCES " + TABLE_POINT + "(id) ON DELETE CASCADE,"
                + "floor_num INTEGER NOT NULL,"
                + "scan_timestamp INTEGER NOT NULL,"
                + "collected_at INTEGER NOT NULL,"
                + "device_id TEXT NOT NULL DEFAULT '',"
                + "ap_count INTEGER NOT NULL,"
                + "UNIQUE(point_id, scan_timestamp))");
        db.execSQL("CREATE INDEX idx_sample_point ON " + TABLE_SAMPLE + "(point_id)");
        db.execSQL("CREATE INDEX idx_sample_collected ON " + TABLE_SAMPLE + "(collected_at)");
        db.execSQL("CREATE INDEX idx_sample_scan_ts ON " + TABLE_SAMPLE + "(scan_timestamp)");

        db.execSQL("CREATE TABLE " + TABLE_AP + " ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + "sample_id INTEGER NOT NULL REFERENCES " + TABLE_SAMPLE + "(id) ON DELETE CASCADE,"
                + "bssid TEXT NOT NULL,"
                + "ssid TEXT NOT NULL DEFAULT '',"
                + "rssi INTEGER NOT NULL,"
                + "frequency INTEGER NOT NULL,"
                + "ap_timestamp INTEGER NOT NULL)");
        db.execSQL("CREATE INDEX idx_ap_sample ON " + TABLE_AP + "(sample_id)");
        db.execSQL("CREATE INDEX idx_ap_bssid ON " + TABLE_AP + "(bssid)");

        db.execSQL("CREATE TABLE " + TABLE_MODEL + " ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + "model_name TEXT NOT NULL,"
                + "algorithm TEXT NOT NULL,"
                + "version INTEGER NOT NULL DEFAULT 1,"
                + "parameters_json TEXT NOT NULL DEFAULT '{}',"
                + "sample_count INTEGER NOT NULL DEFAULT 0,"
                + "feature_count INTEGER NOT NULL DEFAULT 0,"
                + "accuracy REAL NOT NULL DEFAULT 0,"
                + "created_at INTEGER NOT NULL,"
                + "model_file TEXT NOT NULL DEFAULT '')");

        db.execSQL("CREATE TABLE " + TABLE_INFERENCE + " ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + "predicted_floor INTEGER,"
                + "predicted_x REAL,"
                + "predicted_y REAL,"
                + "estimated_height REAL,"
                + "match_score REAL,"
                + "matched_ap_count INTEGER,"
                + "scan_timestamp INTEGER,"
                + "inferred_at INTEGER NOT NULL,"
                + "status TEXT NOT NULL DEFAULT '')");
        db.execSQL("CREATE INDEX idx_inference_time ON " + TABLE_INFERENCE + "(inferred_at)");

        createReportLogTable(db);
    }

    private static void createReportLogTable(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS " + TABLE_REPORT_LOG + " ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + "protocol TEXT NOT NULL DEFAULT '',"
                + "target TEXT NOT NULL DEFAULT '',"
                + "success INTEGER NOT NULL DEFAULT 0,"
                + "message TEXT NOT NULL DEFAULT '',"
                + "latency_ms INTEGER NOT NULL DEFAULT 0,"
                + "reported_at INTEGER NOT NULL)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_report_log_time ON "
                + TABLE_REPORT_LOG + "(reported_at)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) {
            createReportLogTable(db);
        }
    }
}
