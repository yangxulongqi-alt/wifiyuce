package com.wifidiag.fingerprint.data;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.util.Log;

import com.wifidiag.fingerprint.ml.KnnModel;
import com.wifidiag.fingerprint.ml.ModelCodec;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 模型文件与 model_info 表的统一入口。模型 JSON 保存在应用私有目录，
 * 数据库只维护版本历史；加载时严格校验，失败不会生成空模型。
 */
public class ModelRepository {

    private static final String TAG = "ModelRepository";
    public static final String MODEL_NAME = "楼层识别 KNN 模型";
    private static final String DIRECTORY = "models";
    private static final Pattern MODEL_FILE_PATTERN =
            Pattern.compile("^knn-v(\\d+)\\.json$");

    private final Context context;

    public ModelRepository(Context context) {
        this.context = context.getApplicationContext();
    }

    public static final class ModelInfo {
        public long id;
        public String modelName = "";
        public String algorithm = "";
        public int version;
        public int sampleCount;
        public int featureCount;
        public double accuracy;
        public long createdAt;
        public String modelFile = "";
    }

    private SQLiteDatabase db() {
        return AppDatabase.getInstance(context).getWritableDatabase();
    }

    /** 最新模型记录；从未训练时返回 null。 */
    public ModelInfo latestInfo() {
        String sql = "SELECT id, model_name, algorithm, version, sample_count, feature_count, "
                + "accuracy, created_at, model_file FROM " + AppDatabase.TABLE_MODEL
                + " ORDER BY version DESC, id DESC LIMIT 1";
        try (Cursor c = db().rawQuery(sql, null)) {
            return c.moveToFirst() ? readInfo(c) : null;
        }
    }

    public List<ModelInfo> listModels() {
        List<ModelInfo> models = new ArrayList<>();
        String sql = "SELECT id, model_name, algorithm, version, sample_count, feature_count, "
                + "accuracy, created_at, model_file FROM " + AppDatabase.TABLE_MODEL
                + " ORDER BY version DESC, id DESC";
        try (Cursor c = db().rawQuery(sql, null)) {
            while (c.moveToNext()) {
                models.add(readInfo(c));
            }
        }
        return models;
    }

    public File fileFor(ModelInfo info) {
        if (info == null) {
            return null;
        }
        if (info.modelFile == null || info.modelFile.trim().isEmpty()) {
            return new File(modelDir(), "knn-v" + info.version + ".json");
        }
        File file = new File(info.modelFile);
        return file.isAbsolute() ? file : new File(context.getFilesDir(), info.modelFile);
    }

    /** 写入模型文件与版本记录；任何一步失败都会清理本次生成的文件。 */
    public ModelInfo save(KnnModel model) throws IOException {
        if (model == null) {
            throw new IllegalArgumentException("模型为空，无法保存");
        }
        if (model.features.isEmpty()) {
            throw new IllegalArgumentException("模型没有 AP 特征，无法保存");
        }
        if (model.vectors.isEmpty()) {
            throw new IllegalArgumentException("模型没有训练向量，无法保存");
        }
        File dir = modelDir();
        if (!dir.exists() && !dir.mkdirs()) {
            throw new IOException("无法创建模型目录");
        }

        int version = nextVersion(dir);
        model.version = version;
        String fileName = "knn-v" + version + ".json";
        File target = new File(dir, fileName);
        File temp = new File(dir, fileName + ".tmp");
        String json = ModelCodec.encode(model);
        try (Writer writer = new OutputStreamWriter(
                new FileOutputStream(temp), StandardCharsets.UTF_8)) {
            writer.write(json);
        }
        if (target.exists() && !target.delete()) {
            temp.delete();
            throw new IOException("无法覆盖旧的模型文件");
        }
        if (!temp.renameTo(target)) {
            temp.delete();
            throw new IOException("写入模型文件失败");
        }

        long now = System.currentTimeMillis();
        ContentValues values = new ContentValues();
        values.put("model_name", MODEL_NAME);
        values.put("algorithm", model.algorithm);
        values.put("version", version);
        values.put("parameters_json", ModelCodec.encodeConfig(model.config));
        values.put("sample_count", model.vectors.size());
        values.put("feature_count", model.features.size());
        values.put("accuracy", model.report == null ? 0.0 : model.report.accuracy);
        values.put("created_at", model.trainedAt > 0 ? model.trainedAt : now);
        values.put("model_file", DIRECTORY + "/" + fileName);

        long id;
        try {
            id = db().insertOrThrow(AppDatabase.TABLE_MODEL, null, values);
        } catch (Exception e) {
            target.delete();
            throw new IOException("保存模型记录失败：" + e.getMessage(), e);
        }

        ModelInfo info = new ModelInfo();
        info.id = id;
        info.modelName = MODEL_NAME;
        info.algorithm = model.algorithm;
        info.version = version;
        info.sampleCount = model.vectors.size();
        info.featureCount = model.features.size();
        info.accuracy = model.report == null ? 0.0 : model.report.accuracy;
        info.createdAt = model.trainedAt > 0 ? model.trainedAt : now;
        info.modelFile = DIRECTORY + "/" + fileName;
        Log.i(TAG, "模型已保存：v" + version + " -> " + info.modelFile);
        return info;
    }

