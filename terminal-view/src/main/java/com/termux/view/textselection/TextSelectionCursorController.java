package com.termux.view.textselection;

import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Rect;
import android.os.Build;
import android.text.TextUtils;
import android.view.ActionMode;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;

import androidx.annotation.Nullable;

import com.termux.terminal.TerminalBuffer;
import com.termux.terminal.WcWidth;
import com.termux.view.R;
import com.termux.view.TerminalView;

public class TextSelectionCursorController implements CursorController {

    private final TerminalView terminalView;
    private final TextSelectionHandleView mStartHandle, mEndHandle;
    private String mStoredSelectedText;
    private boolean mIsSelectingText = false;
    private long mShowStartTime = System.currentTimeMillis();

    private final int mHandleHeight;
    private int mSelX1 = -1, mSelX2 = -1, mSelY1 = -1, mSelY2 = -1;

    /** The word that was long pressed. A long press drag extends the selection from it. */
    private int mAnchorX1 = -1, mAnchorX2 = -1, mAnchorY1 = -1, mAnchorY2 = -1;

    private ActionMode mActionMode;
    /** The "Paste" only toolbar shown by a long press on a blank cell. */
    private ActionMode mPasteActionMode;
    private int mLastContentRectKey;
    public final int ACTION_COPY = 1;
    public final int ACTION_PASTE = 2;
    public final int ACTION_MORE = 3;
    public final int ACTION_SELECT_ALL = 4;

    public TextSelectionCursorController(TerminalView terminalView) {
        this.terminalView = terminalView;
        mStartHandle = new TextSelectionHandleView(terminalView, this, TextSelectionHandleView.LEFT);
        mEndHandle = new TextSelectionHandleView(terminalView, this, TextSelectionHandleView.RIGHT);

        mHandleHeight = Math.max(mStartHandle.getHandleHeight(), mEndHandle.getHandleHeight());
    }

    @Override
    public void show(MotionEvent event) {
        hidePasteMenu();
        setInitialTextSelectionPosition(event);
        mStartHandle.positionAtCursor(mSelX1, mSelY1, true);
        mEndHandle.positionAtCursor(mSelX2 + 1, mSelY2, true);

        setActionModeCallBacks();
        mShowStartTime = System.currentTimeMillis();
        mIsSelectingText = true;
    }

    @Override
    public boolean hide() {
        if (!isActive()) return false;

        // prevent hide calls right after a show call, like long pressing the down key
        // 300ms seems long enough that it wouldn't cause hide problems if action button
        // is quickly clicked after the show, otherwise decrease it
        if (System.currentTimeMillis() - mShowStartTime < 300) {
            return false;
        }

        mStartHandle.hide();
        mEndHandle.hide();

        if (mActionMode != null) {
            // This will hide the TextSelectionCursorController
            mActionMode.finish();
        }

        mSelX1 = mSelY1 = mSelX2 = mSelY2 = -1;
        mAnchorX1 = mAnchorY1 = mAnchorX2 = mAnchorY2 = -1;
        mIsSelectingText = false;

        return true;
    }

