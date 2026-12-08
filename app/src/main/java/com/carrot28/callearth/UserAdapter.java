package com.carrot28.callearth;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageButton;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class UserAdapter extends BaseAdapter {
    interface DialListener { void onDial(User user); }

    private final LayoutInflater inflater;
    private final DialListener dialListener;
    private final List<User> allUsers = new ArrayList<>();
    private final List<User> visibleUsers = new ArrayList<>();

    UserAdapter(Context context, DialListener dialListener) {
        this.inflater = LayoutInflater.from(context);
        this.dialListener = dialListener;
    }

    void setUsers(List<User> users) {
        allUsers.clear();
        allUsers.addAll(users);
        filter("");
    }

    void filter(String query) {
        visibleUsers.clear();
        String normalized = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        for (User user : allUsers) if (normalized.isEmpty() || user.searchableText().contains(normalized)) visibleUsers.add(user);
        notifyDataSetChanged();
    }

    @Override public int getCount() { return visibleUsers.size(); }
    @Override public User getItem(int position) { return visibleUsers.get(position); }
    @Override public long getItemId(int position) { return position; }

    @Override public View getView(int position, View convertView, ViewGroup parent) {
        ViewHolder holder;
        if (convertView == null) {
            convertView = inflater.inflate(R.layout.item_user, parent, false);
            holder = new ViewHolder(convertView);
            convertView.setTag(holder);
        } else holder = (ViewHolder) convertView.getTag();
        User user = getItem(position);
        holder.name.setText(user.name);
        String detail = user.country.isEmpty() ? user.phone : user.phone + "  ·  " + user.country;
        holder.phone.setText(detail);
        holder.avatar.setText(initials(user.name));
        holder.dial.setContentDescription(parent.getContext().getString(R.string.dial_person, user.name));
        holder.dial.setEnabled(!user.phone.isEmpty());
        holder.dial.setOnClickListener(v -> dialListener.onDial(user));
        return convertView;
    }

    private static String initials(String name) {
        String[] parts = name.trim().split("\\s+");
        if (parts.length == 0 || parts[0].isEmpty()) return "?";
        String value = parts[0].substring(0, 1);
        if (parts.length > 1) value += parts[parts.length - 1].substring(0, 1);
        return value.toUpperCase(Locale.ROOT);
    }

    private static final class ViewHolder {
        final TextView avatar, name, phone;
        final ImageButton dial;
        ViewHolder(View view) {
            avatar = view.findViewById(R.id.avatar);
            name = view.findViewById(R.id.name);
            phone = view.findViewById(R.id.phone);
            dial = view.findViewById(R.id.dial);
        }
    }
}
