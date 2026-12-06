package com.wifidiag.fingerprint;

import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.fragment.app.FragmentTransaction;

import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.wifidiag.fingerprint.ui.FingerprintFragment;
import com.wifidiag.fingerprint.ui.HomeFragment;
import com.wifidiag.fingerprint.ui.InferenceFragment;
import com.wifidiag.fingerprint.ui.TrainingFragment;


/** 主界面：底部四页导航，持有全局扫描引擎供首页使用。 */
public class MainActivity extends AppCompatActivity implements WifiScanEngine.Listener {

    private static final String STATE_TAB = "selected_tab";
    private static final String TAG_HOME = "home";
    private static final String TAG_FINGERPRINT = "fingerprint";
    private static final String TAG_TRAINING = "training";
    private static final String TAG_INFERENCE = "inference";

    private WifiScanEngine engine;
    private HomeFragment homeFragment;
    private InferenceFragment inferenceFragment;
    private BottomNavigationView bottomNav;
    private Toolbar toolbar;
    private int selectedTab = R.id.nav_home;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        Toolbar toolbar = findViewById(R.id.toolbar);
        this.toolbar = toolbar;
        setSupportActionBar(toolbar);
        applyWindowInsets(toolbar);

        bottomNav = findViewById(R.id.bottom_nav);
        engine = new WifiScanEngine(this, this);

