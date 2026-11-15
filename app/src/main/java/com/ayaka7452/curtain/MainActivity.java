package com.ayaka7452.curtain;

import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.service.quicksettings.TileService;
import android.util.TypedValue;
import android.view.View;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.card.MaterialCardView;
import com.google.android.material.materialswitch.MaterialSwitch;

/**
 * 主界面，Material 3，与 NFC Card Switcher 同一设计语言：
 * 工具栏标题 + 激活状态 Hero 卡 + 分组功能卡 + 使用提示 + 关于。
 *
 * 流程对齐旧模块 MainActivity：onCreate / onResume 刷新；激活检测只用
 * getActiveVersion()（0 = 未激活、== 版本号 = 已激活、其它 = 版本不匹配）。
 *
 * 与旧模块的差别（均经拍板）：
 *  - MODE_WORLD_READABLE 被拒时不再弹窗（未激活时控件本就锁定，弹窗多余），
 *    静默降级为只读界面；
 *  - 保持系统唤醒为独立开关，与主开关互不联动；
 *  - 未激活 / 版本不匹配时锁定全部配置控件（避免误以为已生效）；
 *  - 渐变时长滑杆与恢复默认；支持 am start --ez power 的外部开关。
 */
public class MainActivity extends AppCompatActivity {

    /** 模块未激活时返回 0；XMain.hookSelf 会 hook 成本模块的版本号（对齐旧模块）。 */
    public static int getActiveVersion() {
        return 0;
    }

    private MaterialCardView mHeroCard;
    private TextView mIconCircle;
    private TextView mTvHeroTitle;
    private TextView mTvHeroDesc;
    private MaterialSwitch mSwitchEnabled;
    private MaterialSwitch mSwitchKeepAwake;
    private SeekBar mSeekFade;
    private TextView mTvFadeValue;
    private View mFadeReset;
    private SharedPreferences xConf;
    private boolean mLoading;
    private boolean mUsable;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        // Follow the system night mode before any view is created.
        int night = getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK;
        setTheme(night == Configuration.UI_MODE_NIGHT_YES
                ? R.style.AppThemeDark : R.style.AppThemeLight);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        ((TextView) findViewById(R.id.tv_about)).setMovementMethod(
                android.text.method.LinkMovementMethod.getInstance());

