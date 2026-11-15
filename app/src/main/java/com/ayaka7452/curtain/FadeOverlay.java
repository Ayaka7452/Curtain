package com.ayaka7452.curtain;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.SurfaceControl;
import android.view.Surface;
import android.view.View;
import android.view.WindowManager;

import de.robv.android.xposed.XposedHelpers;

/**
 * 系统层黑色遮罩，用逐帧 alpha 实现快速渐变。
 *
 * 首选 SurfaceControl buffer 图层（仿系统锁屏灭屏动画 ColorFade 的实现）：
 * createSurface 画真实黑色 buffer，z 序取 ColorFade 同款的 0x40000000——
 * 这是经过系统验证能盖住状态栏 / 通知面板的层级（上一版 solid-color 图层
 * 缺 buffer 根本不渲染，WMS 窗口遮罩又压不住 Android 12+ 的
 * NotificationShade，两种失败形态都是「只有内容瞬间变黑」）。
 * Transaction 可跨线程调用，因此息屏 / 放行路径可以同步移除遮罩，
 * 系统点亮锁屏的瞬间不会闪出残留的全黑遮罩。
 *
 * API < 29 或 SurfaceControl 建层失败时，退回 WMS 窗口遮罩（该路径受
 * ViewRootImpl 线程约束，移除需回到创建线程；且压不住状态栏，仅作兜底）。
 *
 * 息屏时先渐变到全黑再关显示电源，遮罩保留；开屏时点亮显示后直接在已有
 * 遮罩上淡出、结束才移除——保留是关键：新建图层到首次合成有延迟，点亮
 * 显示不能等它，已有图层没有这个延迟，开屏不会先闪出原画面再变黑。
 */
public final class FadeOverlay {

    private static final String TAG = "Curtain";
    private static final int FRAME_MS = 16;

    /** SurfaceFlinger z 序：ColorFade 同款，系统验证可盖住状态栏。 */
    private static final int MASK_LAYER = 0x40000000;

    private final Context mContext;
    private final Handler mHandler;
    private final WindowManager mWindowManager;
    private final boolean mUseSurfaceControl;
    private final int mMaskWidth;
    private final int mMaskHeight;

    /** SurfaceControl 路径：图层 + 可画 buffer 的 Surface。 */
    private SurfaceControl mSc;
    private Surface mSurface;

    /** WMS 窗口兜底路径。 */
    private View mView;

    private float mAlpha = 0f;
    private Runnable mPending;

    public FadeOverlay(Context context, Handler handler) {
        mContext = context;
        mHandler = handler;
        mWindowManager = context == null
                ? null
                : (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
        // buffer 图层 + createSurface 需要 API 29+。
        mUseSurfaceControl = Build.VERSION.SDK_INT >= 29;
        // 取最长边做正方形遮罩：任意旋转方向下都能覆盖全屏（含状态栏）。
        if (context != null) {
            int side = Math.max(context.getResources().getDisplayMetrics().widthPixels,
                    context.getResources().getDisplayMetrics().heightPixels);
            mMaskWidth = side;
            mMaskHeight = side;
        } else {
            mMaskWidth = 0;
            mMaskHeight = 0;
        }
    }

    public boolean hasContext() {
        return mContext != null && (mUseSurfaceControl || mWindowManager != null);
    }

    private WindowManager.LayoutParams params(int type) {
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_FULLSCREEN
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT);
        lp.setTitle(TAG);
        return lp;
    }

    private void ensureMask() {
        if (hasMask() || mContext == null) {
            return;
        }
        if (mUseSurfaceControl) {
            try {
                SurfaceControl sc = new SurfaceControl.Builder()
                        .setName(TAG)
                        .setBufferSize(mMaskWidth, mMaskHeight)
                        .setFormat(PixelFormat.TRANSLUCENT)
                        .build();
                // createSurface / Transaction.show / setLayerStack 是 hide API
                // （编译 SDK 不可见），反射调用。
                Surface surface = (Surface) XposedHelpers.callMethod(sc, "createSurface");
                Canvas canvas = surface.lockCanvas(null);
                try {
                    canvas.drawColor(Color.BLACK);
                } finally {
                    surface.unlockCanvasAndPost(canvas);
                }
                // 事务：最高层级 + 显示 + 目标显示器的 layerStack（ColorFade
                // 原版显式设置，不设可能在非 0 layerStack 的设备上落到错的屏）。
                SurfaceControl.Transaction tr = new SurfaceControl.Transaction();
                tr.setLayer(sc, MASK_LAYER);
                tr.setAlpha(sc, mAlpha);
                try {
                    XposedHelpers.callMethod(tr, "setLayerStack", sc,
                            Integer.valueOf(displayLayerStack()));
                } catch (Throwable ignored) {
                }
                XposedHelpers.callMethod(tr, "show", sc);
                tr.apply();
                mSc = sc;
                mSurface = surface;
                XUtils.xLog(TAG, "mask: SurfaceControl attached, size="
                        + mMaskWidth + "x" + mMaskHeight
                        + ", layerStack=" + displayLayerStack());
                return;
            } catch (Throwable t) {
                XUtils.xLog(TAG, "mask: SurfaceControl failed, fallback to window:", t);
            }
        }
        if (mWindowManager == null) {
            return;
        }
        int[] types = {
                WindowManager.LayoutParams.TYPE_SYSTEM_ERROR,
                WindowManager.LayoutParams.TYPE_SYSTEM_OVERLAY,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        };
        for (int type : types) {
            View view = new View(mContext);
            view.setBackgroundColor(Color.BLACK);
            view.setAlpha(mAlpha);
            try {
                mWindowManager.addView(view, params(type));
                mView = view;
                XUtils.xLog(TAG, "mask: window attached, type=" + type);
                return;
            } catch (Throwable t) {
                XUtils.xLog(TAG, "mask: window type " + type + " rejected:", t);
            }
        }
        XUtils.xLog(TAG, "mask: cannot attach fade mask, instant switch");
    }

