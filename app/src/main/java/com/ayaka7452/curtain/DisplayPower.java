package com.ayaka7452.curtain;

import android.os.Build;
import android.os.IBinder;

import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/** 反射调用 SurfaceControl.setDisplayPowerMode，按系统版本取 display token。 */
public final class DisplayPower {

    /** SurfaceControl.POWER_MODE_OFF */
    public static final int MODE_OFF = 0;
    /** SurfaceControl.POWER_MODE_NORMAL */
    public static final int MODE_ON = 2;

    private DisplayPower() {
    }

    public static void setMode(ClassLoader classLoader, int mode) {
        try {
            IBinder token = getDisplayToken(classLoader);
            if (token == null) {
                XposedBridge.log("Curtain: display token unavailable");
                return;
            }
            Class<?> surfaceControl =
                    XposedHelpers.findClass("android.view.SurfaceControl", classLoader);
            XposedHelpers.callStaticMethod(surfaceControl, "setDisplayPowerMode", token, mode);
        } catch (Throwable t) {
            XposedBridge.log(t);
        }
    }

    private static IBinder getDisplayToken(ClassLoader classLoader) {
        if (Build.VERSION.SDK_INT >= 34) {
            try {
                Class<?> displayControl = XposedHelpers.findClass(
                        "com.android.server.display.DisplayControl", classLoader);
                long[] ids = (long[]) XposedHelpers.callStaticMethod(
                        displayControl, "getPhysicalDisplayIds");
                if (ids != null && ids.length > 0) {
                    return (IBinder) XposedHelpers.callStaticMethod(
                            displayControl, "getPhysicalDisplayToken", ids[0]);
                }
            } catch (Throwable t) {
                XposedBridge.log(t);
            }
            return null;
        }

        Class<?> surfaceControl =
                XposedHelpers.findClass("android.view.SurfaceControl", classLoader);
        if (Build.VERSION.SDK_INT >= 29) {
            return (IBinder) XposedHelpers.callStaticMethod(
                    surfaceControl, "getInternalDisplayToken");
        }
        return (IBinder) XposedHelpers.callStaticMethod(
                surfaceControl, "getBuiltInDisplay", 0);
    }
}
