package com.tsx.extender;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 三分屏扩展应用勾选界面。
 * 勾选后通过 root 写入 /data/system/three_split_apps.txt，重启车机后由系统框架 Hook 加载生效。
 */
public class MainActivity extends Activity {

    private static final int COLOR_ACCENT = 0xFF3D8BFF;
    private static final int COLOR_BG = 0xFF141519;
    private static final int COLOR_CARD = 0xFF1E2026;
    private static final int COLOR_DIVIDER = 0xFF2A2D34;
    private static final int COLOR_SUB = 0xFF9AA0A8;
    private static final int COLOR_TEXT = 0xFFECEDEF;
    private static final String CONF_PATH = ThreeSplitApps.CONF_PATH;

    private BaseAdapter adapter;
    private TextView status;
    private final List<AppEntry> apps = new ArrayList<>();
    private final Set<String> selected = new HashSet<>();
    private final Handler main = new Handler(Looper.getMainLooper());

    static final class AppEntry {
        Drawable icon;
        String label;
        String pkg;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildUi();
        setStatus("加载中…");
        new Thread(this::loadData, "three-split-load").start();
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(COLOR_BG);
        int pad = dp(16);

        TextView title = new TextView(this);
        title.setText("三分屏应用扩展");
        title.setTextColor(COLOR_TEXT);
        title.setTextSize(22.0f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setPadding(pad, pad, pad, dp(4));
        root.addView(title);

        TextView desc = new TextView(this);
        desc.setText("勾选要在「选择 3 分屏应用」面板中显示的应用，保存后重启车机生效。首次保存请在 APatch 弹窗中允许超级用户权限。");
        desc.setTextColor(COLOR_SUB);
        desc.setTextSize(13.0f);
        desc.setPadding(pad, 0, pad, pad);
        desc.setLineSpacing(dp(2), 1.0f);
        root.addView(desc);

        status = new TextView(this);
        status.setTextColor(COLOR_ACCENT);
        status.setTextSize(13.0f);
        status.setPadding(pad, 0, pad, dp(8));
        root.addView(status);

        ListView listView = new ListView(this);
        listView.setDivider(new ColorDrawable(COLOR_DIVIDER));
        listView.setDividerHeight(1);
        root.addView(listView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.0f));

        LinearLayout bottomBar = new LinearLayout(this);
        bottomBar.setOrientation(LinearLayout.HORIZONTAL);
        bottomBar.setGravity(Gravity.CENTER);
        bottomBar.setPadding(pad, pad, pad, pad);

        Button saveBtn = styledButton("保存");
        saveBtn.setOnClickListener(v -> saveSelection(false));
        LinearLayout.LayoutParams leftLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f);
        leftLp.rightMargin = dp(8);
        bottomBar.addView(saveBtn, leftLp);

