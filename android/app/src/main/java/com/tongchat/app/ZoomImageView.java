package com.tongchat.app;

import android.content.Context;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;

import androidx.appcompat.widget.AppCompatImageView;

/** 支持双指缩放、拖动、双击放大的图片 View。 */
public class ZoomImageView extends AppCompatImageView {

    private final Matrix matrix = new Matrix();
    private final float[] values = new float[9];
    private final RectF drawRect = new RectF();
    private final ScaleGestureDetector scaleDetector;
    private final GestureDetector gestureDetector;
    private float baseScale = 1f;
    private float currentScale = 1f;

    public ZoomImageView(Context context) {
        this(context, null);
    }

    public ZoomImageView(Context context, AttributeSet attrs) {
        super(context, attrs);
        setScaleType(ScaleType.MATRIX);
        scaleDetector = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(ScaleGestureDetector detector) {
                float factor = detector.getScaleFactor();
                float target = Math.max(baseScale * 0.8f, Math.min(baseScale * 5f, currentScale * factor));
                float real = target / currentScale;
                matrix.postScale(real, real, detector.getFocusX(), detector.getFocusY());
                currentScale = target;
                setImageMatrix(matrix);
                return true;
            }
        });
        gestureDetector = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onScroll(MotionEvent e1, MotionEvent e2, float distanceX, float distanceY) {
                if (currentScale > baseScale * 1.02f) {
                    matrix.postTranslate(-distanceX, -distanceY);
                    setImageMatrix(matrix);
                    return true;
                }
                return false;
            }

            @Override
            public boolean onDoubleTap(MotionEvent e) {
                float target = currentScale > baseScale * 1.2f ? baseScale : baseScale * 2.5f;
                float real = target / currentScale;
                matrix.postScale(real, real, e.getX(), e.getY());
                currentScale = target;
                setImageMatrix(matrix);
                return true;
            }
        });
    }

    @Override
    public void setImageDrawable(Drawable drawable) {
        super.setImageDrawable(drawable);
        post(this::resetMatrix);
    }

    @Override
    public void setImageBitmap(android.graphics.Bitmap bm) {
        super.setImageBitmap(bm);
        post(this::resetMatrix);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        resetMatrix();
    }

    private void resetMatrix() {
        Drawable d = getDrawable();
        if (d == null || getWidth() == 0 || getHeight() == 0) return;
        float dw = d.getIntrinsicWidth();
        float dh = d.getIntrinsicHeight();
        if (dw <= 0 || dh <= 0) return;
        float scale = Math.min(getWidth() / dw, getHeight() / dh);
        matrix.reset();
        matrix.postScale(scale, scale);
        matrix.postTranslate((getWidth() - dw * scale) / 2f, (getHeight() - dh * scale) / 2f);
        baseScale = scale;
        currentScale = scale;
        setImageMatrix(matrix);
    }

    private void clamp() {
        Drawable d = getDrawable();
        if (d == null) return;
        matrix.getValues(values);
        float left = values[Matrix.MTRANS_X];
        float top = values[Matrix.MTRANS_Y];
        float width = d.getIntrinsicWidth() * values[Matrix.MSCALE_X];
        float height = d.getIntrinsicHeight() * values[Matrix.MSCALE_Y];
        float dx = 0, dy = 0;
        if (width <= getWidth()) dx = (getWidth() - width) / 2f - left;
        else if (left > 0) dx = -left;
        else if (left + width < getWidth()) dx = getWidth() - (left + width);
        if (height <= getHeight()) dy = (getHeight() - height) / 2f - top;
        else if (top > 0) dy = -top;
        else if (top + height < getHeight()) dy = getHeight() - (top + height);
        if (dx != 0 || dy != 0) {
            matrix.postTranslate(dx, dy);
            setImageMatrix(matrix);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        scaleDetector.onTouchEvent(event);
        gestureDetector.onTouchEvent(event);
        if (event.getAction() == MotionEvent.ACTION_UP
                || event.getAction() == MotionEvent.ACTION_CANCEL) {
            clamp();
        }
        return true;
    }
}
