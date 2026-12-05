package com.newtube.mobile.ui.playback;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Shader;
import android.util.AttributeSet;

import androidx.appcompat.widget.AppCompatTextView;

/** Fades the clipped text itself, exposing the card's existing gradient. */
public final class WatchDescriptionBody extends AppCompatTextView {
    private final Paint mFade = new Paint();
    private boolean mFadePreview;

    public WatchDescriptionBody(Context context, AttributeSet attrs) {
        super(context, attrs);
        mFade.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
    }

    void setFadePreview(boolean enabled) {
        if (mFadePreview == enabled) return;
        mFadePreview = enabled;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (!mFadePreview || getLayout() == null || getLayout().getLineCount() == 0) {
            super.onDraw(canvas);
            return;
        }
        int last = Math.min(getLayout().getLineCount(), getMaxLines()) - 1;
        int top = getTotalPaddingTop() + getLayout().getLineTop(last);
        int bottom = Math.min(getHeight(), getTotalPaddingTop() + getLayout().getLineBottom(last));
        if (bottom <= top) {
            super.onDraw(canvas);
            return;
        }
        int saved = canvas.saveLayer(0, 0, getWidth(), getHeight(), null);
        super.onDraw(canvas);
        mFade.setShader(new LinearGradient(0, top, 0, bottom, 0xff000000, 0, Shader.TileMode.CLAMP));
        canvas.drawRect(0, top, getWidth(), getHeight(), mFade);
        canvas.restoreToCount(saved);
    }
}
