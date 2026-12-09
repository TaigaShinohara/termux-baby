package com.termux.app.baby;

import android.content.Context;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.chip.ChipGroup;
import com.termux.R;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The command catalog (formerly "Find an action"): every catalog item —
 * home actions and recipes in curriculum order — with its REAL command
 * shown prominently, pinnable to the home grid. This is the full shelf;
 * the home grid is its pinned subset. The quick note utility lives at the
 * top (it is not a command, so it is not a home card anymore).
 */
public final class BabyCommandHelperSheet extends BottomSheetDialog {

    public interface OnRecipeSelectedListener {
        /** resolvedCommand is null for sheet-opening actions (installer, note). */
        void onRecipeRun(@NonNull BabyAction action, @Nullable String resolvedCommand);

        /** Checked when a calculator row is tapped, before the formula box. */
        default boolean isPythonInstalled() {
            return true;
        }

        default void onNoteRequested() {
        }

        default void onPinsChanged() {
        }
    }

    private static final class RecipeItem {
        final BabyAction action;
        final String title;
        final String subtitle;
        final String previewText;
        final String contentDescription;
        final String titleLower;
        final String subLower;
        final String previewLower;
        final List<BabyAction.TokenNote> tokenNotes;

        RecipeItem(@NonNull Context ctx, @NonNull BabyAction action) {
            this.action = action;
            this.title = ctx.getString(action.titleResId);
            this.subtitle = ctx.getString(action.subtitleResId);
            this.previewText = BabyActionCatalog.localizePlaceholders(
                ctx, BabyActionCatalog.getDisplayCommandPreview(action));
            this.contentDescription = title + ". " + subtitle + ". " + previewText;
            Locale locale = Locale.getDefault();
            this.titleLower = title.toLowerCase(locale);
            this.subLower = subtitle.toLowerCase(locale);
            this.previewLower = previewText.toLowerCase(Locale.US);
            this.tokenNotes = BabyActionCatalog.getTokenNotes(action.id);
        }
    }

    private final List<RecipeItem> allRecipes;
    private final OnRecipeSelectedListener listener;
    private final RecipeAdapter adapter;
    private final TextView emptyView;
    private final RecyclerView recyclerView;

    /** Longest formula / name accepted in the input box (a huge paste cannot overflow exec). */
    static final int MAX_INPUT_CHARS = 500;

    /**
     * What the user typed per recipe and not yet ran. A static map survives the
     * Activity being recreated (a language change), so a half-typed formula is
     * waiting when the box is opened again.
     */
    private static final java.util.Map<String, String> PENDING_INPUT = new java.util.HashMap<>();

    private final BabySheetSupport.ClickGuard rowGuard = new BabySheetSupport.ClickGuard();
    /** The input box currently showing; it dies with this sheet. */
    @Nullable
    private AlertDialog inputDialog;
    /** Saves the half-typed text when the box goes away without running. */
    @Nullable
    private Runnable rememberInput;

    private String searchQuery = "";
    private BabyAction.Category selectedCategory = BabyAction.Category.ALL;

