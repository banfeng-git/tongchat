package com.tongchat.app;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.List;

public class SearchAdapter extends RecyclerView.Adapter<SearchAdapter.VH> {

    public static class Item {
        public String id = "";
        public String publicId = "";
        public String username = "";
        public String displayName = "";
        public String avatar = "🙂";
        public boolean isFriend;
        public boolean requestSent;

        public String label() {
            return displayName == null || displayName.isEmpty() ? username : displayName;
        }
    }

    public interface OnAdd {
        void onAdd(Item item, TextView button);
    }

    private final List<Item> data;
    private final OnAdd onAdd;

    public SearchAdapter(List<Item> data, OnAdd onAdd) {
        this.data = data;
        this.onAdd = onAdd;
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_user, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH h, int position) {
        Item item = data.get(position);
        Ui.setAvatar(h.avatar, item.avatar);
        h.name.setText(item.label());
        h.sub.setText("@" + item.username + " · ID " + (item.publicId == null || item.publicId.isEmpty() ? "-" : item.publicId));
        if (item.isFriend) {
            h.action.setText("已好友");
            h.action.setEnabled(false);
            h.action.setAlpha(0.5f);
        } else if (item.requestSent) {
            h.action.setText("已申请");
            h.action.setEnabled(false);
            h.action.setAlpha(0.5f);
        } else {
            h.action.setText(R.string.add_friend);
            h.action.setEnabled(true);
            h.action.setAlpha(1f);
            h.action.setOnClickListener(v -> onAdd.onAdd(item, h.action));
        }
    }

    @Override
    public int getItemCount() {
        return data.size();
    }

    static class VH extends RecyclerView.ViewHolder {
        TextView avatar, name, sub, action;

        VH(@NonNull View v) {
            super(v);
            avatar = v.findViewById(R.id.avatar);
            name = v.findViewById(R.id.name);
            sub = v.findViewById(R.id.sub);
            action = v.findViewById(R.id.action);
        }
    }
}
