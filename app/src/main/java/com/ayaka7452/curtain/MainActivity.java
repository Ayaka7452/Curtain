package com.ayaka7452.curtain;

import android.app.Activity;
import android.content.ComponentName;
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

public class MainActivity extends Activity {

    /** 模块未激活时返回 0；XMain 会 hook 成本模块的 VERSION_CODE。 */
    public static int getActiveVersion() {
        return 0;
    }

    private SharedPreferences mPrefs;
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

        mPrefs = Prefs.get(this);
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

        mSwitchEnabled.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton button, boolean isChecked) {
                if (mLoading || !mUsable) {
                    return;
                }
                Prefs.setEnabled(MainActivity.this, isChecked);
                mCheckKeepAwake.setEnabled(isChecked);
                requestTileRefresh();
            }
        });

        mCheckKeepAwake.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton button, boolean isChecked) {
                if (mLoading || !mUsable) {
                    return;
                }
                Prefs.setKeepAwake(MainActivity.this, isChecked);
            }
        });

        mSeekFade.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int ms = Prefs.MIN_FADE_MS + progress;
                mTvFadeValue.setText(getString(R.string.fade_duration_value, ms));
                if (fromUser && !mLoading && mUsable) {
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
                if (!mUsable) {
                    return;
                }
                Prefs.setFadeMs(MainActivity.this, Prefs.DEFAULT_FADE_MS);
                mSeekFade.setProgress(Prefs.fadeProgress(Prefs.DEFAULT_FADE_MS));
                mTvFadeValue.setText(getString(R.string.fade_duration_value,
                        Prefs.DEFAULT_FADE_MS));
            }
        });

        // 长按状态行：直接看 system_server 写回的内部诊断（hook 数量、配置可读性、
        // ROM 版本），省去抓框架日志。诊断未写入时静默，不弹任何东西。
        mTvActive.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                String diag = FrameworkState.diagnostic(MainActivity.this);
                if (diag == null || diag.length() == 0) {
                    return false;
                }
                Toast.makeText(MainActivity.this, diag, Toast.LENGTH_LONG).show();
                return true;
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void refresh() {
        mLoading = true;

        boolean enabled = mPrefs.getBoolean(Prefs.KEY_ENABLED, false);
        mSwitchEnabled.setChecked(enabled);
        mCheckKeepAwake.setChecked(mPrefs.getBoolean(Prefs.KEY_KEEP_AWAKE,
                Prefs.DEFAULT_KEEP_AWAKE));

        int fadeMs = Prefs.fadeMs(mPrefs);
        mSeekFade.setProgress(Prefs.fadeProgress(fadeMs));
        mTvFadeValue.setText(getString(R.string.fade_duration_value, fadeMs));

        // 模块没被注入（或注入的是旧版本）时不开放任何配置入口，避免误以为已生效。
        // framework 标记由 system_server 写入：只勾了系统框架、没勾模块自身时也能放行。
        boolean framework = FrameworkState.isActive(this);
        int active = getActiveVersion();
        mUsable = framework || active == BuildConfig.VERSION_CODE;

        mSwitchEnabled.setEnabled(mUsable);
        mCheckKeepAwake.setEnabled(mUsable && enabled);
        mSeekFade.setEnabled(mUsable);
        mFadeReset.setEnabled(mUsable);
        float alpha = mUsable ? 1.0f : 0.45f;
        mSwitchEnabled.setAlpha(alpha);
        mCheckKeepAwake.setAlpha(alpha);
        mSeekFade.setAlpha(alpha);
        mTvFadeValue.setAlpha(alpha);
        mFadeReset.setAlpha(alpha);

        if (framework) {
            mTvActive.setText(R.string.active_ok);
        } else if (active == BuildConfig.VERSION_CODE) {
            mTvActive.setText(R.string.active_framework_missing);
        } else if (active == 0) {
            mTvActive.setText(R.string.active_none);
        } else {
            mTvActive.setText(R.string.active_mismatch);
        }

        mLoading = false;
    }

    private void requestTileRefresh() {
        if (android.os.Build.VERSION.SDK_INT >= 24) {
            TileService.requestListeningState(this,
                    new ComponentName(this, CurtainTile.class));
        }
    }
}
