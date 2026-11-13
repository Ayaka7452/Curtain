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
        boolean next = !Prefs.get(this).getBoolean(Prefs.KEY_ENABLED, false);
        Prefs.get(this).edit().putBoolean(Prefs.KEY_ENABLED, next).commit();
        refresh();
    }

    private void refresh() {
        Tile tile = getQsTile();
        if (tile == null) {
            return;
        }
        boolean enabled = Prefs.get(this).getBoolean(Prefs.KEY_ENABLED, false);
        tile.setState(enabled ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        tile.updateTile();
    }
}
