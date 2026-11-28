package com.tongchat.app;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.List;

public class FriendAdapter extends RecyclerView.Adapter<FriendAdapter.VH> {

    public interface OnFriendClick {
        void onFriend(Friend friend);

        default void onFriendLong(Friend friend) {}
    }

    private final List<Friend> data;
    private final OnFriendClick click;

    public FriendAdapter(List<Friend> data, OnFriendClick click) {
        this.data = data;
        this.click = click;
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_friend, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH h, int position) {
        Friend f = data.get(position);
        Session s = Session.get();
        Ui.setAvatar(h.avatar, f.avatar);
        h.name.setText(f.label());
        boolean online = s.online.contains(f.id);
        String id = f.publicId == null || f.publicId.isEmpty() ? "-" : f.publicId;
        if (f.username == null || f.username.isEmpty()) {
            h.sub.setText("来自本地聊天记录");
        } else {
            h.sub.setText((online ? h.itemView.getContext().getString(R.string.online) + " · " : "")
                    + "@" + f.username + " · ID " + id);
        }
        h.dot.setBackgroundResource(online ? R.drawable.dot_on : R.drawable.dot_off);

        int unread = s.unread.getOrDefault(f.id, 0);
        if (unread > 0) {
            h.unread.setVisibility(View.VISIBLE);
            h.unread.setText(String.valueOf(unread));
            h.dot.setVisibility(View.GONE);
        } else {
            h.unread.setVisibility(View.GONE);
            h.dot.setVisibility(View.VISIBLE);
        }
        h.itemView.setOnClickListener(v -> click.onFriend(f));
        h.itemView.setOnLongClickListener(v -> {
            click.onFriendLong(f);
            return true;
        });
    }

    @Override
    public int getItemCount() {
        return data.size();
    }

    static class VH extends RecyclerView.ViewHolder {
        TextView avatar, name, sub, unread;
        View dot;

        VH(@NonNull View v) {
            super(v);
            avatar = v.findViewById(R.id.avatar);
            name = v.findViewById(R.id.name);
            sub = v.findViewById(R.id.sub);
            unread = v.findViewById(R.id.unread);
            dot = v.findViewById(R.id.dot);
        }
    }
}
