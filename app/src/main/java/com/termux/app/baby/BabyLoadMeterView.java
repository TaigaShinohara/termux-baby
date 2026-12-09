package com.termux.app.baby;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;

import com.termux.R;

/**
 * Three ascending bars (like a signal indicator) showing how heavy a session
 * is: none lit = idle, one = light, two = moderate, three = heavy. The lit
 * bars take the level's colour (calm teal, amber, soft red), the rest stay
 * as a faint track, so the meaning survives without reading any text.
 */
public final class BabyLoadMeterView extends View {

    private static final int BARS = 3;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final int colorHigh;
    private final int colorMedium;
    private final int colorLow;
    private final int colorTrack;
    private BabySessionLoad.Level level = BabySessionLoad.Level.IDLE;

    public BabyLoadMeterView(Context context) {
        this(context, null);
    }

    public BabyLoadMeterView(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public BabyLoadMeterView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        colorHigh = ContextCompat.getColor(context, R.color.baby_error);
        colorMedium = ContextCompat.getColor(context, R.color.baby_warning);
        colorLow = ContextCompat.getColor(context, R.color.baby_success);
        colorTrack = ContextCompat.getColor(context, R.color.baby_border);
    }

    public void setLevel(@NonNull BabySessionLoad.Level newLevel) {
        if (newLevel == level) return;
        level = newLevel;
        invalidate();
    }

    /** How many bars are lit for a level (0 for idle, up to 3). */
    static int litBars(@NonNull BabySessionLoad.Level level) {
        return level.ordinal(); // IDLE=0, LOW=1, MEDIUM=2, HIGH=3
    }

    private int colorFor(@NonNull BabySessionLoad.Level level) {
        switch (level) {
            case HIGH:
                return colorHigh;
            case MEDIUM:
                return colorMedium;
            case LOW:
            default:
                return colorLow;
        }
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        float width = getWidth();
        float height = getHeight();
        if (width <= 0 || height <= 0) return;

        float gap = width * 0.14f;
        float barWidth = (width - gap * (BARS - 1)) / BARS;
        float radius = barWidth / 2f;
        int lit = litBars(level);
        int litColor = colorFor(level);

        for (int i = 0; i < BARS; i++) {
            // Heights climb 45% -> 70% -> 100% of the view.
            float barHeight = height * (0.45f + 0.275f * i);
            float left = i * (barWidth + gap);
            rect.set(left, height - barHeight, left + barWidth, height);
            paint.setColor(i < lit ? litColor : colorTrack);
            canvas.drawRoundRect(rect, radius, radius, paint);
        }
    }
}
