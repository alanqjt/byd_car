package com.qjt.dualviewnav;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/**
 * Draws the official iPhone Duo style dual rounded-card frame (rounded outer and inner corners
 * separated by a sleek dark center seam) directly above both MapSurfaceViews and below the
 * native NaviFragment UI overlay. Using an EVEN_ODD Path mask works reliably across Android 10-14
 * without SurfaceView Outline clipping glitches.
 */
final class DualCardMaskView extends View {
    private final Paint bezelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path maskPath = new Path();
    private final RectF leftRect = new RectF();
    private final RectF rightRect = new RectF();

    private int leftWidth;
    private int rightLeft;
    private int rightWidth;
    private float cornerRadiusPx;
    private float outerPadPx;
    private boolean nightTheme;
    private boolean hasBounds;

    DualCardMaskView(Context context) {
        super(context);
        setWillNotDraw(false);
        setClickable(false);
        setFocusable(false);

        bezelPaint.setStyle(Paint.Style.FILL);
        strokePaint.setStyle(Paint.Style.STROKE);
        float density = context.getResources().getDisplayMetrics().density;
        strokePaint.setStrokeWidth(Math.max(1f, density));
        cornerRadiusPx = Math.round(16f * density);
        outerPadPx = Math.round(4f * density);
        applyTheme(false);
    }

    void updateGeometry(int leftWidth, int rightLeft, int rightWidth) {
        if (this.leftWidth == leftWidth
                && this.rightLeft == rightLeft
                && this.rightWidth == rightWidth
                && hasBounds) {
            return;
        }
        this.leftWidth = leftWidth;
        this.rightLeft = rightLeft;
        this.rightWidth = rightWidth;
        this.hasBounds = (leftWidth > 0 && rightWidth > 0);
        rebuildPath(getWidth(), getHeight());
        invalidate();
    }

    void applyTheme(boolean isNight) {
        this.nightTheme = isNight;
        bezelPaint.setColor(isNight ? Color.parseColor("#FF000000") : Color.parseColor("#FFE5EAF0"));
        strokePaint.setColor(isNight ? Color.parseColor("#2EFFFFFF") : Color.parseColor("#260F172A"));
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        rebuildPath(w, h);
    }

    private void rebuildPath(int w, int h) {
        maskPath.reset();
        if (!hasBounds || w <= 0 || h <= 0) {
            return;
        }
        float pad = outerPadPx;
        float top = pad;
        float bottom = Math.max(top + 1f, h - pad);

        float lLeft = pad;
        float lRight = Math.max(lLeft + 1f, leftWidth);
        float rLeft = Math.min(w - pad - 1f, rightLeft);
        float rRight = Math.max(rLeft + 1f, Math.min(w - pad, rightLeft + rightWidth));

        leftRect.set(lLeft, top, lRight, bottom);
        rightRect.set(rLeft, top, rRight, bottom);

        maskPath.setFillType(Path.FillType.EVEN_ODD);
        maskPath.addRect(0f, 0f, w, h, Path.Direction.CW);
        maskPath.addRoundRect(leftRect, cornerRadiusPx, cornerRadiusPx, Path.Direction.CW);
        maskPath.addRoundRect(rightRect, cornerRadiusPx, cornerRadiusPx, Path.Direction.CW);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (!hasBounds || maskPath.isEmpty()) {
            return;
        }
        canvas.drawPath(maskPath, bezelPaint);
        canvas.drawRoundRect(leftRect, cornerRadiusPx, cornerRadiusPx, strokePaint);
        canvas.drawRoundRect(rightRect, cornerRadiusPx, cornerRadiusPx, strokePaint);
    }
}