    public BabyCommandHelperSheet(
        @NonNull Context context,
        @NonNull OnRecipeSelectedListener listener
    ) {
        super(context, R.style.ThemeOverlay_TermuxBaby_BottomSheetDialog);
        this.listener = listener;
        this.allRecipes = buildCatalog(context);

        View root = LayoutInflater.from(context).inflate(R.layout.sheet_baby_helper, null);
        setContentView(root);

        ImageButton closeButton = root.findViewById(R.id.helper_close_button);
        EditText searchInput = root.findViewById(R.id.helper_search_input);
        ChipGroup categoryChips = root.findViewById(R.id.helper_category_chips);
        recyclerView = root.findViewById(R.id.helper_recipe_list);
        emptyView = root.findViewById(R.id.helper_empty_view);

        closeButton.setOnClickListener(v -> dismiss());

        View noteButton = root.findViewById(R.id.helper_note_button);
        noteButton.setOnClickListener(v -> {
            dismiss();
            listener.onNoteRequested();
        });

        adapter = new RecipeAdapter(context, this::handleRecipeClick, listener::onPinsChanged);
        recyclerView.setLayoutManager(new LinearLayoutManager(context));
        recyclerView.setAdapter(adapter);

        searchInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                searchQuery = s != null
                    ? java.text.Normalizer.normalize(s.toString(), java.text.Normalizer.Form.NFKC).trim()
                    : "";
                applyFilter();
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });

        categoryChips.setOnCheckedStateChangeListener((group, checkedIds) -> {
            if (checkedIds.isEmpty()) {
                selectedCategory = BabyAction.Category.ALL;
            } else {
                int id = checkedIds.get(0);
                if (id == R.id.helper_chip_files) {
                    selectedCategory = BabyAction.Category.FILES;
                } else if (id == R.id.helper_chip_network) {
                    selectedCategory = BabyAction.Category.NETWORK;
                } else if (id == R.id.helper_chip_learn) {
                    selectedCategory = BabyAction.Category.LEARN;
                } else if (id == R.id.helper_chip_tools) {
                    selectedCategory = BabyAction.Category.TOOLS;
                } else {
                    selectedCategory = BabyAction.Category.ALL;
                }
            }
            applyFilter();
        });

        applyFilter();
    }

    private void applyFilter() {
        List<RecipeItem> filtered = new ArrayList<>();
        String queryLower = searchQuery.toLowerCase(Locale.getDefault());

        for (RecipeItem item : allRecipes) {
            if (selectedCategory != BabyAction.Category.ALL && item.action.category != selectedCategory) {
                continue;
            }
            if (!queryLower.isEmpty()) {
                if (!item.titleLower.contains(queryLower)
                    && !item.subLower.contains(queryLower)
                    && !item.previewLower.contains(queryLower)) {
                    continue;
                }
            }
            filtered.add(item);
        }

        adapter.submitList(filtered);
        boolean isEmpty = filtered.isEmpty();
        emptyView.setVisibility(isEmpty ? View.VISIBLE : View.GONE);
        recyclerView.setVisibility(isEmpty ? View.GONE : View.VISIBLE);
    }

    /**
     * The unified catalog: curriculum order first, then everything else.
     * Items without a command (the note, the tool installer) are NOT rows:
     * the note lives on the button at the top, the installer on its home
     * card — a catalog row promises a real command.
     */
    @NonNull
    private static List<RecipeItem> buildCatalog(@NonNull Context ctx) {
        List<RecipeItem> all = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (String id : BabyActionCatalog.getCurriculumIds()) {
            BabyAction action = BabyActionCatalog.findById(id);
            if (action != null && action.commandTemplate != null && seen.add(action.id)) {
                all.add(new RecipeItem(ctx, action));
            }
        }
        for (BabyAction action : BabyActionCatalog.getHomeActions()) {
            if (action.commandTemplate != null && seen.add(action.id)) {
                all.add(new RecipeItem(ctx, action));
            }
        }
        for (BabyAction action : BabyActionCatalog.getHelperRecipes()) {
            if (action.commandTemplate != null && seen.add(action.id)) {
                all.add(new RecipeItem(ctx, action));
            }
        }
        return all;
    }

    private void handleRecipeClick(@NonNull BabyAction action) {
        // A double tap on a row must open one box / start one run, not two.
        if (!rowGuard.tryAcquire()) return;
        if (inputDialog != null && inputDialog.isShowing()) return;
        if (action.actionType == BabyAction.ActionType.TOOL_INSTALLER
            || action.actionType == BabyAction.ActionType.QUICK_NOTE) {
            dismiss();
            listener.onRecipeRun(action, null);
            return;
        }
        if (action.commandTemplate == null) {
            return;
        }
        if (action.requiresUserInput()) {
            // The catalog has its own formula box. The calculator still
            // has to offer the install first, the same as the home card.
            if (BabyActionCatalog.needsPythonInstallFirst(action, listener.isPythonInstalled())) {
                dismiss();
                listener.onRecipeRun(action, null);
                return;
            }
            showInputDialog(action);
        } else {
            dismiss();
            listener.onRecipeRun(action, action.commandTemplate);
        }
    }

    private void showInputDialog(@NonNull BabyAction action) {
        Context ctx = getContext();
        int pad = Math.round(20 * ctx.getResources().getDisplayMetrics().density);
        int topPad = Math.round(12 * ctx.getResources().getDisplayMetrics().density);

        LinearLayout container = new LinearLayout(ctx);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(pad, topPad, pad, 0);

        EditText input = new EditText(ctx);
        input.setSingleLine(true);
        input.setImeOptions(EditorInfo.IME_ACTION_GO);
        input.setFilters(new InputFilter[] {
            new InputFilter.LengthFilter(MAX_INPUT_CHARS) {
                @Override
                public CharSequence filter(CharSequence source, int start, int end,
                                           android.text.Spanned dest, int dstart, int dend) {
                    CharSequence kept = super.filter(source, start, end, dest, dstart, dend);
                    if (kept != null) {
                        input.post(() -> input.setError(
                            ctx.getString(R.string.baby_input_too_long, MAX_INPUT_CHARS)));
                    }
                    return kept;
                }
            }
        });
        String pending = PENDING_INPUT.get(action.id);
        if (pending != null) {
            input.setText(pending);
            input.setSelection(input.getText().length());
        }
        if (action.inputHintResId != 0) {
            input.setHint(action.inputHintResId);
        }
        input.setBackgroundResource(R.drawable.baby_input_bg);
        int innerPad = Math.round(12 * ctx.getResources().getDisplayMetrics().density);
        input.setPadding(innerPad, innerPad, innerPad, innerPad);
        container.addView(input);

        TextView previewView = new TextView(ctx);
        previewView.setPadding(0, topPad, 0, 0);
        previewView.setTextAppearance(ctx, R.style.TextAppearance_Baby_Code);
        previewView.setText(ctx.getString(
            R.string.baby_helper_command_preview,
            BabyActionCatalog.localizePlaceholders(
                ctx, BabyActionCatalog.getDisplayCommandPreview(action))
        ));
        container.addView(previewView);

        input.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                String value = s != null ? s.toString().trim() : "";
                if (value.isEmpty() || action.commandTemplate == null) {
                    previewView.setText(ctx.getString(
                        R.string.baby_helper_command_preview,
                        BabyActionCatalog.localizePlaceholders(
                            ctx, BabyActionCatalog.getDisplayCommandPreview(action))
                    ));
                } else {
                    // The display form of the resolved command (the
                    // teaching form for the Python calculator), honestly
                    // truncated — never an invented shortened form.
                    String previewCmd;
                    try {
                        previewCmd = BabyActionCatalog.truncateForDisplay(
                            BabyActionCatalog.localizePlaceholders(ctx,
                                BabyActionCatalog.buildDisplayCommand(action.commandTemplate, value)));
                    } catch (RuntimeException e) {
                        previewCmd = BabyActionCatalog.localizePlaceholders(
                            ctx, BabyActionCatalog.getDisplayCommandPreview(action));
                    }
                    previewView.setText(ctx.getString(R.string.baby_helper_command_preview, previewCmd));
                }
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });

        AlertDialog dialog = new AlertDialog.Builder(ctx)
            .setTitle(action.inputLabelResId != 0 ? action.inputLabelResId : action.titleResId)
            .setView(container)
            .setNegativeButton(R.string.baby_helper_input_cancel, (d, w) -> remember(action, input))
            .setPositiveButton(R.string.baby_helper_run, null)
            .create();
        dialog.setOnCancelListener(d -> remember(action, input));

        final BabySheetSupport.ClickGuard runGuard = new BabySheetSupport.ClickGuard();
        final Runnable submit = () -> {
            if (!runGuard.tryAcquire()) return;
            String value = input.getText() != null ? input.getText().toString().trim() : "";
            if (value.isEmpty() || action.commandTemplate == null) {
                input.setError(ctx.getString(action.inputHintResId != 0
                    ? action.inputHintResId : R.string.baby_note_empty_error));
                return;
            }
            String resolved;
            try {
                resolved = BabyActionCatalog.buildSafeCommand(action.commandTemplate, value);
            } catch (IllegalArgumentException e) {
                // e.g. only invisible characters: treated as empty, never a crash.
                input.setError(ctx.getString(action.inputHintResId != 0
                    ? action.inputHintResId : R.string.baby_note_empty_error));
                return;
            }
            PENDING_INPUT.remove(action.id);
            rememberInput = null;
            dialog.dismiss();
            dismiss();
            listener.onRecipeRun(action, resolved);
        };
        input.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE) {
                submit.run();
                return true;
            }
            return false;
        });
        dialog.setOnShowListener(d ->
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> submit.run()));
        dialog.setOnDismissListener(d -> {
            if (inputDialog == d) inputDialog = null;
        });
        inputDialog = dialog;
        rememberInput = () -> remember(action, input);
        dialog.show();
    }

    private static void remember(@NonNull BabyAction action, @NonNull EditText input) {
        String text = input.getText() != null ? input.getText().toString() : "";
        if (text.trim().isEmpty()) PENDING_INPUT.remove(action.id);
        else PENDING_INPUT.put(action.id, text);
    }

    @Override
    protected void onStart() {
        super.onStart();
        BabySheetSupport.expand(this);
    }

    @Override
    public void dismiss() {
        if (inputDialog != null && inputDialog.isShowing()) {
            // Keep what was typed: the box may be reopened (or the Activity
            // recreated) and the text should still be there.
            if (rememberInput != null) rememberInput.run();
            inputDialog.dismiss();
        }
        inputDialog = null;
        rememberInput = null;
        super.dismiss();
    }

    private static final class RecipeAdapter extends RecyclerView.Adapter<RecipeViewHolder> {

        interface OnClick {
            void onClick(@NonNull BabyAction action);
        }

        private final List<RecipeItem> items = new ArrayList<>();
        private final java.util.Set<String> pinnedIds;
        private final OnClick onClick;
        private final Runnable pinsChanged;

        RecipeAdapter(@NonNull Context ctx, @NonNull OnClick onClick, @NonNull Runnable pinsChanged) {
            this.pinnedIds = new java.util.HashSet<>(BabyPreferences.getPinnedIds(ctx));
            this.onClick = onClick;
            this.pinsChanged = pinsChanged;
        }

        void submitList(@NonNull List<RecipeItem> newItems) {
            items.clear();
            items.addAll(newItems);
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public RecipeViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_baby_helper_recipe, parent, false);
            return new RecipeViewHolder(v);
        }

        @Override
        public void onBindViewHolder(@NonNull RecipeViewHolder holder, int position) {
            RecipeItem item = items.get(position);
            BabyAction action = item.action;
            Context ctx = holder.itemView.getContext();
            holder.icon.setImageResource(action.iconResId);
            holder.title.setText(item.title);
            holder.subtitle.setText(item.subtitle);
            holder.commandPreview.setText(item.previewText);
            // TalkBack reads the title, the explanation AND the command itself:
            // the command is the thing being learned.
            holder.itemView.setContentDescription(item.contentDescription);
            holder.itemView.setOnClickListener(v -> onClick.onClick(action));

            if (!action.id.equals(holder.populatedNotesActionId)) {
                holder.meanings.removeAllViews();
                holder.populatedNotesActionId = null;
            }
            holder.meanings.setVisibility(View.GONE);
            if (item.tokenNotes.isEmpty()) {
                holder.meaningButton.setVisibility(View.GONE);
                holder.meaningButton.setOnClickListener(null);
            } else {
                holder.meaningButton.setVisibility(View.VISIBLE);
                holder.meaningButton.setOnClickListener(v -> {
                    boolean show = holder.meanings.getVisibility() != View.VISIBLE;
                    if (show && !action.id.equals(holder.populatedNotesActionId)) {
                        holder.meanings.removeAllViews();
                        int vPad = Math.round(3 * ctx.getResources().getDisplayMetrics().density);
                        for (BabyAction.TokenNote note : item.tokenNotes) {
                            TextView line = new TextView(ctx);
                            line.setText(BabyActionCatalog.localizePlaceholders(ctx, note.token)
                                + " — " + ctx.getString(note.meaningResId));
                            line.setTextAppearance(ctx, R.style.TextAppearance_Baby_Body);
                            line.setPadding(0, vPad, 0, vPad);
                            holder.meanings.addView(line);
                        }
                        holder.populatedNotesActionId = action.id;
                    }
                    holder.meanings.setVisibility(show ? View.VISIBLE : View.GONE);
                });
            }

            boolean pinned = pinnedIds.contains(action.id);
            holder.pinButton.setText(pinned ? R.string.baby_catalog_unpin : R.string.baby_catalog_pin);
            holder.pinButton.setOnClickListener(v -> {
                List<String> ids = BabyPreferences.getPinnedIds(ctx);
                if (ids.contains(action.id)) {
                    ids.remove(action.id);
                    pinnedIds.remove(action.id);
                } else {
                    ids.add(action.id);
                    pinnedIds.add(action.id);
                }
                BabyPreferences.setPinnedIds(ctx, ids);
                int adapterPosition = holder.getAdapterPosition();
                if (adapterPosition != RecyclerView.NO_POSITION) {
                    notifyItemChanged(adapterPosition);
                }
                pinsChanged.run();
            });
        }

        @Override
        public int getItemCount() {
            return items.size();
        }
    }

    private static final class RecipeViewHolder extends RecyclerView.ViewHolder {
        final ImageView icon;
        final TextView title;
        final TextView subtitle;
        final TextView commandPreview;
        final TextView pinButton;
        final TextView meaningButton;
        final LinearLayout meanings;
        @Nullable
        String populatedNotesActionId;

        RecipeViewHolder(@NonNull View itemView) {
            super(itemView);
            icon = itemView.findViewById(R.id.recipe_icon);
            title = itemView.findViewById(R.id.recipe_title);
            subtitle = itemView.findViewById(R.id.recipe_subtitle);
            commandPreview = itemView.findViewById(R.id.recipe_command_preview);
            pinButton = itemView.findViewById(R.id.recipe_pin_button);
            meaningButton = itemView.findViewById(R.id.recipe_meaning_button);
            meanings = itemView.findViewById(R.id.recipe_meanings);
        }
    }
}
