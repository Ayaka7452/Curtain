package com.ayaka7452.curtain;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.service.quicksettings.TileService;
import android.view.View;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

/**
 * 主界面，流程对齐旧模块 MainActivity：
 *  onCreate / onResume 调 main()；checkEdXposed 捕获 MODE_WORLD_READABLE 的
 *  SecurityException 弹窗提示（可忽略继续）；激活检测只用 getActiveVersion()：
 *  0 = 未激活、== 版本号 = 已激活、其它 = 版本不匹配。
 *
 * 已拍板保留的差别：渐变时长滑杆与恢复默认；未激活 / 版本不匹配时锁定全部
 * 配置控件（避免误以为已生效）；支持 am start --ez power 的外部开关。
 */
public class MainActivity extends Activity {

    /** 模块未激活时返回 0；XMain.hookSelf 会 hook 成本模块的版本号（对齐旧模块）。 */
    public static int getActiveVersion() {
        return 0;
    }

    private SharedPreferences xConf;
    private Switch mSwitchEnabled;
    private CheckBox mCheckKeepAwake;
    private SeekBar mSeekFade;
    private TextView mTvFadeValue;
    private TextView mTvActive;
    private View mFadeReset;
    private boolean mLoading;
    private boolean mUsable;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        bindViews();
        bindListeners();
    }

    @Override
    protected void onResume() {
        super.onResume();
        main();
    }

    private void bindViews() {
        mSwitchEnabled = findViewById(R.id.switch_enabled);
        mCheckKeepAwake = findViewById(R.id.check_keep_awake);
        mSeekFade = findViewById(R.id.seek_fade);
        mTvFadeValue = findViewById(R.id.tv_fade_value);
        mTvActive = findViewById(R.id.tv_active);
        mFadeReset = findViewById(R.id.tv_fade_reset);

        TextView tvVersion = findViewById(R.id.tv_version);
        tvVersion.setText(getString(R.string.version_line, BuildConfig.VERSION_NAME));

        TextView tvLink = findViewById(R.id.tv_link);
        tvLink.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW,
                            Uri.parse(getString(R.string.author_url))));
                } catch (Exception ignored) {
                    // 没有浏览器时忽略
                }
            }
        });
    }

    private void bindListeners() {
        mSwitchEnabled.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton button, boolean isChecked) {
                if (mLoading || !mUsable || xConf == null) {
                    return;
                }
                if (!Prefs.setEnabled(MainActivity.this, isChecked)) {
                    Toast.makeText(MainActivity.this, R.string.failed_tips,
                            Toast.LENGTH_SHORT).show();
                }
                mCheckKeepAwake.setEnabled(isChecked);
                requestTileRefresh();
            }
        });

        mCheckKeepAwake.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton button, boolean isChecked) {
                if (mLoading || !mUsable || xConf == null) {
                    return;
                }
                if (!Prefs.setKeepAwake(MainActivity.this, isChecked)) {
                    Toast.makeText(MainActivity.this, R.string.disable_sleep_error_tips,
                            Toast.LENGTH_SHORT).show();
                }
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

        mFadeReset.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!mUsable || xConf == null) {
                    return;
                }
                Prefs.setFadeMs(MainActivity.this, Prefs.DEFAULT_FADE_MS);
                mSeekFade.setProgress(Prefs.fadeProgress(Prefs.DEFAULT_FADE_MS));
                mTvFadeValue.setText(getString(R.string.fade_duration_value,
                        Prefs.DEFAULT_FADE_MS));
            }
        });
    }

    /** 对齐旧模块 main()：激活判定 -> 状态与控件刷新 -> 配置打开 -> 外部 power extra。 */
    private void main() {
        int active = getActiveVersion();
        mUsable = active == BuildConfig.VERSION_CODE;

        mLoading = true;
        if (mUsable) {
            mTvActive.setText(R.string.active_ok);
        } else if (active == 0) {
            // 未激活：红色提示，与旧模块 active_tips 行为一致
            mTvActive.setVisibility(View.VISIBLE);
            mTvActive.setText(R.string.active_none);
            mTvActive.setTextColor(0xFFFF5252);
        } else {
            mTvActive.setVisibility(View.VISIBLE);
            mTvActive.setText(R.string.active_mismatch);
            mTvActive.setTextColor(0xFFFF5252);
        }
        if (mUsable) {
            mTvActive.setTextColor(0xFF2E7D32);
        }

        // 未激活 / 版本不匹配时锁定全部配置入口（已拍板）
        mSwitchEnabled.setEnabled(mUsable);
        mCheckKeepAwake.setEnabled(mUsable && xConf != null
                && xConf.getBoolean(Prefs.KEY_ENABLED, false));
        mSeekFade.setEnabled(mUsable);
        mFadeReset.setEnabled(mUsable);
        float alpha = mUsable ? 1.0f : 0.45f;
        mSwitchEnabled.setAlpha(alpha);
        mCheckKeepAwake.setAlpha(alpha);
        mSeekFade.setAlpha(alpha);
        mTvFadeValue.setAlpha(alpha);
        mFadeReset.setAlpha(alpha);

        checkEdXposed();
        if (xConf == null) {
            mLoading = false;
            return;
        }

        int fadeMs = Prefs.fadeMs(xConf);
        mSeekFade.setProgress(Prefs.fadeProgress(fadeMs));
        mTvFadeValue.setText(getString(R.string.fade_duration_value, fadeMs));
        mCheckKeepAwake.setChecked(xConf.getBoolean(Prefs.KEY_KEEP_AWAKE,
                Prefs.DEFAULT_KEEP_AWAKE));

        // 外部 shell 控制（对齐旧模块）：am start -n com.ayaka7452.curtain/.MainActivity
        // --ez power true/false
        if (getIntent().hasExtra(Prefs.KEY_ENABLED)) {
            boolean value = getIntent().getBooleanExtra(Prefs.KEY_ENABLED, false);
            if (!Prefs.setEnabled(this, value)) {
                Toast.makeText(this, R.string.failed_tips, Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(this, R.string.success_tips, Toast.LENGTH_SHORT).show();
            }
            requestTileRefresh();
            finish();
            return;
        }

        boolean enabled = xConf.getBoolean(Prefs.KEY_ENABLED, false);
        mSwitchEnabled.setChecked(enabled);
        mLoading = false;
    }

    /**
     * 对齐旧模块 checkEdXposed：MODE_WORLD_READABLE 被系统拒绝时提示。
     * 「确定」退出，「忽略」继续（此时配置无法写入，模块不会生效）。
     */
    private void checkEdXposed() {
        try {
            xConf = Prefs.open(this);
        } catch (SecurityException unused) {
            xConf = null;
            new AlertDialog.Builder(this)
                    .setMessage(getString(R.string.not_supported))
                    .setPositiveButton(android.R.string.ok,
                            new DialogInterface.OnClickListener() {
                                @Override
                                public void onClick(DialogInterface dialog, int which) {
                                    finish();
                                }
                            })
                    .setNegativeButton(R.string.ignore, null)
                    .show();
        }
    }

    private void requestTileRefresh() {
        if (android.os.Build.VERSION.SDK_INT >= 24) {
            TileService.requestListeningState(this,
                    new ComponentName(this, CurtainTile.class));
        }
    }
}
