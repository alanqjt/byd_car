package com.qjt.gpsbias;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.Base64;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import com.tencent.mmkv.MMKV;

import java.io.File;
import java.io.FileInputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 纠偏参数配置界面。
 *
 * 持久化链路：
 *   1) MMKV（本地持久存储，替代原 SharedPreferences 与私有 bias.conf 缓存）
 *   2) /data/local/tmp/gpsbias.conf（经 root 原子同步，供地图进程内的 Hook 安全只读）
 * 模块每 1.5 秒重读一次，改完约 1~2 秒生效，无需重启地图或车机。
 */
public class MainActivity extends Activity {

    private static final String K_MIGRATED = "_migrated_mmkv_v1";

    /* 横向 -15.0 ~ +15.0，0.1m 一档 */
    private static final int LAT_MAX_P = 300;

    /* 纵向 -10.0 ~ +10.0，0.1m 一档 */
    private static final int FWD_MAX_P = 200;

    private static final int C_BG = 0xFF0E1114;
    private static final int C_CARD = 0xFF1A1F24;
    private static final int C_TITLE = 0xFFF2F4F6;
    private static final int C_SUB = 0xFF8A939C;
    private static final int C_LEFT = 0xFFFFB74D;   // 向左：橙
    private static final int C_RIGHT = 0xFF4FC3F7;  // 向右：蓝
    private static final int C_ZERO = 0xFF7ED492;   // 零位：绿

    private static final String ROOT_OK = "GPSBIAS_OK";
    private static final String ROOT_MISSING = "GPSBIAS_MISSING";

