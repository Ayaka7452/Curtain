package com.ayaka7452.curtain;

import android.os.IBinder;

import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/** 反射调用 setDisplayPowerMode，按 ROM 实际情况逐个尝试 display token 与调用入口。 */
public final class DisplayPower {

    /** SurfaceControl.POWER_MODE_OFF */
    public static final int MODE_OFF = 0;
    /** SurfaceControl.POWER_MODE_NORMAL */
    public static final int MODE_ON = 2;

    private DisplayPower() {
    }

    public static void setMode(ClassLoader classLoader, int mode) {
        IBinder token = getDisplayToken(classLoader);
        if (token == null) {
            XposedBridge.log("Curtain: display token unavailable, switch aborted");
            return;
        }
        // 不同 Android 版本里该方法可能在 SurfaceControl，也可能下沉到 DisplayControl
        String[] owners = {
                "android.view.SurfaceControl",
                "com.android.server.display.DisplayControl"
        };
        for (String owner : owners) {
            try {
                Class<?> clazz = XposedHelpers.findClass(owner, classLoader);
                XposedHelpers.callStaticMethod(clazz, "setDisplayPowerMode",
                        token, Integer.valueOf(mode));
                XposedBridge.log("Curtain: setDisplayPowerMode(" + mode + ") via " + owner + " OK");
                return;
            } catch (Throwable ignored) {
            }
        }
        XposedBridge.log("Curtain: setDisplayPowerMode not found on this ROM");
    }

    private static IBinder getDisplayToken(ClassLoader classLoader) {
        IBinder token = fromDisplayControl(classLoader);
        if (token != null) {
            return token;
        }
        token = fromSurfaceControl(classLoader, "getInternalDisplayToken");
        if (token != null) {
            return token;
        }
        return fromSurfaceControl(classLoader, "getBuiltInDisplay");
    }

    private static IBinder fromDisplayControl(ClassLoader classLoader) {
        try {
            Class<?> dc = XposedHelpers.findClass(
                    "com.android.server.display.DisplayControl", classLoader);
            Object ids = XposedHelpers.callStaticMethod(dc, "getPhysicalDisplayIds");
            if (ids instanceof long[] && ((long[]) ids).length > 0) {
                return (IBinder) XposedHelpers.callStaticMethod(
                        dc, "getPhysicalDisplayToken", Long.valueOf(((long[]) ids)[0]));
            }
            if (ids instanceof int[] && ((int[]) ids).length > 0) {
                return (IBinder) XposedHelpers.callStaticMethod(
                        dc, "getPhysicalDisplayToken", Long.valueOf(((int[]) ids)[0]));
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static IBinder fromSurfaceControl(ClassLoader classLoader, String method) {
        try {
            Class<?> sc = XposedHelpers.findClass("android.view.SurfaceControl", classLoader);
            if ("getBuiltInDisplay".equals(method)) {
                return (IBinder) XposedHelpers.callStaticMethod(
                        sc, method, Integer.valueOf(0));
            }
            return (IBinder) XposedHelpers.callStaticMethod(sc, method);
        } catch (Throwable ignored) {
            return null;
        }
    }
}
