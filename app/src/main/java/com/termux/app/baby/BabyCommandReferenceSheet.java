package com.termux.app.baby;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.res.Resources;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.termux.R;

/**
 * Beginner command list: grouped by category, each row copies its command to
 * the clipboard when tapped. The content lives in string-array resources
 * (res/values*&#47;baby_command_reference.xml): "baby_cmdref_categories" holds the
 * category names and "baby_cmdref_cat_N" holds the rows of category N as
 * "command|description". Add rows or categories there; no code change needed.
 */
public final class BabyCommandReferenceSheet extends BottomSheetDialog {

    private static final String SEPARATOR = "|";

    public BabyCommandReferenceSheet(@NonNull Context context) {
        this(context, null);
    }

    /**
     * @param agentId id of the CLI agent running in the terminal (see
     *                {@link BabyActionCatalog.AgentSpec#id}), or null. When it has a
     *                command array ({@link BabyAgentCommands}), those rows come first.
     */
    public BabyCommandReferenceSheet(@NonNull Context context, @Nullable String agentId) {
        super(context);
        View root = LayoutInflater.from(context).inflate(R.layout.sheet_baby_command_list, null);
        setContentView(root);

        ImageButton close = root.findViewById(R.id.cmdref_close_button);
        close.setOnClickListener(v -> dismiss());

        LinearLayout list = root.findViewById(R.id.cmdref_list);
        populate(context, list, agentId);
        BabySheetSupport.expand(this);
    }

    private void populate(
        @NonNull Context context, @NonNull LinearLayout list, @Nullable String agentId
    ) {
        Resources res = context.getResources();
        boolean first = true;
        if (agentId != null) {
            int agentArray = res.getIdentifier(
                BabyAgentCommands.arrayName(agentId), "array", context.getPackageName());
            int nameId = res.getIdentifier(
                "baby_cmdref_agent_" + agentId + "_name", "string", context.getPackageName());
            if (agentArray != 0 && nameId != 0) {
                addSection(context, list,
                    context.getString(R.string.baby_cmdref_agent_header, context.getString(nameId)),
                    res.getStringArray(agentArray), true);
                first = false;
            }
        }
        String[] categories = res.getStringArray(R.array.baby_cmdref_categories);
        for (int i = 0; i < categories.length; i++) {
            int arrayId = res.getIdentifier("baby_cmdref_cat_" + i, "array", context.getPackageName());
            if (arrayId == 0) continue;

            addSection(context, list, categories[i], res.getStringArray(arrayId), first);
            first = false;
        }
    }

    private static void addSection(
        @NonNull Context context, @NonNull LinearLayout list, @NonNull String title,
        @NonNull String[] rows, boolean first
    ) {
        Resources res = context.getResources();
        LayoutInflater inflater = LayoutInflater.from(context);
        TextView header = new TextView(context);
        androidx.core.widget.TextViewCompat.setTextAppearance(header, R.style.TextAppearance_Baby_Title);
        header.setText(title);
        float d = res.getDisplayMetrics().density;
        header.setPadding(0, (int) ((first ? 8 : 24) * d), 0, (int) (8 * d));
        list.addView(header, new ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        for (String row : rows) {
            int sep = row.indexOf(SEPARATOR);
            final String command = (sep < 0 ? row : row.substring(0, sep)).trim();
            String desc = sep < 0 ? "" : row.substring(sep + 1).trim();
            View item = inflater.inflate(R.layout.item_baby_command_ref, list, false);
            ((TextView) item.findViewById(R.id.cmdref_command)).setText(command);
            TextView descView = item.findViewById(R.id.cmdref_desc);
            descView.setText(desc);
            descView.setVisibility(desc.isEmpty() ? View.GONE : View.VISIBLE);
            item.setOnClickListener(v -> copy(context, command));
            list.addView(item);
        }
    }

    private static void copy(@NonNull Context context, @NonNull String command) {
        ClipboardManager cm = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm == null) return;
        cm.setPrimaryClip(ClipData.newPlainText("command", command));
        Toast.makeText(context, R.string.baby_cmdref_copied, Toast.LENGTH_SHORT).show();
    }
}