        bindViews();
        bindListeners();
    }

    @Override
    protected void onResume() {
        super.onResume();
        main();
    }

    private void bindViews() {
        mHeroCard = findViewById(R.id.heroCard);
        mIconCircle = findViewById(R.id.iconCircle);
        mTvHeroTitle = findViewById(R.id.tvHeroTitle);
        mTvHeroDesc = findViewById(R.id.tvHeroDesc);
        mSwitchEnabled = findViewById(R.id.switch_enabled);
        mSwitchKeepAwake = findViewById(R.id.check_keep_awake);
        mSeekFade = findViewById(R.id.seek_fade);
        mTvFadeValue = findViewById(R.id.tv_fade_value);
        mFadeReset = findViewById(R.id.tv_fade_reset);

        // 版本号放工具栏副标题，主界面不再有第二行标题 / 版本行。
        androidx.appcompat.widget.Toolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setSubtitle("v" + BuildConfig.VERSION_NAME);
    }

    private void bindListeners() {
        mSwitchEnabled.setOnCheckedChangeListener((button, isChecked) -> {
            if (mLoading || !mUsable || xConf == null) {
                return;
            }
            if (!Prefs.setEnabled(this, isChecked)) {
                toast(getString(R.string.failed_tips));
            }
            requestTileRefresh();
        });

        mSwitchKeepAwake.setOnCheckedChangeListener((button, isChecked) -> {
            if (mLoading || !mUsable || xConf == null) {
                return;
            }
            if (!Prefs.setKeepAwake(this, isChecked)) {
                toast(getString(R.string.disable_sleep_error_tips));
            }
        });

        mSeekFade.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int ms = Prefs.MIN_FADE_MS + progress;
                mTvFadeValue.setText(getString(R.string.fade_duration_value, ms));
                if (fromUser && !mLoading && mUsable && xConf != null) {
                    Prefs.setFadeMs(MainActivity.this, ms);
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });

        mFadeReset.setOnClickListener(v -> {
            if (!mUsable || xConf == null) {
                return;
            }
            Prefs.setFadeMs(this, Prefs.DEFAULT_FADE_MS);
            mSeekFade.setProgress(Prefs.fadeProgress(Prefs.DEFAULT_FADE_MS));
            mTvFadeValue.setText(getString(R.string.fade_duration_value,
                    Prefs.DEFAULT_FADE_MS));
        });
    }

    /** 对齐旧模块 main()：激活判定 -> 状态与控件刷新 -> 配置打开 -> 外部 power extra。 */
    private void main() {
        int active = getActiveVersion();
        mUsable = active == BuildConfig.VERSION_CODE;

        refreshHero(active);

        mLoading = true;
        // 未激活 / 版本不匹配时锁定全部配置入口（已拍板）；
        // 保持系统唤醒为独立开关，不再跟随主开关启停（已拍板）。
        float alpha = mUsable ? 1.0f : 0.45f;
        mSwitchEnabled.setEnabled(mUsable);
        mSwitchKeepAwake.setEnabled(mUsable);
        mSeekFade.setEnabled(mUsable);
        mFadeReset.setEnabled(mUsable);
        mSwitchEnabled.setAlpha(alpha);
        mSwitchKeepAwake.setAlpha(alpha);
        mSeekFade.setAlpha(alpha);
        mTvFadeValue.setAlpha(alpha);
        mFadeReset.setAlpha(alpha);

        // MODE_WORLD_READABLE 被拒时静默降级：不再弹窗（已拍板，弹窗不优雅）。
        // 此时控件写入失败会 toast 提示，界面显示不受影响。
        try {
            xConf = Prefs.open(this);
        } catch (SecurityException unused) {
            xConf = null;
        }

        if (xConf != null) {
            int fadeMs = Prefs.fadeMs(xConf);
            mSeekFade.setProgress(Prefs.fadeProgress(fadeMs));
            mTvFadeValue.setText(getString(R.string.fade_duration_value, fadeMs));
            mSwitchKeepAwake.setChecked(xConf.getBoolean(Prefs.KEY_KEEP_AWAKE,
                    Prefs.DEFAULT_KEEP_AWAKE));

            // 外部 shell 控制（对齐旧模块）：am start --ez power true/false
            if (getIntent().hasExtra(Prefs.KEY_ENABLED)) {
                boolean value = getIntent().getBooleanExtra(Prefs.KEY_ENABLED, false);
                if (!Prefs.setEnabled(this, value)) {
                    toast(getString(R.string.failed_tips));
                } else {
                    toast(getString(R.string.success_tips));
                }
                requestTileRefresh();
                finish();
                return;
            }

            mSwitchEnabled.setChecked(xConf.getBoolean(Prefs.KEY_ENABLED, false));
        } else {
            mSwitchKeepAwake.setChecked(false);
            mSwitchEnabled.setChecked(false);
        }
        mLoading = false;
    }

    /**
     * 激活状态 Hero 卡（ref: NFC Card Switcher）：teal 实色 + 白色 ✓ 圆圈
     * 表示已生效，中性灰 + "!" 表示未激活或版本不匹配，颜色全部走主题 attr。
     */
    private void refreshHero(int active) {
        boolean ok = active == BuildConfig.VERSION_CODE;
        int bg = themeColor(ok ? R.attr.heroOkBg : R.attr.heroOffBg);
        int on = themeColor(ok ? R.attr.heroOkOn : R.attr.heroOffOn);
        mHeroCard.setCardBackgroundColor(bg);
        mTvHeroTitle.setTextColor(on);
        mTvHeroDesc.setTextColor(androidx.core.graphics.ColorUtils
                .setAlphaComponent(on, 200));

        if (ok) {
            mTvHeroTitle.setText(R.string.status_ok);
            mTvHeroDesc.setText(R.string.status_ok_desc);
        } else if (active == 0) {
            mTvHeroTitle.setText(R.string.status_none);
            mTvHeroDesc.setText(R.string.status_none_desc);
        } else {
            mTvHeroTitle.setText(R.string.status_mismatch);
            mTvHeroDesc.setText(R.string.status_mismatch_desc);
        }

        mIconCircle.setText(ok ? "✓" : "!");
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(Color.WHITE);
        mIconCircle.setBackground(circle);
        mIconCircle.setTextColor(bg);
        mIconCircle.setTypeface(Typeface.DEFAULT_BOLD);
    }

    private void requestTileRefresh() {
        if (android.os.Build.VERSION.SDK_INT >= 24) {
            TileService.requestListeningState(this,
                    new ComponentName(this, CurtainTile.class));
        }
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    /** 解析 Material/主题颜色 attr 为具体颜色值（代码构建的视图用）。 */
    private int themeColor(int attr) {
        TypedValue tv = new TypedValue();
        getTheme().resolveAttribute(attr, tv, true);
        return tv.data;
    }
}
