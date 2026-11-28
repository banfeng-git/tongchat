package com.tongchat.app;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.List;

public class RequestAdapter extends RecyclerView.Adapter<RequestAdapter.VH> {

    public interface Actions {
        void onAccept(FriendRequest r);
        void onReject(FriendRequest r);
    }

    private final List<FriendRequest> incoming;
    private final List<FriendRequest> outgoing;
    private final Actions actions;

    public RequestAdapter(List<FriendRequest> incoming, List<FriendRequest> outgoing, Actions actions) {
        this.incoming = incoming;
        this.outgoing = outgoing;
        this.actions = actions;
    }

    private int total() {
        return incoming.size() + outgoing.size();
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_request, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH h, int position) {
        FriendRequest r;
        boolean isIncoming;
        if (position < incoming.size()) {
            r = incoming.get(position);
            isIncoming = true;
        } else {
            r = outgoing.get(position - incoming.size());
            isIncoming = false;
        }
        Ui.setAvatar(h.avatar, r.user.avatar);
        h.name.setText(r.user.label());
        h.sub.setText("@" + r.user.username);
        if (r.message == null || r.message.isEmpty()) {
            h.message.setVisibility(View.GONE);
        } else {
            h.message.setVisibility(View.VISIBLE);
            h.message.setText(r.message);
        }
        h.actions.setVisibility(isIncoming ? View.VISIBLE : View.GONE);
        h.pendingNote.setVisibility(isIncoming ? View.GONE : View.VISIBLE);
        h.btnAccept.setOnClickListener(v -> actions.onAccept(r));
        h.btnReject.setOnClickListener(v -> actions.onReject(r));
    }

    @Override
    public int getItemCount() {
        return total();
    }

    static class VH extends RecyclerView.ViewHolder {
        TextView avatar, name, sub, message, btnAccept, btnReject, pendingNote;
        View actions;

        VH(@NonNull View v) {
            super(v);
            avatar = v.findViewById(R.id.avatar);
            name = v.findViewById(R.id.name);
            sub = v.findViewById(R.id.sub);
            message = v.findViewById(R.id.message);
            btnAccept = v.findViewById(R.id.btnAccept);
            btnReject = v.findViewById(R.id.btnReject);
            pendingNote = v.findViewById(R.id.pendingNote);
            actions = v.findViewById(R.id.actions);
        }
    }
}
