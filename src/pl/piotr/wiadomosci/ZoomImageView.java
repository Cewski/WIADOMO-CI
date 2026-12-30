package pl.piotr.wiadomosci;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.widget.ImageView;

/**
 * Zdjęcie na pełny ekran z przybliżaniem: uszczypnięcie (pinch),
 * podwójne dotknięcie (przybliż/oddali w punkcie dotyku),
 * przeciąganie przybliżonego zdjęcia oraz przeciągnięcie w dół
 * (przy pełnym oddaleniu) zamykające podgląd.
 * Czysty framework Androida, bez bibliotek.
 */
public class ZoomImageView extends ImageView {

    public interface OnSwipeDown {
        void onSwipeDown();
    }

    private final Matrix matrix = new Matrix();
    private float fitScale = 1f;
    private float scale = 1f;
    private float transX = 0f;
    private float transY = 0f;
    private int bitmapW = 0;
    private int bitmapH = 0;
    private boolean fitted = false;

    private final ScaleGestureDetector scaleDetector;
    private final GestureDetector gestureDetector;
    private float lastX, lastY, downY;
    private boolean dragging = false;
    private OnSwipeDown swipeDownListener;

    public ZoomImageView(Context context) {
        super(context);
        setScaleType(ScaleType.MATRIX);
        setContentDescription("Zdjęcie MMS. Uszczypnij, aby przybliżyć, "
                + "dotknij dwukrotnie, aby przybliżyć lub oddalić, "
                + "przeciągnij w dół, aby zamknąć.");
        scaleDetector = new ScaleGestureDetector(context,
                new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                    @Override
                    public boolean onScale(ScaleGestureDetector detector) {
                        zoomBy(detector.getScaleFactor(),
                                detector.getFocusX(), detector.getFocusY());
                        return true;
                    }
                });
        gestureDetector = new GestureDetector(context,
                new GestureDetector.SimpleOnGestureListener() {
                    @Override
                    public boolean onDoubleTap(MotionEvent e) {
                        if (scale > fitScale * 1.05f) {
                            fitToScreen();
                        } else {
                            zoomBy(2.5f, e.getX(), e.getY());
                        }
                        return true;
                    }
                });
    }

    public void setOnSwipeDown(OnSwipeDown listener) {
        swipeDownListener = listener;
    }

    @Override
    public void setImageDrawable(android.graphics.drawable.Drawable drawable) {
        super.setImageDrawable(drawable);
        if (drawable != null && drawable.getIntrinsicWidth() > 0
                && drawable.getIntrinsicHeight() > 0) {
            bitmapW = drawable.getIntrinsicWidth();
            bitmapH = drawable.getIntrinsicHeight();
            fitted = false;
            if (getWidth() > 0 && getHeight() > 0) fitToScreen();
        }
        if (isAttachedToWindow()) AnimatedImages.startIfAnimated(drawable);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        AnimatedImages.startIfAnimated(getDrawable());
    }

    @Override
    protected void onDetachedFromWindow() {
        AnimatedImages.stopIfAnimated(getDrawable());
        super.onDetachedFromWindow();
    }

    @Override
    public void setImageBitmap(Bitmap bmp) {
        super.setImageBitmap(bmp);
        if (bmp != null) {
            bitmapW = bmp.getWidth();
            bitmapH = bmp.getHeight();
            fitted = false;
            if (getWidth() > 0 && getHeight() > 0) fitToScreen();
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w > 0 && h > 0 && bitmapW > 0 && !fitted) fitToScreen();
    }

    /** Całe zdjęcie widoczne, wyśrodkowane. */
    public void fitToScreen() {
        if (bitmapW <= 0 || bitmapH <= 0 || getWidth() <= 0) return;
        fitScale = Math.min((float) getWidth() / bitmapW,
                (float) getHeight() / bitmapH);
        scale = fitScale;
        transX = (getWidth() - bitmapW * scale) / 2f;
        transY = (getHeight() - bitmapH * scale) / 2f;
        fitted = true;
        applyMatrix();
    }

    private void zoomBy(float factor, float focusX, float focusY) {
        if (bitmapW <= 0) return;
        float maxScale = fitScale * 6f;
        float newScale = Math.max(fitScale, Math.min(scale * factor, maxScale));
        if (newScale == scale) return;
        // Punkt pod palcami zostaje w miejscu.
        float ratio = newScale / scale;
        transX = focusX - (focusX - transX) * ratio;
        transY = focusY - (focusY - transY) * ratio;
        scale = newScale;
        clampTranslation();
        applyMatrix();
    }

    private void clampTranslation() {
        float scaledW = bitmapW * scale;
        float scaledH = bitmapH * scale;
        if (scaledW <= getWidth()) {
            transX = (getWidth() - scaledW) / 2f;
        } else {
            transX = Math.max(getWidth() - scaledW, Math.min(0, transX));
        }
        if (scaledH <= getHeight()) {
            transY = (getHeight() - scaledH) / 2f;
        } else {
            transY = Math.max(getHeight() - scaledH, Math.min(0, transY));
        }
    }

    private void applyMatrix() {
        matrix.reset();
        matrix.postScale(scale, scale);
        matrix.postTranslate(transX, transY);
        setImageMatrix(matrix);
        invalidate();
    }

    public boolean isZoomed() {
        return scale > fitScale * 1.05f;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        scaleDetector.onTouchEvent(event);
        gestureDetector.onTouchEvent(event);
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                lastX = event.getX();
                lastY = event.getY();
                downY = event.getY();
                dragging = true;
                getParent().requestDisallowInterceptTouchEvent(true);
                break;
            case MotionEvent.ACTION_MOVE:
                if (dragging && event.getPointerCount() == 1
                        && !scaleDetector.isInProgress()) {
                    float dx = event.getX() - lastX;
                    float dy = event.getY() - lastY;
                    if (isZoomed()) {
                        transX += dx;
                        transY += dy;
                        clampTranslation();
                        applyMatrix();
                    }
                    lastX = event.getX();
                    lastY = event.getY();
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                // Przeciągnięcie w dół przy oddalonym zdjęciu zamyka podgląd.
                if (!isZoomed() && event.getActionMasked() == MotionEvent.ACTION_UP
                        && event.getY() - downY > Util.dp(getContext(), 110)
                        && swipeDownListener != null) {
                    swipeDownListener.onSwipeDown();
                }
                dragging = false;
                break;
            default:
                break;
        }
        return true;
    }
}
