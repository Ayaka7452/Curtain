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
    private boolean mLoading;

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
                if (mLoading) {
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
                if (mLoading) {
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
                if (fromUser && !mLoading) {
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
        mCheckKeepAwake.setEnabled(enabled);

        int fadeMs = Prefs.fadeMs(mPrefs);
        mSeekFade.setProgress(Prefs.fadeProgress(fadeMs));
        mTvFadeValue.setText(getString(R.string.fade_duration_value, fadeMs));

        // 系统框架标记才是「功能真的生效」的判据。hookSelf 只说明模块进程被注入，
        // 用户只勾了 Curtain 自己时也会命中，必须区分开，避免假阳性。
        int active = getActiveVersion();
        if (FrameworkState.isActive(this)) {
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
