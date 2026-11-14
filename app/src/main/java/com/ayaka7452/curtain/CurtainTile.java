package com.ayaka7452.curtain;

import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** 快速设置磁贴：一键开关 Curtain 主开关。 */
public class CurtainTile extends TileService {

    @Override
    public void onStartListening() {
        super.onStartListening();
        refresh();
    }

    @Override
    public void onClick() {
        super.onClick();
        if (!isUsable()) {
            refresh();
            return;
        }
        boolean next = !Prefs.get(this).getBoolean(Prefs.KEY_ENABLED, false);
        Prefs.setEnabled(this, next);
        refresh();
    }

    private void refresh() {
        Tile tile = getQsTile();
        if (tile == null) {
            return;
        }
        boolean usable = isUsable();
        boolean enabled = Prefs.get(this).getBoolean(Prefs.KEY_ENABLED, false);
        tile.setState(!usable ? Tile.STATE_UNAVAILABLE
                : (enabled ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE));
        tile.updateTile();
    }

    /** 与 MainActivity 同一判据：模块没被注入（或版本不匹配）时不开放任何配置入口。 */
    private boolean isUsable() {
        return FrameworkState.isActive(this)
                || MainActivity.getActiveVersion() == BuildConfig.VERSION_CODE;
    }
}