    private final ExecutorService ioExecutor = Executors.newSingleThreadExecutor(new ThreadFactory() {
        @Override
        public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "gpsbias-io");
            t.setDaemon(true);
            return t;
        }
    });
    private final AtomicLong writeSeq = new AtomicLong(0L);

    private MMKV kv;
    private Switch enableSw;
    private Switch fusedSw;
    private Switch fixSw;
    private SeekBar latBar;
    private SeekBar fwdBar;
    private TextView latValue;
    private TextView fwdValue;
    private TextView status;
    private boolean syncing = false;

    /** 状态栏里那行「生效源 / 未授权」提示 */
    private String effectiveNote = "";

    private float density;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        initStore();
        density = getResources().getDisplayMetrics().density;

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(C_BG);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(18);
        root.setPadding(pad, pad, pad, dp(28));
        sv.addView(root);

        /* ---------- 头部 ---------- */
        TextView title = new TextView(this);
        title.setText("GPS 车道纠偏");
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 25f);
        title.setTextColor(C_TITLE);
        title.setGravity(Gravity.CENTER_HORIZONTAL);
        root.addView(title);

        TextView sub = new TextView(this);
        sub.setText("在地图定位回调按航向横移坐标，修正车标左右偏移");
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        sub.setTextColor(C_SUB);
        sub.setGravity(Gravity.CENTER_HORIZONTAL);
        sub.setPadding(0, dp(6), 0, dp(18));
        root.addView(sub);

        /* ---------- 开关卡片 ---------- */
        LinearLayout onCard = card();
        LinearLayout onRow = new LinearLayout(this);
        onRow.setOrientation(LinearLayout.HORIZONTAL);
        onRow.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout onText = new LinearLayout(this);
        onText.setOrientation(LinearLayout.VERTICAL);
        onText.setLayoutParams(new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        onText.addView(label("启用纠偏", 16f, C_TITLE));
        onText.addView(label("关闭后立即恢复未经修正的定位", 12f, C_SUB));
        onRow.addView(onText);

        enableSw = new Switch(this);
        enableSw.setShowText(false);
        enableSw.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.CompoundButton b, boolean checked) {
                if (syncing) {
                    return;
                }
                persist();
            }
        });
        onRow.addView(enableSw);
        onCard.addView(onRow);
        root.addView(onCard);

        /* ---------- 横向偏差 ---------- */
        LinearLayout latCard = card();
        LinearLayout latHead = new LinearLayout(this);
        latHead.setOrientation(LinearLayout.HORIZONTAL);
        latHead.setGravity(Gravity.CENTER_VERTICAL);

        TextView latTitle = label("横向偏差", 16f, C_TITLE);
        latTitle.setLayoutParams(new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        latHead.addView(latTitle);

        latValue = new TextView(this);
        latValue.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f);
        latValue.setGravity(Gravity.RIGHT);
        latHead.addView(latValue);
        latCard.addView(latHead);

        latBar = new SeekBar(this);
        latBar.setMax(LAT_MAX_P);
        latBar.setPadding(0, dp(10), 0, 0);
        latCard.addView(latBar);

        LinearLayout latScale = new LinearLayout(this);
        latScale.setOrientation(LinearLayout.HORIZONTAL);
        latScale.addView(scaleLabel("← 左 15m", Gravity.LEFT));
        latScale.addView(scaleLabel("0", Gravity.CENTER));
        latScale.addView(scaleLabel("右 15m →", Gravity.RIGHT));
        latCard.addView(latScale);

        latCard.addView(label("预设", 12f, C_SUB));
        latCard.addView(presetRow(new String[]{"-10.5", "-7.5", "-3.5"},
                new float[]{-10.5f, -7.5f, -3.5f}));
        latCard.addView(presetRow(new String[]{"0", "+3.5", "+7.5"},
                new float[]{0f, 3.5f, 7.5f}));

        LinearLayout trim = new LinearLayout(this);
        trim.setOrientation(LinearLayout.HORIZONTAL);
        trim.setPadding(0, dp(8), 0, 0);
        trim.addView(miniButton("-0.5", -0.5f));
        trim.addView(miniButton("-0.1", -0.1f));
        trim.addView(miniButton("+0.1", 0.1f));
        trim.addView(miniButton("+0.5", 0.5f));
        latCard.addView(trim);
        root.addView(latCard);

        /* ---------- 纵向偏差（高级） ---------- */
        LinearLayout fwdCard = card();
        LinearLayout fwdHead = new LinearLayout(this);
        fwdHead.setOrientation(LinearLayout.HORIZONTAL);
        fwdHead.setGravity(Gravity.CENTER_VERTICAL);

        TextView fwdTitle = label("纵向偏差（高级）", 16f, C_TITLE);
        fwdTitle.setLayoutParams(new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        fwdHead.addView(fwdTitle);

        fwdValue = new TextView(this);
        fwdValue.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f);
        fwdValue.setGravity(Gravity.RIGHT);
        fwdHead.addView(fwdValue);
        fwdCard.addView(fwdHead);

        TextView fwdHint = label("一般保持 0。只有车标同时还偏前后时才调，正数向前", 12f, C_SUB);
        fwdHint.setPadding(0, dp(2), 0, dp(6));
        fwdCard.addView(fwdHint);

        fwdBar = new SeekBar(this);
        fwdBar.setMax(FWD_MAX_P);
        fwdCard.addView(fwdBar);

        LinearLayout fwdScale = new LinearLayout(this);
        fwdScale.setOrientation(LinearLayout.HORIZONTAL);
        fwdScale.addView(scaleLabel("← 后 10m", Gravity.LEFT));
        fwdScale.addView(scaleLabel("0", Gravity.CENTER));
        fwdScale.addView(scaleLabel("前 10m →", Gravity.RIGHT));
        fwdCard.addView(fwdScale);
        root.addView(fwdCard);

        /* ---------- 状态 ---------- */
        LinearLayout stCard = card();
        status = label("", 13f, C_SUB);
        stCard.addView(status);

        LinearLayout fixRow = new LinearLayout(this);
        fixRow.setOrientation(LinearLayout.HORIZONTAL);
        fixRow.setGravity(Gravity.CENTER_VERTICAL);
        fixRow.setPadding(0, dp(12), 0, 0);

        LinearLayout fixText = new LinearLayout(this);
        fixText.setOrientation(LinearLayout.VERTICAL);
        fixText.setLayoutParams(new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        fixText.addView(label("修复 time=0 崩溃", 14f, C_TITLE));
        fixText.addView(label("GPSBridge 冷启动缺陷，自动补齐时间戳，防 system_server 重启", 11f, C_SUB));
        fixRow.addView(fixText);

        fixSw = new Switch(this);
        fixSw.setShowText(false);
        fixSw.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.CompoundButton b, boolean checked) {
                if (syncing) {
                    return;
                }
                persist();
            }
        });
        fixRow.addView(fixSw);
        stCard.addView(fixRow);

        LinearLayout fusedRow = new LinearLayout(this);
        fusedRow.setOrientation(LinearLayout.HORIZONTAL);
        fusedRow.setGravity(Gravity.CENTER_VERTICAL);
        fusedRow.setPadding(0, dp(10), 0, 0);

        LinearLayout fusedText = new LinearLayout(this);
        fusedText.setOrientation(LinearLayout.VERTICAL);
        fusedText.setLayoutParams(new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        fusedText.addView(label("同时修正 fused 定位", 14f, C_TITLE));
        fusedText.addView(label("地图若优先用 fused 而不是 gps，才需要打开", 11f, C_SUB));
        fusedRow.addView(fusedText);

        fusedSw = new Switch(this);
        fusedSw.setShowText(false);
        fusedSw.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.CompoundButton b, boolean checked) {
                if (syncing) {
                    return;
                }
                persist();
            }
        });
        fusedRow.addView(fusedSw);
        stCard.addView(fusedRow);
        root.addView(stCard);

        /* ---------- 说明 ---------- */
        TextView help = new TextView(this);
        help.setText(HELP);
        help.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        help.setTextColor(0xFF6E7A84);
        help.setLineSpacing(dp(3), 1f);
        help.setPadding(dp(4), dp(16), dp(4), 0);
        help.setTextIsSelectable(true);
        root.addView(help);

        setContentView(sv);

        latBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                if (syncing) {
                    return;
                }
                renderLat(progressToLat(progress));
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
                persist();
            }
        });

        fwdBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                if (syncing) {
                    return;
                }
                renderFwd(progressToFwd(progress));
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
                persist();
            }
        });

        applyValues(loadFromMmkv());
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (latBar != null) {
            refreshEffective();
        }
    }

    @Override
    protected void onDestroy() {
        ioExecutor.shutdown();
        super.onDestroy();
    }

    /* ==================== MMKV 初始化与迁移 ==================== */

    private void initStore() {
        MMKV.initialize(getApplicationContext());
        kv = MMKV.mmkvWithID(BiasConfig.MMKV_ID);
        migrateLegacyIfNeeded();
    }

    private void migrateLegacyIfNeeded() {
        if (kv.decodeBool(K_MIGRATED, false)) {
            return;
        }
        BiasConfig legacy = readLegacyCacheFile();
        if (legacy != null) {
            saveToMmkv(legacy);
        } else {
            SharedPreferences sp = getSharedPreferences(BiasConfig.MMKV_ID, MODE_PRIVATE);
            if (sp.contains(BiasConfig.K_LAT) || sp.contains(BiasConfig.K_FWD)
                    || sp.contains(BiasConfig.K_ON) || sp.contains(BiasConfig.K_FUSED)
                    || sp.contains(BiasConfig.K_FIX_TIME)) {
                saveToMmkv(new BiasConfig(
                        sp.getFloat(BiasConfig.K_LAT, 0f),
                        sp.getFloat(BiasConfig.K_FWD, 0f),
                        sp.getBoolean(BiasConfig.K_ON, true),
                        sp.getBoolean(BiasConfig.K_FUSED, false),
                        sp.getBoolean(BiasConfig.K_FIX_TIME, true),
                        false
                ));
            }
        }
        kv.encode(K_MIGRATED, true);
    }

    private BiasConfig readLegacyCacheFile() {
        FileInputStream fis = null;
        try {
            File f = new File(getFilesDir(), "bias.conf");
            if (!f.exists() || f.length() <= 0 || f.length() > 16384) {
                return null;
            }
            byte[] b = new byte[(int) f.length()];
            fis = new FileInputStream(f);
            int off = 0;
            while (off < b.length) {
                int n = fis.read(b, off, b.length - off);
                if (n <= 0) {
                    break;
                }
                off += n;
            }
            return BiasConfig.parse(new String(b, 0, off, "UTF-8"));
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (fis != null) {
                try {
                    fis.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private BiasConfig loadFromMmkv() {
        return new BiasConfig(
                kv.decodeFloat(BiasConfig.K_LAT, 0f),
                kv.decodeFloat(BiasConfig.K_FWD, 0f),
                kv.decodeBool(BiasConfig.K_ON, true),
                kv.decodeBool(BiasConfig.K_FUSED, false),
                kv.decodeBool(BiasConfig.K_FIX_TIME, true),
                false
        );
    }

    private void saveToMmkv(BiasConfig cfg) {
        kv.encode(BiasConfig.K_LAT, cfg.lat);
        kv.encode(BiasConfig.K_FWD, cfg.fwd);
        kv.encode(BiasConfig.K_ON, cfg.enabled);
        kv.encode(BiasConfig.K_FUSED, cfg.fused);
        kv.encode(BiasConfig.K_FIX_TIME, cfg.fixTime);
    }

    /* ==================== 视图辅助 ==================== */

    private int dp(int v) {
        return (int) (density * v + 0.5f);
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable g = new GradientDrawable();
        g.setColor(C_CARD);
        g.setCornerRadius(dp(14));
        c.setBackground(g);
        int p = dp(14);
        c.setPadding(p, p, p, p);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(10);
        c.setLayoutParams(lp);
        return c;
    }

    private TextView label(String text, float sp, int color) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTextColor(color);
        return tv;
    }

    private TextView scaleLabel(String text, int gravity) {
        TextView tv = label(text, 11f, 0xFF6E7A84);
        tv.setGravity(gravity);
        tv.setLayoutParams(new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        return tv;
    }

    private Button smallButton(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        b.setAllCaps(false);
        b.setPadding(0, 0, 0, 0);
        b.setMinHeight(0);
        b.setMinWidth(0);
        b.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable();
        g.setColor(0xFF262C33);
        g.setCornerRadius(dp(9));
        b.setBackground(g);
        b.setTextColor(C_TITLE);
        b.setStateListAnimator(null);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                dp(40), 1f);
        lp.setMargins(dp(3), dp(4), dp(3), dp(4));
        b.setLayoutParams(lp);
        return b;
    }

    private LinearLayout presetRow(String[] texts, final float[] values) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < texts.length; i++) {
            final float v = values[i];
            Button b = smallButton(texts[i]);
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    setLat(v);
                }
            });
            row.addView(b);
        }
        return row;
    }

    private Button miniButton(String text, final float delta) {
        Button b = smallButton(text);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                setLat(currentLat() + delta);
            }
        });
        return b;
    }

    /* ==================== 取值 / 渲染 ==================== */

    private float currentLat() {
        return latBar == null ? loadFromMmkv().lat : progressToLat(latBar.getProgress());
    }

    private void setLat(float v) {
        float val = BiasConfig.clampStepTenth(v, BiasConfig.LAT_MIN, BiasConfig.LAT_MAX);
        syncing = true;
        latBar.setProgress(latToProgress(val));
        syncing = false;
        renderLat(val);
        persist();
    }

    private void renderLat(float v) {
        latValue.setText(BiasConfig.formatSignedMeters(v));
        latValue.setTextColor(colorOf(v));
        status.setText(statusText());
    }

    private void renderFwd(float v) {
        fwdValue.setText(BiasConfig.formatSignedMeters(v));
        fwdValue.setTextColor(v > 0.05f ? C_RIGHT : (v < -0.05f ? C_LEFT : C_ZERO));
        status.setText(statusText());
    }

    private void applyValues(BiasConfig cfg) {
        float la = BiasConfig.clampStepTenth(cfg.lat, BiasConfig.LAT_MIN, BiasConfig.LAT_MAX);
        float fw = BiasConfig.clampStepTenth(cfg.fwd, BiasConfig.FWD_MIN, BiasConfig.FWD_MAX);
        syncing = true;
        latBar.setProgress(latToProgress(la));
        fwdBar.setProgress(fwdToProgress(fw));
        if (enableSw != null) enableSw.setChecked(cfg.enabled);
        if (fusedSw != null) fusedSw.setChecked(cfg.fused);
        if (fixSw != null) fixSw.setChecked(cfg.fixTime);
        syncing = false;
        renderLat(la);
        renderFwd(fw);
    }

    private BiasConfig readUiConfig() {
        return new BiasConfig(
                progressToLat(latBar.getProgress()),
                progressToFwd(fwdBar.getProgress()),
                enableSw.isChecked(),
                fusedSw.isChecked(),
                fixSw.isChecked(),
                false
        );
    }

    private String statusText() {
        boolean on = enableSw != null && enableSw.isChecked();
        float lat = latBar == null ? 0f : progressToLat(latBar.getProgress());
        float fwd = fwdBar == null ? 0f : progressToFwd(fwdBar.getProgress());
        String head = on ? "已启用" : "已停用";
        String note = effectiveNote.length() == 0 ? "" : "\n" + effectiveNote;
        return head + " · 横 " + BiasConfig.formatSignedMeters(lat)
                + " · 纵 " + BiasConfig.formatSignedMeters(fwd)
                + "\n松手即保存（MMKV），约 1 秒生效，无需重启地图" + note;
    }

    /* ==================== 持久化 ==================== */

    private void persist() {
        final BiasConfig cfg = readUiConfig();
        saveToMmkv(cfg);
        renderLat(cfg.lat);
        renderFwd(cfg.fwd);

        final String body = cfg.toConf();
        final long seq = writeSeq.incrementAndGet();
        ioExecutor.execute(new Runnable() {
            @Override
            public void run() {
                // 连续快点微调按钮时只写最新一次，避免乱序覆盖
                if (seq != writeSeq.get()) {
                    return;
                }
                final boolean ok = writeEffective(body);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing() || isDestroyed() || seq != writeSeq.get()) {
                            return;
                        }
                        if (ok) {
                            effectiveNote = "存储 MMKV · 生效源 " + BiasConfig.EFF_CONF;
                            Toast.makeText(MainActivity.this,
                                    "已保存 " + BiasConfig.formatSignedMeters(cfg.lat) + "，约 1 秒后生效",
                                    Toast.LENGTH_SHORT).show();
                        } else {
                            effectiveNote = "⚠ MMKV 已保存，但写入生效源失败（未授权 root）";
                            Toast.makeText(MainActivity.this,
                                    "写入生效源失败：请在本机 root 管理器里给本应用授权",
                                    Toast.LENGTH_LONG).show();
                        }
                        status.setText(statusText());
                    }
                });
            }
        });
    }

    /** 后台读取权威生效源；若文件尚不存在且已授权 root，则把 MMKV 值同步写入 */
    private void refreshEffective() {
        final long seqAtStart = writeSeq.get();
        final BiasConfig localCfg = loadFromMmkv();
        ioExecutor.execute(new Runnable() {
            @Override
            public void run() {
                if (seqAtStart != writeSeq.get()) {
                    return;
                }
                final EffectiveRead res = readEffectiveOrInit(localCfg);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing() || isDestroyed() || seqAtStart != writeSeq.get()) {
                            return;
                        }
                        if (!res.rootOk) {
                            effectiveNote = "⚠ 未授权 root，无法同步生效配置，当前仅展示 MMKV 本地值";
                        } else if (res.config != null) {
                            saveToMmkv(res.config);
                            effectiveNote = "存储 MMKV · 生效源 " + BiasConfig.EFF_CONF;
                            applyValues(res.config);
                        } else {
                            effectiveNote = "存储 MMKV · 生效源 " + BiasConfig.EFF_CONF;
                        }
                        status.setText(statusText());
                    }
                });
            }
        });
    }

    /* ==================== 权威配置读写（需要 root） ==================== */

    private static final class EffectiveRead {
        final boolean rootOk;
        final BiasConfig config;

        EffectiveRead(boolean rootOk, BiasConfig config) {
            this.rootOk = rootOk;
            this.config = config;
        }
    }

    /** 执行一次 root shell，返回 stdout；失败返回 null */
    private static String suExec(String cmd) {
        Process p = null;
        try {
            p = Runtime.getRuntime().exec(new String[]{"su", "-c", cmd});
            StringBuilder sb = new StringBuilder();
            byte[] buf = new byte[1024];
            int n;
            while ((n = p.getInputStream().read(buf)) > 0) {
                sb.append(new String(buf, 0, n, "UTF-8"));
            }
            int code = p.waitFor();
            return code == 0 ? sb.toString() : null;
        } catch (Throwable t) {
            return null;
        } finally {
            if (p != null) {
                try {
                    p.destroy();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    /** base64 + 临时文件原子替换，避免 Hook 读到半截文件 */
    private static boolean writeEffective(String body) {
        try {
            String b64 = Base64.encodeToString(body.getBytes("UTF-8"), Base64.NO_WRAP);
            String tmp = BiasConfig.EFF_CONF + ".tmp.$$";
            String out = suExec("echo '" + b64 + "' | base64 -d > " + tmp
                    + " && chmod 644 " + tmp
                    + " && mv -f " + tmp + " " + BiasConfig.EFF_CONF
                    + " && echo " + ROOT_OK);
            return out != null && out.contains(ROOT_OK);
        } catch (Throwable t) {
            return false;
        }
    }

    private static EffectiveRead readEffectiveOrInit(BiasConfig localCfg) {
        String out = suExec("if [ -f " + BiasConfig.EFF_CONF + " ]; then cat "
                + BiasConfig.EFF_CONF + "; else echo " + ROOT_MISSING + "; fi");
        if (out == null) {
            return new EffectiveRead(false, null);
        }
        if (out.contains(ROOT_MISSING)) {
            boolean ok = writeEffective(localCfg.toConf());
            return new EffectiveRead(ok, ok ? localCfg : null);
        }
        BiasConfig parsed = BiasConfig.parse(out);
        if (parsed == null) {
            boolean ok = writeEffective(localCfg.toConf());
            return new EffectiveRead(ok, ok ? localCfg : null);
        }
        return new EffectiveRead(true, parsed);
    }

    /* ==================== 数值换算 ==================== */

    private static int latToProgress(float v) {
        int p = Math.round(v * 10f) + LAT_MAX_P / 2;
        if (p < 0) p = 0;
        if (p > LAT_MAX_P) p = LAT_MAX_P;
        return p;
    }

    private static float progressToLat(int p) {
        return (p - LAT_MAX_P / 2) / 10f;
    }

    private static int fwdToProgress(float v) {
        int p = Math.round(v * 10f) + FWD_MAX_P / 2;
        if (p < 0) p = 0;
        if (p > FWD_MAX_P) p = FWD_MAX_P;
        return p;
    }

    private static float progressToFwd(int p) {
        return (p - FWD_MAX_P / 2) / 10f;
    }

    private static int colorOf(float v) {
        if (v > 0.05f) return C_RIGHT;
        if (v < -0.05f) return C_LEFT;
        return C_ZERO;
    }

    private static final String HELP =
            "怎么用\n"
            + "1. 找一条标线清晰的直路，把车稳定压在车道正中，40~60km/h 跑 200m\n"
            + "2. 在地图上看车标相对车道中心线偏在哪一侧\n"
            + "3. 车标偏右 → 输入负数（向左拉）；车标偏左 → 输入正数\n"
            + "4. 每次改 0.5~1.0m，回到同一段路复测\n\n"
            + "预设按钮的含义\n"
            + "· -3.5 / +3.5：一条车道宽（3.5m）\n"
            + "· -7.5：技术文档里实测的横向偏差值\n"
            + "· -10.5：三条车道（3.5m × 3）\n\n"
            + "原理\n"
            + "模块注入地图进程，拦截它注册的定位监听器，\n"
            + "把 provider=gps 的每一帧按当前航向横移指定米数。\n"
            + "位置、速度、航向、精度都原样保留，只改经纬度。\n"
            + "所以只影响地图显示，仪表、ADAS 等其他应用不受影响。\n\n"
            + "顺带修掉的一个崩溃\n"
            + "技术文档 9.1 记录：外置模块冷启动、UTC 未恢复时，GPSBridge 会\n"
            + "注入 time=0 的位置，Android 12 的 LocationResult.validate 直接抛\n"
            + "IllegalArgumentException，打崩 system_server、整机框架软重启。\n"
            + "本模块在 validate 之前补齐时间戳，从根上堵住这次重启。\n"
            + "把「修复 time=0 崩溃」关掉，则改为丢弃这类不完整的帧（同样不崩，\n"
            + "但冷启动期间会短暂没有定位）。\n\n"
            + "必要条件\n"
            + "· LSPosed 里启用本模块，作用域只勾「地图 com.byd.launchermap」\n"
            + "· 本应用已获得 root（用于将 MMKV 配置同步到生效配置文件）\n"
            + "· 车要开动过：静止时航向不可信，模块会沿用上次行车航向\n\n"
            + "排查\n"
            + "· LSPosed 日志搜 GpsBias，应看到 listener ... onLocationChanged x1\n"
            + "  以及行车时每 60 秒一次的 apply lat=... brg=... 记录\n"
            + "· 若只看到 frame 没有 apply，检查车是否在动、值是否非 0\n"
            + "· 本地存储：MMKV（gpsbias）；生效配置文件：/data/local/tmp/gpsbias.conf";
}
