package com.termux.app.baby;

import android.os.SystemClock;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;

/**
 * Small helpers shared by the Baby bottom sheets: keep the action row in
 * reach on short screens, and ignore a second tap that lands while the
 * first one is still being handled.
 */
final class BabySheetSupport {

    /** A second tap on the same button inside this window is ignored. */
    static final long CLICK_GUARD_MS = 700L;

    private BabySheetSupport() {
    }

    /**
     * Opens the sheet fully (and never to a half-height peek), so on a short
     * or landscape screen the bottom buttons are not parked below the fold.
     * The sheet's own content scrolls when it is taller than the screen.
     */
    static void expand(@NonNull BottomSheetDialog dialog) {
        try {
            BottomSheetBehavior<FrameLayout> behavior = dialog.getBehavior();
            behavior.setSkipCollapsed(true);
            behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
        } catch (RuntimeException ignored) {
            // The sheet is still usable at its default height.
        }
    }

    /** Per-button re-entrancy guard for Run / Install / Save / Stop taps. */
    static final class ClickGuard {
        private long lastAcceptedAt;
        private boolean everAccepted;

        /** True for the first tap; false for repeats inside {@link #CLICK_GUARD_MS}. */
        boolean tryAcquire() {
            long now = SystemClock.elapsedRealtime();
            if (everAccepted && now - lastAcceptedAt < CLICK_GUARD_MS) return false;
            everAccepted = true;
            lastAcceptedAt = now;
            return true;
        }
    }
}
