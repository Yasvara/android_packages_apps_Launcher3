/*
 * Copyright (C) 2021 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.android.launcher3.taskbar;

import static com.android.launcher3.LauncherAnimUtils.SCALE_PROPERTY;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.annotation.Nullable;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.util.IntProperty;
import android.view.View;

import androidx.annotation.ColorInt;
import androidx.core.content.ContextCompat;

import com.android.launcher3.LauncherAnimUtils;
import com.android.launcher3.R;

import java.util.Objects;

/**
 * View to render a handle that changes color based on the background to ensure contrast. Used for
 * the taskbar when stashed as well as the bubble bar when stashed.
 */
public class StashedHandleView extends View {

    private static final long COLOR_CHANGE_DURATION = 120;

    private static final float[] GLOW_PAD_X_DP = { 6.0f, 3.6f, 1.6f };
    private static final float[] GLOW_PAD_Y_DP = { 4.2f, 2.4f, 1.1f };
    private static final float[] GLOW_ALPHA_MUL = { 0.12f, 0.24f, 0.42f };

    private static final IntProperty<StashedHandleView> YAS_COLOR_PROPERTY =
            new IntProperty<StashedHandleView>("yasColor") {
                @Override
                public void setValue(StashedHandleView view, int value) {
                    view.setYasColor(value);
                }

                @Override
                public Integer get(StashedHandleView view) {
                    return view.mYasColor;
                }
            };

    private final @ColorInt int mStashedHandleLightColor;
    private final @ColorInt int mStashedHandleDarkColor;
    private final Rect mSampledRegion = new Rect();
    private final int[] mTmpArr = new int[2];

    private @Nullable ObjectAnimator mColorChangeAnim;
    private Boolean mIsRegionDark;

    // Yasvara custom HW-accelerated pill rendering (enabled exclusively by
    // StashedHandleViewController so BubbleStashedHandleViewController keeps stock rendering).
    private boolean mYasCustomDrawEnabled = false;
    private @ColorInt int mYasColor;
    private String mYasStyle = "stock";
    private float mYasPillLengthPx = 0f;
    private float mYasPillThicknessPx = 0f;
    private float mYasBottomOffsetPx = -1f;
    private float mYasCornerRadiusPx = -1f;
    private float mYasOpacity = 1f;
    private int mYasStashedTaskbarHeight = 0;

    private final Paint mYasFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mYasStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF mYasRectF = new RectF();
    private @Nullable LinearGradient mHairlineShader;
    private float mLastHairlineLeft = Float.NaN;
    private float mLastHairlineRight = Float.NaN;
    private int mLastHairlineRgb = 0;
    private int mLastHairlineAlpha = -1;

    public StashedHandleView(Context context) {
        this(context, null);
    }

