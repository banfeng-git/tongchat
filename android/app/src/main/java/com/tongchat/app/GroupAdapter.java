package com.tongchat.app;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.List;

/** 联系人页的群聊列表 */
public class GroupAdapter extends RecyclerView.Adapter<GroupAdapter.VH> {
    public interface OnClick { void onGroup(Group g); }

    private final List<Group> data;
    private final OnClick click;

    public GroupAdapter(List<Group> data, OnClick click) {
        this.data = data;
        this.click = click;
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_group, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH h, int position) {
        Group g = data.get(position);
        h.avatar.setText("👥");
        h.name.setText(g.label());
        h.sub.setText(g.memberCount + " 人");
        h.itemView.setOnClickListener(v -> click.onGroup(g));
    }

    @Override
    public int getItemCount() { return data.size(); }

    static class VH extends RecyclerView.ViewHolder {
        TextView avatar, name, sub;
        VH(@NonNull View v) {
            super(v);
            avatar = v.findViewById(R.id.avatar);
            name = v.findViewById(R.id.name);
            sub = v.findViewById(R.id.sub);
        }
    }
}