    /** 加载最新模型；从未训练时返回 null，文件或内容损坏时抛出异常。 */
    public KnnModel loadLatest() throws IOException {
        ModelInfo info = latestInfo();
        if (info == null) {
            return null;
        }
        return load(info);
    }

    public KnnModel load(ModelInfo info) throws IOException {
        if (info == null) {
            throw new IllegalArgumentException("模型记录为空");
        }
        File file = fileFor(info);
        if (file == null || !file.exists()) {
            throw new IllegalArgumentException("模型文件不存在：" + info.modelFile);
        }
        String json = readFile(file);
        KnnModel model;
        try {
            model = ModelCodec.decode(json);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("模型内容无效：" + e.getMessage(), e);
        }
        if (model.version != info.version) {
            throw new IllegalArgumentException("模型文件版本（v" + model.version
                    + "）与数据库记录（v" + info.version + "）不一致");
        }
        return model;
    }

    private File modelDir() {
        return new File(context.getFilesDir(), DIRECTORY);
    }

    private int nextVersion(File dir) {
        int max = 0;
        String sql = "SELECT COALESCE(MAX(version), 0) FROM " + AppDatabase.TABLE_MODEL;
        try (Cursor c = db().rawQuery(sql, null)) {
            if (c.moveToFirst()) {
                max = c.getInt(0);
            }
        }
        File[] files = dir.listFiles();
        if (files != null) {
            for (File file : files) {
                Matcher matcher = MODEL_FILE_PATTERN.matcher(file.getName());
                if (matcher.matches()) {
                    try {
                        max = Math.max(max, Integer.parseInt(matcher.group(1)));
                    } catch (NumberFormatException ignored) {
                        // 忽略异常文件名。
                    }
                }
            }
        }
        return max + 1;
    }

    private ModelInfo readInfo(Cursor c) {
        ModelInfo info = new ModelInfo();
        info.id = c.getLong(c.getColumnIndexOrThrow("id"));
        info.modelName = c.getString(c.getColumnIndexOrThrow("model_name"));
        info.algorithm = c.getString(c.getColumnIndexOrThrow("algorithm"));
        info.version = c.getInt(c.getColumnIndexOrThrow("version"));
        info.sampleCount = c.getInt(c.getColumnIndexOrThrow("sample_count"));
        info.featureCount = c.getInt(c.getColumnIndexOrThrow("feature_count"));
        info.accuracy = c.getDouble(c.getColumnIndexOrThrow("accuracy"));
        info.createdAt = c.getLong(c.getColumnIndexOrThrow("created_at"));
        info.modelFile = c.getString(c.getColumnIndexOrThrow("model_file"));
        return info;
    }

    private static String readFile(File file) throws IOException {
        try (InputStream in = new FileInputStream(file);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}
