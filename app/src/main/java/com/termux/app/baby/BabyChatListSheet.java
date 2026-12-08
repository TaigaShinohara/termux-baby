package com.termux.app.baby;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.termux.R;

import java.util.List;

/**
 * Chat list for a running CLI agent: shows the ways to get back to an earlier
 * chat ({@link BabyAgentResume}). Tapping one closes the sheet and hands the
 * resume command to the host, which runs it in a new terminal tab.
 */
public final class BabyChatListSheet extends BottomSheetDialog {

    public interface Listener {
        void onResume(@NonNull String command);
    }

    public BabyChatListSheet(
        @NonNull Context context,
        @NonNull BabyActionCatalog.AgentSpec agent,
        @NonNull Listener listener
    ) {
        super(context);
        View root = LayoutInflater.from(context).inflate(R.layout.sheet_baby_chat_list, null);
        setContentView(root);

        ImageButton close = root.findViewById(R.id.chatlist_close_button);
        close.setOnClickListener(v -> dismiss());

        String agentName = context.getString(agent.nameResId);
        List<BabyAgentResume.Option> options = BabyAgentResume.getOptions(agent.id);
        TextView hint = root.findViewById(R.id.chatlist_hint);
        hint.setText(context.getString(
            options.isEmpty() ? R.string.baby_chatlist_none : R.string.baby_chatlist_hint, agentName));

        LinearLayout list = root.findViewById(R.id.chatlist_list);
        LayoutInflater inflater = LayoutInflater.from(context);
        for (BabyAgentResume.Option option : options) {
            final String command = option.commandFor(agent);
            View item = inflater.inflate(R.layout.item_baby_command_ref, list, false);
            ((TextView) item.findViewById(R.id.cmdref_command)).setText(context.getString(option.labelResId));
            TextView desc = item.findViewById(R.id.cmdref_desc);
            desc.setText(command);
            item.setOnClickListener(v -> {
                dismiss();
                listener.onResume(command);
            });
            list.addView(item);
        }
        BabySheetSupport.expand(this);
    }
}
