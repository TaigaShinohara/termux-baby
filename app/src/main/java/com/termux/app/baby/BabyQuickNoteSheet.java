package com.termux.app.baby;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextWatcher;
import android.os.Build;
import android.view.HapticFeedbackConstants;
import android.annotation.SuppressLint;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.termux.R;
import com.termux.shared.termux.TermuxConstants;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;

/**
 * Zero-friction Quick Note BottomSheetDialog that saves plain-text memos into ~/notes/
 * with one tap and lists recent notes for easy reading.
 */
public final class BabyQuickNoteSheet extends BottomSheetDialog {

    public interface OnNoteSavedListener {
        void onNoteSaved();
    }

    private static final int MAX_RECENT_NOTES = 10;
    /** A single note cannot grow without bound (memory, file size, viewer). */
    static final int MAX_NOTE_CHARS = 200_000;
    /** Longest first-line preview read from a note file. */
    private static final int MAX_PREVIEW_CHARS = 200;
    private static final String DRAFT_PREFS = "baby_quick_note_draft";
    private static final String KEY_DRAFT = "draft";
    private static final long DRAFT_SAVE_DELAY_MS = 400L;
    /** Viewer cap: a giant note file must not be loaded whole into a dialog. */
    private static final int MAX_VIEWER_CHARS = 100_000;

    /** File IO runs here, never on the UI thread; shut down on dismiss. */
    private final java.util.concurrent.ExecutorService ioExecutor =
        java.util.concurrent.Executors.newSingleThreadExecutor();
    private final android.os.Handler mainHandler =
        new android.os.Handler(android.os.Looper.getMainLooper());
    /** Set on dismiss so late IO completions stop touching the UI. */
    private volatile boolean dismissed;
    /** True while a save is in flight; a second tap cannot start another. */
    private boolean saving;
    private final BabySheetSupport.ClickGuard saveGuard = new BabySheetSupport.ClickGuard();
    private final BabySheetSupport.ClickGuard viewerGuard = new BabySheetSupport.ClickGuard();
    private final SharedPreferences draftPrefs;
    private final Context appContext;
    /** The "discard?" question and the note viewer, tied to this sheet's life. */
    @Nullable
    private AlertDialog discardDialog;
    @Nullable
    private AlertDialog viewerDialog;
    private boolean viewerLoading;
    private final Runnable saveDraftRunnable = this::persistDraft;

    private final EditText noteInput;
    private final MaterialButton saveButton;
    private final TextView feedbackText;
    private final LinearLayout recentContainer;
    private final TextView emptyListText;
    @Nullable
    private final OnNoteSavedListener onNoteSavedListener;

    public BabyQuickNoteSheet(
        @NonNull Context context,
        @Nullable OnNoteSavedListener onNoteSavedListener
    ) {
        super(context, R.style.ThemeOverlay_TermuxBaby_BottomSheetDialog);
        this.onNoteSavedListener = onNoteSavedListener;
        this.appContext = context.getApplicationContext() != null
            ? context.getApplicationContext() : context;
        this.draftPrefs = appContext.getSharedPreferences(DRAFT_PREFS, Context.MODE_PRIVATE);

        View root = LayoutInflater.from(context).inflate(R.layout.sheet_baby_note, null);
        setContentView(root);

        ImageButton closeButton = root.findViewById(R.id.note_close_button);
        noteInput = root.findViewById(R.id.note_input);
        feedbackText = root.findViewById(R.id.note_feedback_text);
        saveButton = root.findViewById(R.id.note_save_button);
        recentContainer = root.findViewById(R.id.note_recent_container);
        emptyListText = root.findViewById(R.id.note_empty_text);

        installNoteTouchHandling();

        // The keyboard must not push Save off screen.
        if (getWindow() != null) {
            getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        noteInput.setFilters(new InputFilter[] {
            new InputFilter.LengthFilter(MAX_NOTE_CHARS) {
                @Override
                public CharSequence filter(CharSequence source, int start, int end,
                                           android.text.Spanned dest, int dstart, int dend) {
                    CharSequence kept = super.filter(source, start, end, dest, dstart, dend);
                    if (kept != null) {
                        noteInput.post(() -> showFeedback(
                            getContext().getString(R.string.baby_input_too_long, MAX_NOTE_CHARS),
                            R.color.baby_error));
                    }
                    return kept;
                }
            }
        });

        // Draft: whatever the user typed and did not save survives an accidental
        // close, a language change (Activity recreation) and process death.
        String draft = readDraft();
        if (!draft.isEmpty()) {
            noteInput.setText(draft);
            noteInput.setSelection(noteInput.getText().length());
            showFeedback(context.getString(R.string.baby_note_draft_restored), R.color.baby_text_secondary);
        }
        noteInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                mainHandler.removeCallbacks(saveDraftRunnable);
                mainHandler.postDelayed(saveDraftRunnable, DRAFT_SAVE_DELAY_MS);
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });

