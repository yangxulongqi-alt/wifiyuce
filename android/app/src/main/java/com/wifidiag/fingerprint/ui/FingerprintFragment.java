package com.wifidiag.fingerprint.ui;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.textfield.TextInputLayout;
import com.wifidiag.fingerprint.CaptureActivity;
import com.wifidiag.fingerprint.Exporter;
import com.wifidiag.fingerprint.R;
import com.wifidiag.fingerprint.data.FingerprintPoint;
import com.wifidiag.fingerprint.data.FingerprintRepository;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** 指纹建库页：采集点 CRUD、JSON 导入导出与数据库备份恢复。 */
public class FingerprintFragment extends Fragment implements PointAdapter.Listener {

    private FingerprintRepository repository;
    private PointAdapter adapter;
    private TextView txtPointSummary;
    private TextView txtSampleSummary;
    private View emptyState;

    private ActivityResultLauncher<String> exportLauncher;
    private ActivityResultLauncher<String[]> importLauncher;
    private ActivityResultLauncher<String> backupLauncher;
    private ActivityResultLauncher<String[]> restoreLauncher;

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        exportLauncher = registerForActivityResult(
                new ActivityResultContracts.CreateDocument("application/json"),
                this::writeExport);
        importLauncher = registerForActivityResult(
                new ActivityResultContracts.OpenDocument(), this::readImport);
        backupLauncher = registerForActivityResult(
                new ActivityResultContracts.CreateDocument("application/octet-stream"),
                this::writeBackup);
        restoreLauncher = registerForActivityResult(
                new ActivityResultContracts.OpenDocument(), this::confirmRestore);
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_fingerprint, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        repository = new FingerprintRepository(requireContext());
        txtPointSummary = view.findViewById(R.id.txt_point_summary);
        txtSampleSummary = view.findViewById(R.id.txt_sample_summary);
        emptyState = view.findViewById(R.id.empty_state);

        RecyclerView list = view.findViewById(R.id.list_points);
        list.setLayoutManager(new LinearLayoutManager(requireContext()));
        adapter = new PointAdapter(this);
        list.setAdapter(adapter);

