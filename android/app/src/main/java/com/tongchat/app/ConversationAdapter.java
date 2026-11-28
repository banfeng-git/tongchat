package com.tongchat.app;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.List;

/** 消息 Tab 的会话列表 */
public class ConversationAdapter extends RecyclerView.Adapter<ConversationAdapter.VH> {

    public static class Conv {
        public Friend friend;
        public Group group;
        public Msg last;
        public int unread;

        public Conv(Friend friend, Msg last, int unread) {
            this.friend = friend;
            this.last = last;
            this.unread = unread;
        }

        public Conv(Group group, Msg last, int unread) {
            this.group = group;
            this.last = last;
            this.unread = unread;
        }
    }

    public interface OnClick {
        void onConversation(Conv conv);
    }

    private final List<Conv> data;
    private final OnClick click;

    public ConversationAdapter(List<Conv> data, OnClick click) {
        this.data = data;
        this.click = click;
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_conversation, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH h, int position) {
        Conv c = data.get(position);
        if (c.group != null) {
            h.avatar.setText("👥");
            h.name.setText(c.group.label());
            h.preview.setText(c.last == null ? "" : c.last.preview());
        } else {
            Friend f = c.friend;
            Ui.setAvatar(h.avatar, f.avatar);
            h.name.setText(f.label());
            h.preview.setText(c.last == null ? "" : c.last.preview());
        }
        h.time.setText(c.last == null ? "" : Ui.time(c.last.ts));
        if (c.unread > 0) {
            h.unread.setVisibility(View.VISIBLE);
            h.unread.setText(c.unread > 99 ? "99+" : String.valueOf(c.unread));
        } else {
            h.unread.setVisibility(View.GONE);
        }
        h.itemView.setOnClickListener(v -> click.onConversation(c));
    }

    @Override
    public int getItemCount() {
        return data.size();
    }

    static class VH extends RecyclerView.ViewHolder {
        TextView avatar, name, preview, time, unread;

        VH(@NonNull View v) {
            super(v);
            avatar = v.findViewById(R.id.avatar);
            name = v.findViewById(R.id.name);
            preview = v.findViewById(R.id.preview);
            time = v.findViewById(R.id.time);
            unread = v.findViewById(R.id.unread);
        }
    }
}