        closeButton.setOnClickListener(v -> cancel());
        saveButton.setOnClickListener(v -> saveCurrentNote());
        setOnDismissListener(d -> {
            // Whatever is in the box is kept as the draft before the sheet goes.
            mainHandler.removeCallbacks(saveDraftRunnable);
            persistDraft();
            dismissed = true;
            if (discardDialog != null && discardDialog.isShowing()) discardDialog.dismiss();
            if (viewerDialog != null && viewerDialog.isShowing()) viewerDialog.dismiss();
            ioExecutor.shutdown();
        });

        refreshRecentNotes();
    }

    /**
     * A drag that starts inside the note box belongs to the text (scrolling a
     * long note, moving the cursor), never to the sheet: otherwise a downward
     * drag hides the sheet and pops "Discard this note?" every time the user
     * tries to scroll back up. The sheet is still dragged by its handle and
     * header, and closed with Close / back.
     */
    @SuppressLint("ClickableViewAccessibility")
    private void installNoteTouchHandling() {
        noteInput.setNestedScrollingEnabled(true);
        noteInput.setOnTouchListener((v, event) -> {
            int action = event.getActionMasked();
            if (v.getParent() != null) {
                if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE) {
                    v.getParent().requestDisallowInterceptTouchEvent(true);
                } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    v.getParent().requestDisallowInterceptTouchEvent(false);
                }
            }
            // Let the EditText handle the touch itself (cursor, selection, scroll).
            return false;
        });
    }

    @Override
    protected void onStart() {
        super.onStart();
        BabySheetSupport.expand(this);
    }

    private boolean hasUnsavedText() {
        return noteInput.getText() != null && noteInput.getText().toString().trim().length() > 0;
    }

    @NonNull
    private String readDraft() {
        try {
            String draft = draftPrefs.getString(KEY_DRAFT, "");
            return draft != null ? draft : "";
        } catch (RuntimeException e) {
            return "";
        }
    }

    /** Writes (or clears) the draft. Never throws: a failed draft write must not break typing. */
    private void persistDraft() {
        try {
            String text = noteInput.getText() != null ? noteInput.getText().toString() : "";
            SharedPreferences.Editor editor = draftPrefs.edit();
            if (text.trim().isEmpty()) editor.remove(KEY_DRAFT);
            else editor.putString(KEY_DRAFT, text);
            editor.apply();
        } catch (RuntimeException ignored) {
            // Draft protection is best effort; the note itself is still in the box.
        }
    }

    private void clearDraft() {
        mainHandler.removeCallbacks(saveDraftRunnable);
        try {
            draftPrefs.edit().remove(KEY_DRAFT).apply();
        } catch (RuntimeException ignored) {
            // Nothing to do: an old draft is restored next time, never lost.
        }
    }

    /**
     * Back press, tap outside, swipe down and the close button all arrive here.
     * With unsaved text they ask before throwing it away (and the text is kept
     * as a draft either way).
     */
    @Override
    public void cancel() {
        if (!hasUnsavedText() || saving) {
            super.cancel();
            return;
        }
        // A swipe-down already moved the sheet off screen: bring it back.
        try {
            getBehavior().setState(com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED);
        } catch (RuntimeException ignored) {
            // Cosmetic only.
        }
        if (discardDialog != null && discardDialog.isShowing()) return;
        Context ctx = getContext();
        discardDialog = new AlertDialog.Builder(ctx)
            .setTitle(R.string.baby_note_discard_title)
            .setMessage(R.string.baby_note_discard_message)
            .setNegativeButton(R.string.baby_note_keep_editing, null)
            .setPositiveButton(R.string.baby_note_discard_confirm, (d, which) -> {
                noteInput.setText("");
                clearDraft();
                super.cancel();
            })
            .create();
        discardDialog.setOnDismissListener(d -> {
            if (discardDialog == d) discardDialog = null;
        });
        discardDialog.show();
    }

    /** Runs IO off the UI thread; a sheet that is already closed just stops. */
    private void submitIo(@NonNull Runnable task) {
        try {
            ioExecutor.execute(task);
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            // The sheet was dismissed; its IO thread is gone and nobody is waiting.
        }
    }

    /** Shows a line under the box and makes sure TalkBack says it, even when the text repeats. */
    private void showFeedback(@NonNull String text, int colorRes) {
        boolean same = feedbackText.getVisibility() == View.VISIBLE
            && text.contentEquals(feedbackText.getText());
        feedbackText.setVisibility(View.VISIBLE);
        feedbackText.setTextColor(ContextCompat.getColor(getContext(), colorRes));
        feedbackText.setText(text);
        if (same) feedbackText.announceForAccessibility(text);
    }

    private void saveCurrentNote() {
        if (saving || !saveGuard.tryAcquire()) return;
        String snapshot = noteInput.getText().toString();
        String content = snapshot.trim();
        if (content.isEmpty()) {
            showFeedback(getContext().getString(R.string.baby_note_empty_error), R.color.baby_error);
            return;
        }

        saving = true;
        saveButton.setEnabled(false);
        submitIo(() -> {
            try {
                String savedName = writeNote(content);
                mainHandler.post(() -> onSaved(snapshot, savedName));
            } catch (SecurityException e) {
                mainHandler.post(() -> showSaveError(R.string.baby_error_permission));
            } catch (IOException | RuntimeException e) {
                mainHandler.post(() -> showSaveError(
                    e instanceof NoDirectoryException
                        ? R.string.baby_error_permission : R.string.baby_error_generic));
            }
        });
    }

    private static final class NoDirectoryException extends IOException {
        NoDirectoryException() {
            super("notes directory unavailable");
        }
    }

    /** Writes one note file and returns its name. Runs on the IO thread. */
    @NonNull
    private String writeNote(@NonNull String content) throws IOException {
        File notesDir = resolveNotesDir();
        if (!notesDir.isDirectory() && !notesDir.mkdirs() && !notesDir.isDirectory()) {
            throw new NoDirectoryException();
        }

        // Millisecond resolution plus an existence loop: two notes saved in
        // the same second must never overwrite each other.
        String timestamp = new SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(new Date());
        String filename = "note_" + timestamp + ".txt";
        File noteFile = new File(notesDir, filename);
        int suffix = 2;
        File reserved = null;
        try {
            while (!noteFile.createNewFile()) {
                filename = "note_" + timestamp + "_" + suffix++ + ".txt";
                noteFile = new File(notesDir, filename);
            }
            reserved = noteFile;
            FileOutputStream out = new FileOutputStream(noteFile);
            try (OutputStreamWriter writer = new OutputStreamWriter(out, StandardCharsets.UTF_8)) {
                writer.write(content);
                writer.write('\n');
                writer.flush();
                // On disk before the draft is dropped: a crash right after
                // "Saved" must not lose the text.
                out.getFD().sync();
            }
        } catch (IOException | RuntimeException e) {
            if (reserved != null) reserved.delete();
            throw e;
        }
        return filename;
    }

    private void onSaved(@NonNull String snapshot, @NonNull String savedName) {
        saving = false;
        // The bookkeeping happens even if the sheet was closed while the file was
        // being written: the note IS saved, so the draft goes and Home refreshes.
        boolean unchanged = snapshot.contentEquals(noteInput.getText());
        if (unchanged) clearDraft();
        BabyPreferences.setFirstActionCompleted(appContext, true);
        if (onNoteSavedListener != null) {
            try {
                onNoteSavedListener.onNoteSaved();
            } catch (RuntimeException ignored) {
                // Home refresh is cosmetic; the note is already safe on disk.
            }
        }
        if (dismissed) return;
        saveButton.setEnabled(true);
        if (unchanged) noteInput.setText("");
        String message = getContext().getString(R.string.baby_note_saved, "~/notes/" + savedName);
        showFeedback(message, R.color.baby_success);
        performSuccessHaptic();
        refreshRecentNotes();
    }

    private void showSaveError(int messageResId) {
        saving = false;
        if (dismissed) return;
        saveButton.setEnabled(true);
        // The text stays in the box (and in the draft): nothing is lost on failure.
        String message = getContext().getString(messageResId);
        showFeedback(message, R.color.baby_error);
    }

    private void refreshRecentNotes() {
        if (dismissed) return;
        recentContainer.removeAllViews();
        submitIo(() -> {
            File notesDir = resolveNotesDir();
            File[] files = notesDir.exists()
                ? notesDir.listFiles((dir, name) -> name.endsWith(".txt")) : null;
            if (files == null || files.length == 0) {
                mainHandler.post(() -> {
                    if (!dismissed) emptyListText.setVisibility(View.VISIBLE);
                });
                return;
            }
            Arrays.sort(files, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
            int count = Math.min(files.length, MAX_RECENT_NOTES);
            java.util.List<File> top = new java.util.ArrayList<>();
            java.util.List<String> firstLines = new java.util.ArrayList<>();
            for (int i = 0; i < count; i++) {
                top.add(files[i]);
                firstLines.add(readFirstLine(files[i]));
            }
            mainHandler.post(() -> {
                if (!dismissed) buildRecentRows(top, firstLines);
            });
        });
    }

    private void buildRecentRows(
        @NonNull java.util.List<File> files,
        @NonNull java.util.List<String> firstLines
    ) {
        recentContainer.removeAllViews();
        emptyListText.setVisibility(View.GONE);

        Context ctx = getContext();
        float density = ctx.getResources().getDisplayMetrics().density;
        int padH = Math.round(12 * density);
        int padV = Math.round(10 * density);
        int marginBottom = Math.round(8 * density);

        for (int i = 0; i < files.size(); i++) {
            final File file = files.get(i);
            String firstLine = firstLines.get(i);

            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setBackgroundResource(R.drawable.baby_code_box);
            row.setPadding(padH, padV, padH, padV);
            row.setClickable(true);
            row.setFocusable(true);
            row.setMinimumHeight(Math.round(48 * density));

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            );
            lp.bottomMargin = marginBottom;
            row.setLayoutParams(lp);

            TextView preview = new TextView(ctx);
            preview.setTextAppearance(ctx, R.style.TextAppearance_Baby_Body);
            preview.setMaxLines(1);
            preview.setText(firstLine.isEmpty() ? file.getName() : firstLine);
            row.addView(preview);

            TextView meta = new TextView(ctx);
            meta.setTextAppearance(ctx, R.style.TextAppearance_Baby_Caption);
            meta.setText("~/notes/" + file.getName());
            row.addView(meta);

            row.setContentDescription((firstLine.isEmpty() ? file.getName() : firstLine) + ", " + file.getName());
            row.setOnClickListener(v -> {
                if (viewerGuard.tryAcquire()) showNoteViewer(file);
            });

            recentContainer.addView(row);
        }
    }

    private void showNoteViewer(@NonNull File file) {
        // One viewer at a time: ignore taps while one is open or still loading.
        if (viewerLoading || (viewerDialog != null && viewerDialog.isShowing())) return;
        viewerLoading = true;
        submitIo(() -> {
            String content = readWholeFileCapped(file);
            mainHandler.post(() -> {
                viewerLoading = false;
                if (dismissed) return;
                AlertDialog.Builder builder = new AlertDialog.Builder(getContext())
                    .setTitle(file.getName())
                    .setPositiveButton(R.string.baby_note_close, null);
                if (content != null) builder.setMessage(content);
                else builder.setMessage(R.string.baby_note_open_error);
                viewerDialog = builder.create();
                viewerDialog.setOnDismissListener(d -> {
                    if (viewerDialog == d) viewerDialog = null;
                });
                viewerDialog.show();
            });
        });
    }

    /**
     * Notes live in exactly one place: ~/notes (the UI shows that path, and
     * the user can open the files from the terminal). Never fall back to a
     * second directory — a transient mkdir failure would split the notes
     * across two locations and the fallback ones would silently disappear
     * from the recent list once $HOME works again. If the directory cannot
     * be created, saving fails with a visible error instead.
     */
    @NonNull
    private File resolveNotesDir() {
        return new File(TermuxConstants.TERMUX_HOME_DIR, "notes");
    }

    /** First line of a file, reading at most {@link #MAX_PREVIEW_CHARS} characters. */
    @NonNull
    private static String readFirstLine(@NonNull File file) {
        try (Reader reader = new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8)) {
            StringBuilder sb = new StringBuilder();
            int c;
            while (sb.length() < MAX_PREVIEW_CHARS && (c = reader.read()) != -1) {
                if (c == '\n' || c == '\r') break;
                sb.append((char) c);
            }
            return sb.toString().trim();
        } catch (IOException e) {
            // The row falls back to the file name.
            return "";
        }
    }

    /**
     * The file's text, at most {@link #MAX_VIEWER_CHARS} characters read in
     * fixed-size chunks (a one-line giant file cannot exhaust memory), or null
     * when the file cannot be read.
     */
    @Nullable
    private static String readWholeFileCapped(@NonNull File file) {
        StringBuilder sb = new StringBuilder();
        boolean truncated = false;
        char[] buffer = new char[4096];
        try (Reader reader = new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8)) {
            int n;
            while ((n = reader.read(buffer)) != -1) {
                int room = MAX_VIEWER_CHARS - sb.length();
                if (n > room) {
                    sb.append(buffer, 0, room);
                    truncated = true;
                    break;
                }
                sb.append(buffer, 0, n);
            }
        } catch (IOException e) {
            return null;
        }
        if (truncated) sb.append("\n…");
        return sb.toString();
    }

    private void performSuccessHaptic() {
        View decor = getWindow() != null ? getWindow().getDecorView() : null;
        if (decor == null) return;
        int feedback = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
            ? HapticFeedbackConstants.CONFIRM
            : HapticFeedbackConstants.VIRTUAL_KEY;
        decor.performHapticFeedback(feedback);
    }
}