        view.findViewById(R.id.btn_add_point).setOnClickListener(v -> showPointDialog(null));
        view.findViewById(R.id.btn_export).setOnClickListener(v -> {
            try {
                exportLauncher.launch("fingerprint-"
                        + Exporter.timestampFor(System.currentTimeMillis()) + ".json");
            } catch (Exception e) {
                showDialog(getString(R.string.io_export_title),
                        getString(R.string.io_no_file_picker));
            }
        });
        view.findViewById(R.id.btn_import).setOnClickListener(v -> {
            try {
                importLauncher.launch(new String[]{"application/json", "text/plain", "*/*"});
            } catch (Exception e) {
                showDialog(getString(R.string.io_import_title),
                        getString(R.string.io_no_file_picker));
            }
        });
        view.findViewById(R.id.btn_backup).setOnClickListener(v -> {
            try {
                backupLauncher.launch("fingerprint-"
                        + Exporter.timestampFor(System.currentTimeMillis()) + ".db");
            } catch (Exception e) {
                showDialog(getString(R.string.io_backup_title),
                        getString(R.string.io_no_file_picker));
            }
        });
        view.findViewById(R.id.btn_restore).setOnClickListener(v -> {
            try {
                restoreLauncher.launch(new String[]{"application/octet-stream", "*/*"});
            } catch (Exception e) {
                showDialog(getString(R.string.io_restore_title),
                        getString(R.string.io_no_file_picker));
            }
        });
    }

    @Override
    public void onResume() {
        super.onResume();
        reload();
    }

    private void reload() {
        if (repository == null || adapter == null) {
            return;
        }
        List<FingerprintPoint> points = repository.listPoints();
        adapter.setItems(points);
        emptyState.setVisibility(points.isEmpty() ? View.VISIBLE : View.GONE);
        txtPointSummary.setText("采集点 " + points.size());
        txtSampleSummary.setText("样本 " + repository.countSamples());
    }

    // ---------------- 采集点 CRUD ----------------

    private void showPointDialog(@Nullable FingerprintPoint existing) {
        View content = LayoutInflater.from(requireContext())
                .inflate(R.layout.dialog_point_edit, null);
        TextInputLayout layoutName = content.findViewById(R.id.layout_name);
        TextInputLayout layoutFloor = content.findViewById(R.id.layout_floor);
        EditText inputName = content.findViewById(R.id.input_name);
        EditText inputFloor = content.findViewById(R.id.input_floor);
        EditText inputDesc = content.findViewById(R.id.input_desc);

        if (existing != null) {
            inputName.setText(existing.name);
            inputFloor.setText(String.valueOf(existing.floorNum));
            inputDesc.setText(existing.description);
        } else {
            inputFloor.setText("0");
        }

        AlertDialog dialog = new AlertDialog.Builder(requireContext())
                .setTitle(existing == null
                        ? R.string.dialog_new_point : R.string.dialog_edit_point)
                .setView(content)
                .setPositiveButton(R.string.action_save, null)
                .setNegativeButton(R.string.action_cancel, null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    layoutName.setError(null);
                    layoutFloor.setError(null);
                    String name = textOf(inputName).trim();
                    if (name.isEmpty()) {
                        layoutName.setError(getString(R.string.error_name_required));
                        return;
                    }
                    final int floor;
                    try {
                        floor = Integer.parseInt(textOf(inputFloor).trim());
                    } catch (NumberFormatException e) {
                        layoutFloor.setError(getString(R.string.error_floor_invalid));
                        return;
                    }
                    String description = textOf(inputDesc).trim();
                    if (existing == null) {
                        FingerprintPoint point = new FingerprintPoint();
                        point.name = name;
                        point.floorNum = floor;
                        point.description = description;
                        if (repository.insertPoint(point) > 0) {
                            Toast.makeText(requireContext(), "已新建采集点",
                                    Toast.LENGTH_SHORT).show();
                        }
                    } else {
                        existing.name = name;
                        existing.floorNum = floor;
                        existing.description = description;
                        if (repository.updatePoint(existing)) {
                            Toast.makeText(requireContext(), "已保存采集点",
                                    Toast.LENGTH_SHORT).show();
                        }
                    }
                    dialog.dismiss();
                    reload();
                }));
        dialog.show();
    }

    private void confirmDelete(FingerprintPoint point) {
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.delete_point_title)
                .setMessage(point.name + " · F" + point.floorNum + "\n\n"
                        + getString(R.string.delete_point_message))
                .setPositiveButton(R.string.action_delete, (d, w) -> {
                    repository.deletePoint(point.id);
                    reload();
                    Toast.makeText(requireContext(), "已删除采集点",
                            Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton(R.string.action_cancel, null)
                .show();
    }

    @Override
    public void onPointClick(FingerprintPoint point) {
        Intent intent = new Intent(requireContext(), CaptureActivity.class);
        intent.putExtra(CaptureActivity.EXTRA_POINT_ID, point.id);
        startActivity(intent);
    }

    @Override
    public void onPointMore(FingerprintPoint point, View anchor) {
        PopupMenu popup = new PopupMenu(requireContext(), anchor);
        popup.getMenu().add(0, 1, 0, R.string.action_edit);
        popup.getMenu().add(0, 2, 1, R.string.action_delete);
        popup.setOnMenuItemClickListener(item -> {
            if (item.getItemId() == 1) {
                showPointDialog(point);
            } else if (item.getItemId() == 2) {
                confirmDelete(point);
            }
            return true;
        });
        popup.show();
    }

    // ---------------- JSON 与数据库文件操作 ----------------

    private void writeExport(Uri uri) {
        if (uri == null) {
            return;
        }
        try (OutputStream out = requireContext().getContentResolver()
                .openOutputStream(uri, "wt")) {
            if (out == null) {
                throw new IOException("无法打开输出文件");
            }
            out.write(repository.exportJson().getBytes(StandardCharsets.UTF_8));
            Toast.makeText(requireContext(), R.string.io_export_success,
                    Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            showDialog(getString(R.string.io_export_title),
                    getString(R.string.io_export_failed, String.valueOf(e.getMessage())));
        }
    }

    private void readImport(Uri uri) {
        if (uri == null) {
            return;
        }
        try (InputStream in = requireContext().getContentResolver().openInputStream(uri)) {
            if (in == null) {
                throw new IOException("无法读取所选文件");
            }
            String text = readAll(in);
            FingerprintRepository.ImportResult result = repository.importJson(text);
            showDialog(getString(R.string.io_import_title), result.message);
            reload();
        } catch (Exception e) {
            showDialog(getString(R.string.io_import_title),
                    getString(R.string.io_read_failed, String.valueOf(e.getMessage())));
        }
    }

    private void writeBackup(Uri uri) {
        if (uri == null) {
            return;
        }
        try (OutputStream out = requireContext().getContentResolver()
                .openOutputStream(uri, "wt")) {
            if (out == null) {
                throw new IOException("无法打开输出文件");
            }
            if (repository.backupTo(out)) {
                Toast.makeText(requireContext(), R.string.io_backup_success,
                        Toast.LENGTH_SHORT).show();
            } else {
                showDialog(getString(R.string.io_backup_title),
                        getString(R.string.io_backup_failed, "数据库文件不存在"));
            }
        } catch (Exception e) {
            showDialog(getString(R.string.io_backup_title),
                    getString(R.string.io_backup_failed, String.valueOf(e.getMessage())));
        }
    }

    private void confirmRestore(Uri uri) {
        if (uri == null) {
            return;
        }
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.io_restore_title)
                .setMessage(R.string.io_restore_confirm_message)
                .setPositiveButton("继续恢复", (d, w) -> doRestore(uri))
                .setNegativeButton(R.string.action_cancel, null)
                .show();
    }

    private void doRestore(Uri uri) {
        try (InputStream in = requireContext().getContentResolver().openInputStream(uri)) {
            if (in == null) {
                throw new IOException("无法读取所选文件");
            }
            FingerprintRepository.ImportResult result = repository.restoreFrom(in);
            showDialog(getString(R.string.io_restore_title), result.message);
            reload();
        } catch (Exception e) {
            showDialog(getString(R.string.io_restore_title),
                    getString(R.string.io_read_failed, String.valueOf(e.getMessage())));
        }
    }

    private void showDialog(String title, String message) {
        if (!isAdded()) {
            return;
        }
        new AlertDialog.Builder(requireContext())
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton("知道了", null)
                .show();
    }

    private static String readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int read;
        while ((read = in.read(buffer)) != -1) {
            out.write(buffer, 0, read);
        }
        return out.toString(StandardCharsets.UTF_8.name());
    }

    private static String textOf(EditText input) {
        return input.getText() == null ? "" : input.getText().toString();
    }
}
