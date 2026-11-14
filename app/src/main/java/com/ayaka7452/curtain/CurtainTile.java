package com.ayaka7452.curtain;

import android.content.SharedPreferences;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import android.widget.Toast;

/**
 * 快速设置磁贴，实现对齐旧模块 QuickStartService：
 * onCreate 打开 x_conf（SecurityException 提示）；onClick 按当前状态翻转并写 power；
 * onTileAdded / onStartListening 按配置同步状态。
 *
 * 已拍板差别：模块未激活（getActiveVersion 版本不匹配）时磁贴置为不可用。
 */
public class CurtainTile extends TileService {

    private SharedPreferences xConf;

    @Override
    public void onCreate() {
        super.onCreate();
        try {
            xConf = Prefs.open(this);
        } catch (SecurityException e) {
            xConf = null;
            Toast.makeText(this, "error: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public void onClick() {
        super.onClick();
        Tile tile = getQsTile();
        if (tile == null) {
            return;
        }
        if (xConf == null || !isUsable()) {
            syncFromPrefs();
            return;
        }
        int state = tile.getState();
        if (state == Tile.STATE_ACTIVE) {
            tile.setState(Tile.STATE_INACTIVE);
            xConf.edit().putBoolean(Prefs.KEY_ENABLED, false).apply();
        } else if (state == Tile.STATE_INACTIVE) {
            tile.setState(Tile.STATE_ACTIVE);
            xConf.edit().putBoolean(Prefs.KEY_ENABLED, true).apply();
        }
        tile.updateTile();
    }

    @Override
    public void onTileAdded() {
        super.onTileAdded();
        syncFromPrefs();
    }

    @Override
    public void onStartListening() {
        super.onStartListening();
        syncFromPrefs();
    }

    /** 按配置与激活状态同步磁贴显示。 */
    private void syncFromPrefs() {
        Tile tile = getQsTile();
        if (tile == null || xConf == null) {
            return;
        }
        if (!isUsable()) {
            tile.setState(Tile.STATE_UNAVAILABLE);
        } else {
            tile.setState(xConf.getBoolean(Prefs.KEY_ENABLED, false)
                    ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        }
        tile.updateTile();
    }

    private boolean isUsable() {
        return MainActivity.getActiveVersion() == BuildConfig.VERSION_CODE;
    }
}