    @Override
    public void render() {
        if (!isActive()) return;

        mStartHandle.positionAtCursor(mSelX1, mSelY1, false);
        mEndHandle.positionAtCursor(mSelX2 + 1, mSelY2, false);

        if (mActionMode != null) {
            mActionMode.invalidate();
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                // The floating toolbar only follows the selection if told that it moved.
                final int key = ((mSelX1 * 31 + mSelY1) * 31 + mSelX2) * 31 + mSelY2 + terminalView.getTopRow() * 7;
                if (key != mLastContentRectKey) {
                    mLastContentRectKey = key;
                    mActionMode.invalidateContentRect();
                }
            }
        }
    }

    public void setInitialTextSelectionPosition(MotionEvent event) {
        final int[] cell = getCellAt(event);
        mSelX1 = mSelX2 = cell[0];
        mSelY1 = mSelY2 = cell[1];

        // Expand to the word under the finger. On a blank cell only that cell is selected.
        final int[] word = findWordAt(cell[0], cell[1]);
        if (word != null) {
            mSelX1 = word[0];
            mSelX2 = word[1];
        }

        mAnchorX1 = mSelX1;
        mAnchorX2 = mSelX2;
        mAnchorY1 = mSelY1;
        mAnchorY2 = mSelY2;
    }

    /** The terminal column and row (relative to the scrolled screen) under the touch, kept inside the screen. */
    private int[] getCellAt(MotionEvent event) {
        final int[] columnAndRow = terminalView.getColumnAndRow(event, true);
        final int scrollRows = terminalView.mEmulator.getScreen().getActiveRows() - terminalView.mEmulator.mRows;
        columnAndRow[0] = Math.max(0, Math.min(columnAndRow[0], terminalView.mEmulator.mColumns - 1));
        columnAndRow[1] = Math.max(-scrollRows, Math.min(columnAndRow[1], terminalView.mEmulator.mRows - 1));
        return columnAndRow;
    }

    /** {start, end} columns of the word at the cell, or null if the cell is blank. */
    @Nullable
    private int[] findWordAt(int column, int row) {
        final String line = terminalView.mEmulator.getScreen()
            .getSelectedText(0, row, terminalView.mEmulator.mColumns - 1, row, false);
        return TerminalWordSelector.findWord(line, column);
    }

    /** Whether the touched cell holds no text (whitespace, or past the end of the line). */
    public boolean isBlankAt(MotionEvent event) {
        final int[] cell = getCellAt(event);
        return findWordAt(cell[0], cell[1]) == null;
    }

    /**
     * While the finger is still down after a long press, extend the selection from the long pressed
     * word to the word under the finger, like long press and drag in a normal text field.
     */
    public void extendSelectionTo(MotionEvent event) {
        if (!isActive() || mAnchorX1 < 0) return;

        final int scrollRows = terminalView.mEmulator.getScreen().getActiveRows() - terminalView.mEmulator.mRows;
        final int[] cell = getCellAt(event);
        final int column = cell[0];
        final int row = cell[1];
        final int[] word = findWordAt(column, row);
        final int wordStart = word != null ? word[0] : column;
        final int wordEnd = word != null ? word[1] : column;

        if (row < mAnchorY1 || (row == mAnchorY1 && column < mAnchorX1)) {
            mSelX1 = wordStart;
            mSelY1 = row;
            mSelX2 = mAnchorX2;
            mSelY2 = mAnchorY2;
        } else if (row > mAnchorY2 || (row == mAnchorY2 && column > mAnchorX2)) {
            mSelX1 = mAnchorX1;
            mSelY1 = mAnchorY1;
            mSelX2 = wordEnd;
            mSelY2 = row;
        } else {
            mSelX1 = mAnchorX1;
            mSelY1 = mAnchorY1;
            mSelX2 = mAnchorX2;
            mSelY2 = mAnchorY2;
        }

        if (!terminalView.mEmulator.isAlternateBufferActive()) {
            // Scroll when the finger is at the top or the bottom edge of the view.
            final float margin = terminalView.mRenderer.getFontLineSpacing() / 2f;
            int topRow = terminalView.getTopRow();
            if (event.getY() < margin) {
                topRow = Math.max(topRow - 1, -scrollRows);
            } else if (event.getY() > terminalView.getHeight() - margin) {
                topRow = Math.min(topRow + 1, 0);
            }
            terminalView.setTopRow(topRow);
        }

        terminalView.invalidate();
    }

    /** Select everything that is on the screen right now. */
    public void selectAll() {
        if (!isActive()) return;
        final int topRow = terminalView.getTopRow();
        mSelX1 = 0;
        mSelY1 = topRow;
        mSelX2 = terminalView.mEmulator.mColumns - 1;
        mSelY2 = topRow + terminalView.mEmulator.mRows - 1;
        mAnchorX1 = mSelX1;
        mAnchorY1 = mSelY1;
        mAnchorX2 = mSelX2;
        mAnchorY2 = mSelY2;
        terminalView.invalidate();
    }

    /**
     * Show a floating "Paste" toolbar at the touch, without selecting anything. Returns false (and
     * shows nothing) if the clipboard holds no text.
     */
    public boolean showPasteMenu(MotionEvent event) {
        hidePasteMenu();
        if (!hasClipboardText()) return false;

        final float x = event.getX();
        final float y = event.getY();
        final ActionMode.Callback callback = new ActionMode.Callback() {
            @Override
            public boolean onCreateActionMode(ActionMode mode, Menu menu) {
                menu.add(Menu.NONE, ACTION_PASTE, Menu.NONE, R.string.paste_text)
                    .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM | MenuItem.SHOW_AS_ACTION_WITH_TEXT);
                return true;
            }

            @Override
            public boolean onPrepareActionMode(ActionMode mode, Menu menu) {
                return false;
            }

            @Override
            public boolean onActionItemClicked(ActionMode mode, MenuItem item) {
                if (item.getItemId() == ACTION_PASTE) {
                    hidePasteMenu();
                    if (terminalView.mTermSession != null) terminalView.mTermSession.onPasteTextFromClipboard();
                }
                return true;
            }

            @Override
            public void onDestroyActionMode(ActionMode mode) {
                if (mPasteActionMode == mode) mPasteActionMode = null;
            }
        };

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            mPasteActionMode = terminalView.startActionMode(callback);
        } else {
            //noinspection NewApi
            mPasteActionMode = terminalView.startActionMode(new ActionMode.Callback2() {
                @Override
                public boolean onCreateActionMode(ActionMode mode, Menu menu) {
                    return callback.onCreateActionMode(mode, menu);
                }

                @Override
                public boolean onPrepareActionMode(ActionMode mode, Menu menu) {
                    return false;
                }

                @Override
                public boolean onActionItemClicked(ActionMode mode, MenuItem item) {
                    return callback.onActionItemClicked(mode, item);
                }

                @Override
                public void onDestroyActionMode(ActionMode mode) {
                    callback.onDestroyActionMode(mode);
                }

                @Override
                public void onGetContentRect(ActionMode mode, View view, Rect outRect) {
                    final int halfWidth = Math.round(terminalView.mRenderer.getFontWidth());
                    final int height = Math.round(terminalView.mRenderer.getFontLineSpacing());
                    final int top = Math.max(0, Math.round(y) - height);
                    outRect.set(Math.max(0, Math.round(x) - halfWidth), top, Math.round(x) + halfWidth, Math.max(top + 1, Math.round(y)));
                }
            }, ActionMode.TYPE_FLOATING);
        }
        return mPasteActionMode != null;
    }

    public void hidePasteMenu() {
        final ActionMode mode = mPasteActionMode;
        mPasteActionMode = null;
        if (mode != null) mode.finish();
    }

    private boolean hasClipboardText() {
        final ClipboardManager clipboard = (ClipboardManager) terminalView.getContext().getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard == null || !clipboard.hasPrimaryClip()) return false;
        final ClipDescription description = clipboard.getPrimaryClipDescription();
        return description != null && description.hasMimeType("text/*");
    }

    public void setActionModeCallBacks() {
        final ActionMode.Callback callback = new ActionMode.Callback() {
            @Override
            public boolean onCreateActionMode(ActionMode mode, Menu menu) {
                int show = MenuItem.SHOW_AS_ACTION_IF_ROOM | MenuItem.SHOW_AS_ACTION_WITH_TEXT;

                ClipboardManager clipboard = (ClipboardManager) terminalView.getContext().getSystemService(Context.CLIPBOARD_SERVICE);
                menu.add(Menu.NONE, ACTION_COPY, Menu.NONE, R.string.copy_text).setShowAsAction(show);
                menu.add(Menu.NONE, ACTION_PASTE, Menu.NONE, R.string.paste_text).setEnabled(clipboard != null && clipboard.hasPrimaryClip()).setShowAsAction(show);
                menu.add(Menu.NONE, ACTION_SELECT_ALL, Menu.NONE, R.string.select_all_text);
                menu.add(Menu.NONE, ACTION_MORE, Menu.NONE, R.string.text_selection_more);
                return true;
            }

            @Override
            public boolean onPrepareActionMode(ActionMode mode, Menu menu) {
                return false;
            }

            @Override
            public boolean onActionItemClicked(ActionMode mode, MenuItem item) {
                if (!isActive()) {
                    // Fix issue where the dialog is pressed while being dismissed.
                    return true;
                }

                switch (item.getItemId()) {
                    case ACTION_COPY:
                        String selectedText = getSelectedText();
                        terminalView.mTermSession.onCopyTextToClipboard(selectedText);
                        terminalView.stopTextSelectionMode();
                        break;
                    case ACTION_PASTE:
                        terminalView.stopTextSelectionMode();
                        terminalView.mTermSession.onPasteTextFromClipboard();
                        break;
                    case ACTION_SELECT_ALL:
                        selectAll();
                        break;
                    case ACTION_MORE:
                        // We first store the selected text in case TerminalViewClient needs the
                        // selected text before MORE button was pressed since we are going to
                        // stop selection mode
                        mStoredSelectedText = getSelectedText();
                        // The text selection needs to be stopped before showing context menu,
                        // otherwise handles will show above popup
                        terminalView.stopTextSelectionMode();
                        terminalView.showContextMenu();
                        break;
                }

                return true;
            }

            @Override
            public void onDestroyActionMode(ActionMode mode) {
            }

        };

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            mActionMode = terminalView.startActionMode(callback);
            return;
        }

        //noinspection NewApi
        mActionMode = terminalView.startActionMode(new ActionMode.Callback2() {
            @Override
            public boolean onCreateActionMode(ActionMode mode, Menu menu) {
                return callback.onCreateActionMode(mode, menu);
            }

            @Override
            public boolean onPrepareActionMode(ActionMode mode, Menu menu) {
                return false;
            }

            @Override
            public boolean onActionItemClicked(ActionMode mode, MenuItem item) {
                return callback.onActionItemClicked(mode, item);
            }

            @Override
            public void onDestroyActionMode(ActionMode mode) {
                // Ignore.
            }

            @Override
            public void onGetContentRect(ActionMode mode, View view, Rect outRect) {
                final float fontWidth = terminalView.mRenderer.getFontWidth();
                final float lineSpacing = terminalView.mRenderer.getFontLineSpacing();
                final int topRow = terminalView.getTopRow();
                final int viewWidth = terminalView.getWidth();
                final int viewHeight = terminalView.getHeight();

                // Left and right are the whole selection, which spans the full width if it covers several rows.
                int left = 0;
                int right = viewWidth;
                if (mSelY1 == mSelY2) {
                    left = Math.round(Math.min(mSelX1, mSelX2) * fontWidth);
                    right = Math.round((Math.max(mSelX1, mSelX2) + 1) * fontWidth);
                }
                // Top of the first selected row to the bottom of the last one. The handles hang below
                // the selection, so the rect reaches down over them to keep the toolbar clear of them.
                int top = Math.round((mSelY1 - topRow) * lineSpacing);
                int bottom = Math.round((mSelY2 + 1 - topRow) * lineSpacing) + mHandleHeight;

                top = Math.max(0, Math.min(top, viewHeight - 1));
                bottom = Math.max(top + 1, Math.min(bottom, viewHeight));
                left = Math.max(0, Math.min(left, viewWidth - 1));
                right = Math.max(left + 1, Math.min(right, viewWidth));
                outRect.set(left, top, right, bottom);
            }
        }, ActionMode.TYPE_FLOATING);
    }

    @Override
    public void updatePosition(TextSelectionHandleView handle, int x, int y) {
        TerminalBuffer screen = terminalView.mEmulator.getScreen();
        final int scrollRows = screen.getActiveRows() - terminalView.mEmulator.mRows;
        if (handle == mStartHandle) {
            mSelX1 = terminalView.getCursorX(x);
            mSelY1 = terminalView.getCursorY(y);
            if (mSelX1 < 0) {
                mSelX1 = 0;
            }

            if (mSelY1 < -scrollRows) {
                mSelY1 = -scrollRows;

            } else if (mSelY1 > terminalView.mEmulator.mRows - 1) {
                mSelY1 = terminalView.mEmulator.mRows - 1;

            }

            if (mSelY1 > mSelY2) {
                mSelY1 = mSelY2;
            }
            if (mSelY1 == mSelY2 && mSelX1 > mSelX2) {
                mSelX1 = mSelX2;
            }

            if (!terminalView.mEmulator.isAlternateBufferActive()) {
                int topRow = terminalView.getTopRow();

                if (mSelY1 <= topRow) {
                    topRow--;
                    if (topRow < -scrollRows) {
                        topRow = -scrollRows;
                    }
                } else if (mSelY1 >= topRow + terminalView.mEmulator.mRows) {
                    topRow++;
                    if (topRow > 0) {
                        topRow = 0;
                    }
                }

                terminalView.setTopRow(topRow);
            }

            mSelX1 = getValidCurX(screen, mSelY1, mSelX1);

        } else {
            mSelX2 = terminalView.getCursorX(x);
            mSelY2 = terminalView.getCursorY(y);
            if (mSelX2 < 0) {
                mSelX2 = 0;
            }

            if (mSelY2 < -scrollRows) {
                mSelY2 = -scrollRows;
            } else if (mSelY2 > terminalView.mEmulator.mRows - 1) {
                mSelY2 = terminalView.mEmulator.mRows - 1;
            }

            if (mSelY1 > mSelY2) {
                mSelY2 = mSelY1;
            }
            if (mSelY1 == mSelY2 && mSelX1 > mSelX2) {
                mSelX2 = mSelX1;
            }

            if (!terminalView.mEmulator.isAlternateBufferActive()) {
                int topRow = terminalView.getTopRow();

                if (mSelY2 <= topRow) {
                    topRow--;
                    if (topRow < -scrollRows) {
                        topRow = -scrollRows;
                    }
                } else if (mSelY2 >= topRow + terminalView.mEmulator.mRows) {
                    topRow++;
                    if (topRow > 0) {
                        topRow = 0;
                    }
                }

                terminalView.setTopRow(topRow);
            }

            mSelX2 = getValidCurX(screen, mSelY2, mSelX2);
        }

        terminalView.invalidate();
    }

    private int getValidCurX(TerminalBuffer screen, int cy, int cx) {
        String line = screen.getSelectedText(0, cy, cx, cy);
        if (!TextUtils.isEmpty(line)) {
            int col = 0;
            for (int i = 0, len = line.length(); i < len; i++) {
                char ch1 = line.charAt(i);
                if (ch1 == 0) {
                    break;
                }

                int wc;
                if (Character.isHighSurrogate(ch1) && i + 1 < len) {
                    char ch2 = line.charAt(++i);
                    wc = WcWidth.width(Character.toCodePoint(ch1, ch2));
                } else {
                    wc = WcWidth.width(ch1);
                }

                final int cend = col + wc;
                if (cx > col && cx < cend) {
                    return cend;
                }
                if (cend == col) {
                    return col;
                }
                col = cend;
            }
        }
        return cx;
    }

    public void decrementYTextSelectionCursors(int decrement) {
        mSelY1 -= decrement;
        mSelY2 -= decrement;
    }

    public boolean onTouchEvent(MotionEvent event) {
        return false;
    }

    public void onTouchModeChanged(boolean isInTouchMode) {
        if (!isInTouchMode) {
            terminalView.stopTextSelectionMode();
        }
    }

    @Override
    public void onDetached() {
        hidePasteMenu();
    }

    @Override
    public boolean isActive() {
        return mIsSelectingText;
    }

    public void getSelectors(int[] sel) {
        if (sel == null || sel.length != 4) {
            return;
        }

        sel[0] = mSelY1;
        sel[1] = mSelY2;
        sel[2] = mSelX1;
        sel[3] = mSelX2;
    }

    /** Get the currently selected text. */
    public String getSelectedText() {
        return terminalView.mEmulator.getSelectedText(mSelX1, mSelY1, mSelX2, mSelY2);
    }

    /** Get the selected text stored before "MORE" button was pressed on the context menu. */
    @Nullable
    public String getStoredSelectedText() {
        return mStoredSelectedText;
    }

    /** Unset the selected text stored before "MORE" button was pressed on the context menu. */
    public void unsetStoredSelectedText() {
        mStoredSelectedText = null;
    }

    public ActionMode getActionMode() {
        return mActionMode;
    }

    /**
     * @return true if this controller is currently used to move the start selection.
     */
    public boolean isSelectionStartDragged() {
        return mStartHandle.isDragging();
    }

    /**
     * @return true if this controller is currently used to move the end selection.
     */
    public boolean isSelectionEndDragged() {
        return mEndHandle.isDragging();
    }

}
