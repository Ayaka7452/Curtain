package com.ayaka7452.curtain;

import android.content.Context;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;
import android.view.WindowManager;

/**
 * 系统层黑色遮罩，用逐帧 alpha 实现快速渐变。
 *
 * 息屏时先渐变到全黑再关显示电源，遮罩保留；开屏时点亮显示后直接在
 * 已有遮罩上淡出、结束才移除窗口——保留是关键：新窗口从 addView 到
 * SurfaceFlinger 首次合成有延迟，点亮显示不能等它，已有窗口没有这个
 * 延迟，因此开屏不会先闪出原画面再变黑。
 *
 * 注意：窗口像素格式必须是 TRANSLUCENT，否则 View.setAlpha 在不透明窗口上
 * 合成不出「半透明黑」，渐变会退化成一瞬间全黑。
 * 若系统不允许挂载遮罩（或拿不到系统 Context），fadeTo 会立刻回调，
 * 由调用方退化为瞬间切换，功能不丢。
 */
public final class FadeOverlay {

    private static final String TAG = "Curtain";
    private static final int FRAME_MS = 16;

    private final Context mContext;
    private final Handler mHandler;
    private final WindowManager mWindowManager;

    private View mView;
    private float mAlpha = 0f;
    private Runnable mPending;

    public FadeOverlay(Context context, Handler handler) {
        mContext = context;
        mHandler = handler;
        mWindowManager = context == null
                ? null
                : (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
    }

    public boolean hasContext() {
        return mContext != null && mWindowManager != null;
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

    private void ensureView() {
        if (mView != null || mContext == null || mWindowManager == null) {
            return;
        }
        int[] types = {
                WindowManager.LayoutParams.TYPE_SYSTEM_OVERLAY,
                WindowManager.LayoutParams.TYPE_SYSTEM_ERROR,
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
        Log.w(TAG, "cannot attach fade overlay, falling back to instant switch");
    }

    /** 立刻铺满黑（开屏路径：遮罩已在屏上时无窗口添加延迟）。 */
    public void setFull() {
        cancelPending();
        mAlpha = 1f;
        ensureView();
        if (mView != null) {
            mView.setAlpha(mAlpha);
        }
    }

    /** 渐变到目标透明度，结束后回调。使用 ease-out 曲线，收尾更柔和。 */
    public void fadeTo(final float target, final int durationMs, final Runnable onEnd) {
        ensureView();
        cancelPending();
        if (mView == null) {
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
                    if (mView == null) {
                        done = true;
                    } else {
                        float t = Math.min(1f,
                                (SystemClock.uptimeMillis() - start) / (float) duration);
                        float eased = 1f - (1f - t) * (1f - t);
                        mAlpha = from + (target - from) * eased;
                        mView.setAlpha(mAlpha);
                        if (t < 1f) {
                            mHandler.postDelayed(this, FRAME_MS);
                            done = false;
                        } else {
                            mAlpha = target;
                            mView.setAlpha(mAlpha);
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
        removeView();
        mAlpha = 0f;
    }

    private void removeView() {
        if (mView != null && mWindowManager != null) {
            try {
                mWindowManager.removeView(mView);
            } catch (Throwable t) {
                Log.w(TAG, "remove overlay failed", t);
            }
        }
        mView = null;
    }
}