        int tab = savedInstanceState != null
                ? savedInstanceState.getInt(STATE_TAB, R.id.nav_home) : R.id.nav_home;
        bottomNav.setOnItemSelectedListener(item -> {
            showTab(item.getItemId());
            return true;
        });
        if (bottomNav.getSelectedItemId() == tab) {
            showTab(tab);
        } else {
            bottomNav.setSelectedItemId(tab);
        }
    }

    private void applyWindowInsets(Toolbar toolbar) {
        android.view.View root = findViewById(R.id.root);
        int toolbarPadTop = toolbar.getPaddingTop();
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout());
            toolbar.setPadding(toolbar.getPaddingLeft(), toolbarPadTop + bars.top,
                    toolbar.getPaddingRight(), toolbar.getPaddingBottom());
            v.setPadding(bars.left, 0, bars.right, bars.bottom);
            return WindowInsetsCompat.CONSUMED;
        });
    }

    private void showTab(int itemId) {
        selectedTab = itemId;
        String tag = tagForId(itemId);
        FragmentManager manager = getSupportFragmentManager();
        Fragment target = manager.findFragmentByTag(tag);
        FragmentTransaction transaction = manager.beginTransaction();
        for (Fragment fragment : manager.getFragments()) {
            if (fragment.getId() == R.id.fragment_container
                    && fragment != target && !fragment.isHidden()) {
                transaction.hide(fragment);
            }
        }
        if (target == null) {
            target = createFragment(itemId);
            transaction.add(R.id.fragment_container, target, tag);
        } else {
            transaction.show(target);
        }
        // 同步提交，避免连续切页时 findFragmentByTag 看不到尚未执行的 add 事务。
        transaction.commitNow();
        updateSubtitle(itemId);

        homeFragment = target instanceof HomeFragment ? (HomeFragment) target : null;
        if (homeFragment != null && engine != null) {
            homeFragment.reloadCounts();
            homeFragment.reloadModelStatus();
            homeFragment.reloadInferenceStatus();
            homeFragment.renderStatus(engine.status());
        }
        if (target instanceof InferenceFragment) {
            inferenceFragment = (InferenceFragment) target;
        }
    }

    private void updateSubtitle(int itemId) {
        if (toolbar == null) {
            return;
        }
        if (itemId == R.id.nav_fingerprint) {
            toolbar.setSubtitle(R.string.stage2_subtitle);
        } else if (itemId == R.id.nav_training) {
            toolbar.setSubtitle(R.string.stage3_subtitle);
        } else if (itemId == R.id.nav_inference) {
            toolbar.setSubtitle(R.string.stage5_subtitle);
        } else {
            toolbar.setSubtitle(R.string.home_subtitle);
        }
    }

    private String tagForId(int itemId) {
        if (itemId == R.id.nav_fingerprint) {
            return TAG_FINGERPRINT;
        }
        if (itemId == R.id.nav_training) {
            return TAG_TRAINING;
        }
        if (itemId == R.id.nav_inference) {
            return TAG_INFERENCE;
        }
        return TAG_HOME;
    }

    private Fragment createFragment(int itemId) {
        if (itemId == R.id.nav_fingerprint) {
            return new FingerprintFragment();
        }
        if (itemId == R.id.nav_training) {
            return new TrainingFragment();
        }
        if (itemId == R.id.nav_inference) {
            return new InferenceFragment();
        }
        return new HomeFragment();
    }

    public void selectTab(int itemId) {
        if (bottomNav != null) {
            bottomNav.setSelectedItemId(itemId);
        }
    }

    public WifiScanEngine getScanEngine() {
        return engine;
    }

    public ScanStatusSnapshot currentScanStatus() {
        return engine == null ? null : engine.status();
    }

    public boolean hasFineLocationPermission() {
        return ScanPermissions.hasFineLocation(this);
    }

    /** 首页“请求一次扫描”：先检查环境，再请求系统扫描。 */
    public void requestScanFromHome() {
        if (engine == null) {
            return;
        }
        if (!engine.hasWifiManager()) {
            new AlertDialog.Builder(this)
                    .setTitle(R.string.app_name)
                    .setMessage("当前设备没有可用的 Wi-Fi 系统服务，无法执行扫描。")
                    .setPositiveButton("知道了", null)
                    .show();
            return;
        }
        if (!engine.hasLocationPermission()) {
            engine.refreshEnvironment();
            ScanPermissions.request(this);
            return;
        }
        if (!engine.isWifiEnabled()) {
            engine.refreshEnvironment();
            ScanPermissions.promptEnableWifi(this);
            return;
        }
        engine.requestScan();
        if (engine.status().state == ScanState.LOCATION_DISABLED) {
            ScanPermissions.promptEnableLocation(this);
        }
    }

    public void refreshEnvironmentFromHome() {
        if (engine != null) {
            engine.refreshEnvironment();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
                                           @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != ScanPermissions.REQUEST_CODE || engine == null) {
            return;
        }
        if (ScanPermissions.hasFineLocation(this)) {
            engine.refreshEnvironment();
            engine.requestScan();
            if (engine.status().state == ScanState.LOCATION_DISABLED) {
                ScanPermissions.promptEnableLocation(this);
            }
        } else {
            engine.refreshEnvironment();
            ScanPermissions.showMissingPermissionDialog(this);
        }
    }

    // ---------------- 引擎回调 ----------------

    @Override
    public void onStatus(ScanStatusSnapshot status) {
        if (homeFragment != null && homeFragment.isAdded()) {
            homeFragment.renderStatus(status);
        }
        if (inferenceFragment != null && inferenceFragment.isAdded()) {
            inferenceFragment.onStatus(status);
        }
    }

    @Override
    public void onBatch(ScanStatusSnapshot.Batch batch) {
        if (homeFragment != null && homeFragment.isAdded()) {
            homeFragment.renderBatch(batch);
        }
        if (inferenceFragment != null && inferenceFragment.isAdded()) {
            inferenceFragment.onBatch(batch);
        }
    }

    // ---------------- 生命周期 ----------------

    @Override
    protected void onStart() {
        super.onStart();
        if (engine != null) {
            engine.register();
            if (homeFragment != null && homeFragment.isAdded()) {
                homeFragment.renderStatus(engine.status());
            }
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (engine != null) {
            engine.unregister();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (engine != null) {
            engine.close();
            engine = null;
        }
        homeFragment = null;
        inferenceFragment = null;
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(STATE_TAB, selectedTab);
    }
}