    public StashedHandleView(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public StashedHandleView(Context context, AttributeSet attrs, int defStyleAttr) {
        this(context, attrs, defStyleAttr, 0);
    }

    public StashedHandleView(Context context, AttributeSet attrs, int defStyleAttr,
            int defStyleRes) {
        super(context, attrs, defStyleAttr, defStyleRes);

        mStashedHandleLightColor = ContextCompat.getColor(context,
                R.color.taskbar_stashed_handle_light_color);
        mStashedHandleDarkColor = ContextCompat.getColor(context,
                R.color.taskbar_stashed_handle_dark_color);
        mYasColor = mStashedHandleDarkColor;
        mYasStrokePaint.setStyle(Paint.Style.STROKE);
    }

    /**
     * Enables or disables custom Canvas drawing for the taskbar stashed pill.
     * Only invoked by {@link StashedHandleViewController} so the bubble bar handle is unaffected.
     */
    public void setYasCustomDrawEnabled(boolean enabled) {
        if (mYasCustomDrawEnabled == enabled) {
            return;
        }
        mYasCustomDrawEnabled = enabled;
        if (enabled) {
            if (mIsRegionDark != null) {
                mYasColor = mIsRegionDark ? mStashedHandleLightColor : mStashedHandleDarkColor;
            }
            setClipToOutline(false);
            setBackground(null);
        } else {
            setClipToOutline(true);
            setBackgroundColor(mYasColor);
        }
        invalidate();
    }

    /**
     * Updates the custom pill style, continuous geometry, and opacity without touching View alpha
     * (so {@link com.android.launcher3.util.MultiValueAlpha} never overwrites pill opacity).
     */
    public void setYasPillConfig(String style, float pillLengthPx, float pillThicknessPx,
            float bottomOffsetPx, float cornerRadiusPx, float opacity, int stashedTaskbarHeight) {
        final String safeStyle = style != null ? style : "stock";
        final float clampedOpacity = Math.max(0f, Math.min(1f, opacity));
        if (Objects.equals(mYasStyle, safeStyle)
                && mYasPillLengthPx == pillLengthPx
                && mYasPillThicknessPx == pillThicknessPx
                && mYasBottomOffsetPx == bottomOffsetPx
                && mYasCornerRadiusPx == cornerRadiusPx
                && mYasOpacity == clampedOpacity
                && mYasStashedTaskbarHeight == stashedTaskbarHeight) {
            return;
        }
        mYasStyle = safeStyle;
        mYasPillLengthPx = pillLengthPx;
        mYasPillThicknessPx = pillThicknessPx;
        mYasBottomOffsetPx = bottomOffsetPx;
        mYasCornerRadiusPx = cornerRadiusPx;
        mYasOpacity = clampedOpacity;
        mYasStashedTaskbarHeight = stashedTaskbarHeight;
        invalidate();
    }

    private void setYasColor(@ColorInt int color) {
        if (mYasColor != color) {
            mYasColor = color;
            invalidate();
        }
    }

    private static int clampAlpha(int alpha) {
        return Math.max(0, Math.min(255, alpha));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (!mYasCustomDrawEnabled) {
            super.onDraw(canvas);
            return;
        }
        final int viewW = getWidth();
        final int viewH = getHeight();
        if (viewW <= 0 || viewH <= 0) {
            return;
        }

        final float density = getResources().getDisplayMetrics().density;
        final float w = mYasPillLengthPx > 0f ? mYasPillLengthPx : (108f * density);
        final float h = mYasPillThicknessPx > 0f ? mYasPillThicknessPx : (4f * density);
        final float cx = viewW * 0.5f;
        final float left = cx - w * 0.5f;
        final float right = cx + w * 0.5f;
        final float top;
        final float bottom;
        if (mYasBottomOffsetPx >= 0f) {
            bottom = viewH - mYasBottomOffsetPx;
            top = bottom - h;
        } else {
            final float cyDefault = viewH - mYasStashedTaskbarHeight * 0.5f;
            top = cyDefault - h * 0.5f;
            bottom = cyDefault + h * 0.5f;
        }
        final float cy = (top + bottom) * 0.5f;
        final float r = mYasCornerRadiusPx >= 0f
                ? Math.min(mYasCornerRadiusPx, h * 0.5f)
                : (h * 0.5f);

        final int rgb = mYasColor & 0x00FFFFFF;
        final int baseAlpha = clampAlpha(Math.round(Color.alpha(mYasColor) * mYasOpacity));
        if (baseAlpha <= 0) {
            return;
        }

        switch (mYasStyle) {
            case "capsule": {
                mYasFillPaint.setShader(null);
                mYasFillPaint.setColor((clampAlpha(Math.round(baseAlpha * 0.28f)) << 24) | rgb);
                mYasRectF.set(left, top, right, bottom);
                canvas.drawRoundRect(mYasRectF, r, r, mYasFillPaint);

                final float strokeW = 1.1f * density;
                final float halfStroke = strokeW * 0.5f;
                mYasStrokePaint.setStrokeWidth(strokeW);
                mYasStrokePaint.setStrokeCap(Paint.Cap.BUTT);
                mYasStrokePaint.setColor((clampAlpha(Math.round(baseAlpha * 0.92f)) << 24) | rgb);
                mYasRectF.set(
                        left + halfStroke, top + halfStroke,
                        right - halfStroke, bottom - halfStroke);
                final float innerR = Math.max(0f, r - halfStroke);
                canvas.drawRoundRect(mYasRectF, innerR, innerR, mYasStrokePaint);

                final float hlInset = Math.max(r, strokeW * 1.5f);
                final float hlLeft = left + hlInset;
                final float hlRight = right - hlInset;
                if (hlRight > hlLeft) {
                    final float hlY = top + strokeW + 0.35f * density;
                    mYasStrokePaint.setStrokeWidth(0.75f * density);
                    mYasStrokePaint.setStrokeCap(Paint.Cap.ROUND);
                    mYasStrokePaint.setColor(
                            (clampAlpha(Math.round(baseAlpha * 0.45f)) << 24) | 0x00FFFFFF);
                    canvas.drawLine(hlLeft, hlY, hlRight, hlY, mYasStrokePaint);
                }
                break;
            }
            case "split": {
                mYasFillPaint.setShader(null);
                mYasFillPaint.setColor((baseAlpha << 24) | rgb);
                final float gap = Math.max(8f * density, w * 0.14f);
                final float segW = (w - gap) * 0.5f;
                if (segW > 1f) {
                    final float segR = Math.min(r, segW * 0.5f);
                    mYasRectF.set(left, top, left + segW, bottom);
                    canvas.drawRoundRect(mYasRectF, segR, segR, mYasFillPaint);
                    mYasRectF.set(right - segW, top, right, bottom);
                    canvas.drawRoundRect(mYasRectF, segR, segR, mYasFillPaint);
                } else {
                    mYasRectF.set(left, top, right, bottom);
                    canvas.drawRoundRect(mYasRectF, r, r, mYasFillPaint);
                }
                break;
            }
            case "dot": {
                mYasFillPaint.setShader(null);
                mYasFillPaint.setColor((baseAlpha << 24) | rgb);
                final float clampedDotW = Math.max(h * 1.6f, Math.min(h * 4.5f, w * 0.22f));
                final float dotW = Math.min(w, clampedDotW);
                final float dotR = Math.min(r, dotW * 0.5f);
                mYasRectF.set(cx - dotW * 0.5f, top, cx + dotW * 0.5f, bottom);
                canvas.drawRoundRect(mYasRectF, dotR, dotR, mYasFillPaint);

                final float microR = Math.max(1.25f * density, h * 0.34f);
                final float flankGap = Math.max(5f * density, h * 1.25f);
                final float flankOffset = dotW * 0.5f + flankGap + microR;
                mYasFillPaint.setColor((clampAlpha(Math.round(baseAlpha * 0.45f)) << 24) | rgb);
                canvas.drawCircle(cx - flankOffset, cy, microR, mYasFillPaint);
                canvas.drawCircle(cx + flankOffset, cy, microR, mYasFillPaint);
                break;
            }
            case "glow": {
                mYasFillPaint.setShader(null);
                for (int i = 0; i < GLOW_ALPHA_MUL.length; i++) {
                    final float gx = GLOW_PAD_X_DP[i] * density;
                    final float gy = GLOW_PAD_Y_DP[i] * density;
                    final float gr = r + gy;
                    mYasFillPaint.setColor(
                            (clampAlpha(Math.round(baseAlpha * GLOW_ALPHA_MUL[i])) << 24) | rgb);
                    mYasRectF.set(left - gx, top - gy, right + gx, bottom + gy);
                    canvas.drawRoundRect(mYasRectF, gr, gr, mYasFillPaint);
                }
                mYasFillPaint.setColor((baseAlpha << 24) | rgb);
                mYasRectF.set(left, top, right, bottom);
                canvas.drawRoundRect(mYasRectF, r, r, mYasFillPaint);
                break;
            }
            case "hairline": {
                final float lineH = Math.min(h, 2.2f * density);
                final float lineTop = cy - lineH * 0.5f;
                final float lineBottom = cy + lineH * 0.5f;
                final float lineR = Math.min(r, lineH * 0.5f);
                if (mHairlineShader == null
                        || mLastHairlineLeft != left
                        || mLastHairlineRight != right
                        || mLastHairlineRgb != rgb
                        || mLastHairlineAlpha != baseAlpha) {
                    final int fullColor = (baseAlpha << 24) | rgb;
                    mHairlineShader = new LinearGradient(
                            left, cy, right, cy,
                            new int[] { rgb, fullColor, fullColor, rgb },
                            new float[] { 0f, 0.12f, 0.88f, 1f },
                            Shader.TileMode.CLAMP);
                    mLastHairlineLeft = left;
                    mLastHairlineRight = right;
                    mLastHairlineRgb = rgb;
                    mLastHairlineAlpha = baseAlpha;
                }
                mYasFillPaint.setColor(Color.WHITE);
                mYasFillPaint.setShader(mHairlineShader);
                mYasRectF.set(left, lineTop, right, lineBottom);
                canvas.drawRoundRect(mYasRectF, lineR, lineR, mYasFillPaint);
                mYasFillPaint.setShader(null);
                break;
            }
            case "stock":
            default: {
                mYasFillPaint.setShader(null);
                mYasFillPaint.setColor((baseAlpha << 24) | rgb);
                mYasRectF.set(left, top, right, bottom);
                canvas.drawRoundRect(mYasRectF, r, r, mYasFillPaint);
                break;
            }
        }
    }

    /**
     * Updates mSampledRegion to be the location of the stashedHandleBounds relative to the screen.
     * @see #getSampledRegion()
     */
    public void updateSampledRegion(Rect stashedHandleBounds) {
        getLocationOnScreen(mTmpArr);
        // Translations are temporary due to animations, remove them for the purpose of determining
        // the final region we want sampled.
        mTmpArr[0] -= Math.round(getTranslationX());
        mTmpArr[1] -= Math.round(getTranslationY());
        mSampledRegion.set(stashedHandleBounds);
        mSampledRegion.offset(mTmpArr[0], mTmpArr[1]);
    }

    public Rect getSampledRegion() {
        return mSampledRegion;
    }

    /**
     * Updates the handle color.
     * @param isRegionDark Whether the background behind the handle is dark, and thus the handle
     *                     should be light (and vice versa).
     * @param animate Whether to animate the change, or apply it immediately.
     */
    public void updateHandleColor(boolean isRegionDark, boolean animate) {
        if (mIsRegionDark != null && mIsRegionDark == isRegionDark) {
            return;
        }
        int newColor = isRegionDark ? mStashedHandleLightColor : mStashedHandleDarkColor;
        mIsRegionDark = isRegionDark;
        if (mColorChangeAnim != null) {
            mColorChangeAnim.cancel();
        }
        if (mYasCustomDrawEnabled) {
            if (animate) {
                mColorChangeAnim = ObjectAnimator.ofArgb(this, YAS_COLOR_PROPERTY, newColor);
                mColorChangeAnim.addListener(new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(Animator animation) {
                        mColorChangeAnim = null;
                    }
                });
                mColorChangeAnim.setDuration(COLOR_CHANGE_DURATION);
                mColorChangeAnim.start();
            } else {
                setYasColor(newColor);
            }
            return;
        }
        if (animate) {
            mColorChangeAnim = ObjectAnimator.ofArgb(this,
                    LauncherAnimUtils.VIEW_BACKGROUND_COLOR, newColor);
            mColorChangeAnim.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    mColorChangeAnim = null;
                }
            });
            mColorChangeAnim.setDuration(COLOR_CHANGE_DURATION);
            mColorChangeAnim.start();
        } else {
            mYasColor = newColor;
            setBackgroundColor(newColor);
        }
    }

    /**
     * Updates the handle scale.
     *
     * @param scale target scale to animate towards (starting from current scale)
     * @param durationMs milliseconds for the animation to take
     */
    public void animateScale(float scale, long durationMs) {
        ObjectAnimator scaleAnim = ObjectAnimator.ofPropertyValuesHolder(this,
                PropertyValuesHolder.ofFloat(SCALE_PROPERTY, scale));
        scaleAnim.setDuration(durationMs).setAutoCancel(true);
        scaleAnim.start();
    }
}
