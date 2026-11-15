package com.ayaka7452.curtain;

import android.content.Context;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;
import android.view.WindowManager;
import android.view.SurfaceControl;

import de.robv.android.xposed.XposedHelpers;

/**
 * 系统层黑色遮罩，用逐帧 alpha 实现快速渐变。
 *
 * 首选 SurfaceControl solid-color 图层（system_server 有 ACCESS_SURFACE_FLINGER）：
 * 直接在 SurfaceFlinger 建 layer，z 序设到极大值，必然压住包括状态栏 / 通知
 * 面板在内的所有 WMS 窗口——WMS 窗口遮罩（旧实现）压不住 Android 12+ 的
 * NotificationShade，息屏渐变时状态栏时钟信号会一直亮到 display 断电瞬间，
 * 用户看到「状态栏瞬间熄灭/点亮」。SurfaceControl 方案没有这个问题。
 *
 * API < 29（无 Transaction.setColor）或 SurfaceControl 建层失败时，退回旧
 * WMS 窗口遮罩（TYPE_SYSTEM_ERROR 等，从高到低尝试）。
 *
 * 息屏时先渐变到全黑再关显示电源，遮罩保留；开屏时点亮显示后直接在已有
 * 遮罩上淡出、结束才移除——保留是关键：新建图层到首次合成有延迟，点亮
 * 显示不能等它，已有图层没有这个延迟，开屏不会先闪出原画面再变黑。
 *
 * 注意：遮罩必须是半透明合成（solid color layer 的 alpha），不透明的话
 * 渐变会退化成一瞬间全黑。若系统不允许挂载遮罩，fadeTo 会立刻回调，
 * 由调用方退化为瞬间切换，功能不丢。
 */
public final class FadeOverlay {

    private static final String TAG = "Curtain";
    private static final int FRAME_MS = 16;

    /** SurfaceFlinger z 序：远超 WMS 任何窗口的层级。 */
    private static final int MASK_LAYER = 1 << 25;

    private final Context mContext;
    private final Handler mHandler;
    private final WindowManager mWindowManager;
    private final boolean mUseSurfaceControl;
    private final int mMaskWidth;
    private final int mMaskHeight;

    /** SurfaceControl 路径的图层。 */
    private SurfaceControl mSc;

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
        // solid color layer 需要 Transaction.setColor（API 29+）。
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
        if (mSc != null || mView != null || mContext == null) {
            return;
        }
        if (mUseSurfaceControl) {
            try {
                SurfaceControl sc = new SurfaceControl.Builder()
                        .setName(TAG)
                        .setBufferSize(mMaskWidth, mMaskHeight)
                        .build();
                // Transaction.setColor 是 hide API（编译 SDK 不可见），反射调用。
                SurfaceControl.Transaction tr = new SurfaceControl.Transaction();
                XposedHelpers.callMethod(tr, "setLayer", sc, MASK_LAYER);
                XposedHelpers.callMethod(tr, "setColor", sc,
                        new float[]{0f, 0f, 0f});
                tr.setAlpha(sc, mAlpha);
                tr.apply();
                mSc = sc;
                return;
            } catch (Throwable t) {
                Log.w(TAG, "surface control mask rejected, fallback to window", t);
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
                return;
            } catch (Throwable t) {
                Log.w(TAG, "overlay type " + type + " rejected", t);
            }
        }
        Log.w(TAG, "cannot attach fade mask, falling back to instant switch");
    }

    private void setMaskAlpha(float alpha) {
        if (mSc != null) {
            try {
                new SurfaceControl.Transaction()
                        .setAlpha(mSc, alpha)
                        .apply();
            } catch (Throwable t) {
                Log.w(TAG, "sc alpha failed", t);
            }
        } else if (mView != null) {
            mView.setAlpha(alpha);
        }
    }

    private void removeMask() {
        if (mSc != null) {
            try {
                // Transaction.remove 是 hide API，反射调用。
                SurfaceControl.Transaction tr = new SurfaceControl.Transaction();
                XposedHelpers.callMethod(tr, "remove", mSc);
                tr.apply();
            } catch (Throwable t) {
                Log.w(TAG, "remove sc failed", t);
            }
            mSc = null;
        }
        if (mView != null && mWindowManager != null) {
            try {
                mWindowManager.removeView(mView);
            } catch (Throwable t) {
                Log.w(TAG, "remove overlay failed", t);
            }
        }
        mView = null;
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
        if (mSc == null && mView == null) {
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
                    if (mSc == null && mView == null) {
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

    /** 取消动画并移除遮罩，不触发完成回调。用于主开关关闭或开屏淡出完成后的复位。 */
    public void cancel() {
        cancelPending();
        removeMask();
        mAlpha = 0f;
    }
}