    /** 默认显示器的 layerStack（hide API，读不到按 0 处理）。 */
    private int displayLayerStack() {
        try {
            Object display = ((android.hardware.display.DisplayManager) mContext
                    .getSystemService(Context.DISPLAY_SERVICE))
                    .getDisplay(android.view.Display.DEFAULT_DISPLAY);
            Object stack = XposedHelpers.callMethod(display, "getLayerStack");
            if (stack instanceof Integer) {
                return (Integer) stack;
            }
        } catch (Throwable ignored) {
        }
        return 0;
    }

    private boolean hasMask() {
        return mSc != null || mView != null;
    }

    private void setMaskAlpha(float alpha) {
        if (mSc != null) {
            try {
                SurfaceControl.Transaction tr = new SurfaceControl.Transaction();
                tr.setAlpha(mSc, alpha);
                tr.apply();
            } catch (Throwable t) {
                Log.w(TAG, "sc alpha failed", t);
            }
        } else if (mView != null) {
            mView.setAlpha(alpha);
        }
    }

    /**
     * 移除遮罩。SurfaceControl 路径任意线程可同步执行（SF 事务无线程约束）；
     * WMS 窗口路径受 ViewRootImpl 线程约束，非创建线程时转投 handler。
     */
    private void removeMask() {
        if (mSc != null) {
            try {
                mSurface.release();
                mSc.release();
            } catch (Throwable t) {
                Log.w(TAG, "release sc failed", t);
            }
            mSurface = null;
            mSc = null;
        }
        if (mView != null && mWindowManager != null) {
            boolean onMaskThread = Looper.myLooper() == mHandler.getLooper();
            if (onMaskThread) {
                try {
                    mWindowManager.removeView(mView);
                } catch (Throwable t) {
                    Log.w(TAG, "remove overlay failed", t);
                }
                mView = null;
            } else {
                final View victim = mView;
                mView = null;
                mHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            mWindowManager.removeView(victim);
                        } catch (Throwable t) {
                            Log.w(TAG, "remove overlay failed", t);
                        }
                    }
                });
            }
        }
    }

    /** 立刻铺满黑（开屏路径：遮罩已在屏上时无新建延迟）。 */
    public void setFull() {
        cancelPending();
        mAlpha = 1f;
        ensureMask();
        setMaskAlpha(mAlpha);
    }

    /** 渐变到目标透明度，结束后回调。使用 ease-out 曲线，收尾更柔和。 */
    public void fadeTo(final float target, final int durationMs, final Runnable onEnd) {
        ensureMask();
        cancelPending();
        if (!hasMask()) {
            if (onEnd != null) {
                onEnd.run();
            }
            return;
        }

        final float from = mAlpha;
        final long start = SystemClock.uptimeMillis();
        final int duration = Math.max(FRAME_MS, durationMs);

        mPending = new Runnable() {
            @Override
            public void run() {
                boolean done;
                try {
                    if (!hasMask()) {
                        done = true;
                    } else {
                        float t = Math.min(1f,
                                (SystemClock.uptimeMillis() - start) / (float) duration);
                        float eased = 1f - (1f - t) * (1f - t);
                        mAlpha = from + (target - from) * eased;
                        setMaskAlpha(mAlpha);
                        if (t < 1f) {
                            mHandler.postDelayed(this, FRAME_MS);
                            done = false;
                        } else {
                            mAlpha = target;
                            setMaskAlpha(mAlpha);
                            done = true;
                        }
                    }
                } catch (Throwable t) {
                    Log.w(TAG, "fade frame failed", t);
                    done = true;
                }
                if (done) {
                    mPending = null;
                    if (onEnd != null) {
                        onEnd.run();
                    }
                }
            }
        };
        mHandler.post(mPending);
    }

    private void cancelPending() {
        if (mPending != null) {
            mHandler.removeCallbacks(mPending);
            mPending = null;
        }
    }

    /**
     * 取消动画并移除遮罩，不触发完成回调。用于主开关关闭、系统放行（锁屏 /
     * 息屏接管）或开屏淡出完成后的复位。SurfaceControl 路径同步生效。
     */
    public void cancel() {
        cancelPending();
        removeMask();
        mAlpha = 0f;
    }
}