        Button saveRebootBtn = styledButton("保存并重启");
        saveRebootBtn.setOnClickListener(v -> saveSelection(true));
        LinearLayout.LayoutParams rightLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f);
        rightLp.leftMargin = dp(8);
        bottomBar.addView(saveRebootBtn, rightLp);

        root.addView(bottomBar);
        setContentView(root);

        adapter = new BaseAdapter() {
            @Override
            public int getCount() {
                return apps.size();
            }

            @Override
            public Object getItem(int position) {
                return apps.get(position);
            }

            @Override
            public long getItemId(int position) {
                return position;
            }

            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                final AppEntry entry = apps.get(position);

                LinearLayout row = new LinearLayout(MainActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setBackgroundColor(COLOR_CARD);
                row.setPadding(dp(12), dp(10), dp(12), dp(10));

                ImageView iconView = new ImageView(MainActivity.this);
                iconView.setImageDrawable(entry.icon);
                LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(dp(46), dp(46));
                iconLp.rightMargin = dp(12);
                row.addView(iconView, iconLp);

                LinearLayout textCol = new LinearLayout(MainActivity.this);
                textCol.setOrientation(LinearLayout.VERTICAL);

                TextView labelView = new TextView(MainActivity.this);
                labelView.setText(entry.label);
                labelView.setTextColor(COLOR_TEXT);
                labelView.setTextSize(16.0f);
                labelView.setSingleLine(true);
                labelView.setEllipsize(TextUtils.TruncateAt.END);
                textCol.addView(labelView);

                TextView pkgView = new TextView(MainActivity.this);
                pkgView.setText(entry.pkg);
                pkgView.setTextColor(COLOR_SUB);
                pkgView.setTextSize(12.0f);
                pkgView.setSingleLine(true);
                pkgView.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                textCol.addView(pkgView);

                row.addView(textCol, new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f));

                final CheckBox checkBox = new CheckBox(MainActivity.this);
                checkBox.setChecked(selected.contains(entry.pkg));
                checkBox.setClickable(false);
                row.addView(checkBox);

                row.setOnClickListener(v -> {
                    boolean nowChecked;
                    if (selected.contains(entry.pkg)) {
                        selected.remove(entry.pkg);
                        nowChecked = false;
                    } else {
                        selected.add(entry.pkg);
                        nowChecked = true;
                    }
                    checkBox.setChecked(nowChecked);
                    updateStatus();
                });

                return row;
            }
        };
        listView.setAdapter(adapter);
    }

    private Button styledButton(String text) {
        Button button = new Button(this);
        button.setText(text);
        button.setTextColor(Color.WHITE);
        button.setTextSize(15.0f);
        return button;
    }

    private void setStatus(final String text) {
        main.post(() -> {
            if (status != null) {
                status.setText(text);
            }
        });
    }

    private void updateStatus() {
        setStatus("已勾选 " + selected.size() + " 个应用（未保存）");
    }

    private void toast(final String text) {
        main.post(() -> Toast.makeText(MainActivity.this, text, Toast.LENGTH_LONG).show());
    }

    private void loadData() {
        final Set<String> loadedSelected = new HashSet<>(readConfDirect());
        if (loadedSelected.isEmpty()) {
            loadedSelected.addAll(readConfViaSu());
        }
        if (loadedSelected.isEmpty()) {
            Set<String> saved = getPrefs().getStringSet("selected", null);
            if (saved != null) {
                loadedSelected.addAll(saved);
            }
        }

        final List<AppEntry> loadedApps = new ArrayList<>();
        Intent launcherIntent = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> resolved = getPackageManager().queryIntentActivities(launcherIntent, 0);
        String selfPkg = getPackageName();
        for (ResolveInfo info : resolved) {
            if (info.activityInfo == null || info.activityInfo.applicationInfo == null) {
                continue;
            }
            String pkg = info.activityInfo.applicationInfo.packageName;
            if (selfPkg.equals(pkg)) {
                continue;
            }
            AppEntry entry = new AppEntry();
            entry.pkg = pkg;
            CharSequence label = info.loadLabel(getPackageManager());
            entry.label = label != null ? label.toString() : pkg;
            try {
                entry.icon = info.activityInfo.applicationInfo.loadIcon(getPackageManager());
            } catch (Throwable ignored) {
                entry.icon = null;
            }
            loadedApps.add(entry);
        }

        final Collator collator = Collator.getInstance(Locale.CHINA);
        Collections.sort(loadedApps, new Comparator<AppEntry>() {
            @Override
            public int compare(AppEntry a, AppEntry b) {
                return collator.compare(a.label, b.label);
            }
        });

        main.post(() -> {
            selected.clear();
            selected.addAll(loadedSelected);
            apps.clear();
            apps.addAll(loadedApps);
            if (adapter != null) {
                adapter.notifyDataSetChanged();
            }
            setStatus("共 " + apps.size() + " 个应用，已勾选 " + selected.size() + " 个");
        });
    }

    private void saveSelection(final boolean reboot) {
        final List<String> snapshot = new ArrayList<>(selected);
        Collections.sort(snapshot);
        new Thread(() -> {
            String error;
            StringBuilder sb = new StringBuilder("# ThreeSplitExt 三分屏应用列表（保存后重启车机生效）\n");
            for (String pkg : snapshot) {
                sb.append(pkg).append('\n');
            }
            try {
                File tmp = new File(getCacheDir(), "three_split_apps.txt");
                try (FileOutputStream fos = new FileOutputStream(tmp)) {
                    fos.write(sb.toString().getBytes(StandardCharsets.UTF_8));
                }
                int code = su("cat '" + tmp.getAbsolutePath() + "' > " + CONF_PATH
                        + " && chown system:system " + CONF_PATH
                        + " && chmod 644 " + CONF_PATH);
                error = code != 0 ? "root 执行失败（code=" + code + "），请确认已在 APatch 中授权" : null;
            } catch (Throwable th) {
                error = "保存失败：" + th;
            }
            getPrefs().edit().putStringSet("selected", new HashSet<>(snapshot)).apply();
            if (error != null) {
                toast(error);
                setStatus(error);
            } else if (reboot) {
                toast("已保存 " + snapshot.size() + " 个应用，车机即将重启…");
                try {
                    Thread.sleep(1500L);
                } catch (InterruptedException ignored) {
                }
                su("reboot");
            } else {
                String okMsg = "已保存 " + snapshot.size() + " 个应用，重启车机后生效";
                toast(okMsg);
                setStatus(okMsg);
            }
        }, "three-split-save").start();
    }

    private Set<String> readConfDirect() {
        Set<String> result = new HashSet<>();
        try {
            File file = new File(CONF_PATH);
            if (!file.exists()) {
                return result;
            }
            try (FileInputStream fis = new FileInputStream(file)) {
                readInto(fis, result);
            }
        } catch (Throwable ignored) {
        }
        return result;
    }

    private Set<String> readConfViaSu() {
        Set<String> result = new HashSet<>();
        try {
            Process proc = new ProcessBuilder("su", "-c", "cat " + CONF_PATH)
                    .redirectErrorStream(false)
                    .start();
            proc.getOutputStream().close();
            readInto(proc.getInputStream(), result);
            proc.waitFor();
        } catch (Throwable ignored) {
        }
        return result;
    }

    private static void readInto(InputStream input, Set<String> out) throws Exception {
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(input, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                String trimmed = line.trim();
                if (!trimmed.isEmpty() && !trimmed.startsWith("#")) {
                    out.add(trimmed);
                }
            }
        }
    }

    private int su(String cmd) {
        try {
            Process proc = new ProcessBuilder("su", "-c", cmd)
                    .redirectErrorStream(true)
                    .start();
            proc.getOutputStream().close();
            byte[] buf = new byte[4096];
            while (proc.getInputStream().read(buf) > 0) {
                // drain output
            }
            return proc.waitFor();
        } catch (Throwable ignored) {
            return -1;
        }
    }

    private SharedPreferences getPrefs() {
        return getSharedPreferences("cfg", MODE_PRIVATE);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
