package com.carrot28.callearth;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.text.Collator;

final class UserAdapter extends BaseAdapter {
    static final int SORT_DEFAULT = 0;
    static final int SORT_NAME_ASCENDING = 1;
    static final int SORT_NAME_DESCENDING = 2;
    static final int SORT_PHONE_ASCENDING = 3;
    static final int SORT_PHONE_DESCENDING = 4;

    interface ContactClickListener { void onContactClick(User user); }
    interface DialListener { void onDial(User user); }

    private final LayoutInflater inflater;
    private final AvatarLoader avatarLoader;
    private final ContactClickListener contactClickListener;
    private final DialListener dialListener;
    private ContactClickListener menuListener;

    void setMenuListener(ContactClickListener listener) {
        menuListener = listener;
    }
    private final List<User> allUsers = new ArrayList<>();
    private final List<User> visibleUsers = new ArrayList<>();
    private final Collator collator = Collator.getInstance(Locale.ROOT);
    private String lastQuery = "";
    private int sortMode = SORT_DEFAULT;

    UserAdapter(Context context, ContactClickListener contactClickListener, DialListener dialListener) {
        this(context, null, contactClickListener, dialListener);
    }

    UserAdapter(Context context, AvatarLoader avatarLoader,
                ContactClickListener contactClickListener, DialListener dialListener) {
        this.inflater = LayoutInflater.from(context);
        this.avatarLoader = avatarLoader;
        this.contactClickListener = contactClickListener;
        this.dialListener = dialListener;
        collator.setStrength(Collator.PRIMARY);
    }

    void setUsers(List<User> users) {
        allUsers.clear();
        allUsers.addAll(users);
        filter(lastQuery);
    }

    void appendUsers(List<User> users) {
        java.util.HashSet<Long> existingIds = new java.util.HashSet<>();
        for (User user : allUsers) existingIds.add(user.id);
        for (User user : users) if (existingIds.add(user.id)) allUsers.add(user);
        filter(lastQuery);
    }

    void filter(String query) {
        visibleUsers.clear();
        lastQuery = query == null ? "" : query;
        String normalized = lastQuery.trim().toLowerCase(Locale.ROOT);
        for (User user : allUsers) {
            boolean queryMatches = normalized.isEmpty() || user.searchableText().contains(normalized);
            if (queryMatches) visibleUsers.add(user);
        }
        sortVisibleUsers();
        notifyDataSetChanged();
    }

    void setSortMode(int mode) {
        sortMode = mode;
        filter(lastQuery);
    }

    private void sortVisibleUsers() {
        if (sortMode == SORT_DEFAULT) return;
        Collections.sort(visibleUsers, (left, right) -> {
            int compared;
            switch (sortMode) {
                case SORT_NAME_ASCENDING:
                    return compareText(left.name, right.name, false);
                case SORT_NAME_DESCENDING:
                    return compareText(left.name, right.name, true);
                case SORT_PHONE_ASCENDING:
                    compared = compareText(left.phone, right.phone, false);
                    break;
                case SORT_PHONE_DESCENDING:
                    compared = compareText(left.phone, right.phone, true);
                    break;
                default:
                    return 0;
            }
            return compared != 0 ? compared : compareText(left.name, right.name, false);
        });
    }

    private int compareText(String left, String right, boolean descending) {
        boolean leftEmpty = left == null || left.isEmpty();
        boolean rightEmpty = right == null || right.isEmpty();
        if (leftEmpty != rightEmpty) return leftEmpty ? 1 : -1;
        if (leftEmpty) return 0;
        int compared = collator.compare(left, right);
        return descending ? -compared : compared;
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
        holder.avatar.setVisibility(View.VISIBLE);
        holder.avatarImage.setImageDrawable(null);
        holder.avatarImage.setVisibility(View.GONE);
        holder.avatarImage.setTag(user.id);
        if (avatarLoader != null) {
            avatarLoader.load(user.id, bitmap -> {
                Object tag = holder.avatarImage.getTag();
                if (!(tag instanceof Long) || ((Long) tag) != user.id) return;
                holder.avatarImage.setImageBitmap(bitmap);
                holder.avatarImage.setVisibility(View.VISIBLE);
                holder.avatar.setVisibility(View.GONE);
            });
        }
        holder.menu.setVisibility(menuListener == null ? View.GONE : View.VISIBLE);
        if (menuListener != null) {
            holder.menu.setContentDescription(parent.getContext().getString(R.string.contact_menu, user.name));
            holder.menu.setOnClickListener(v -> menuListener.onContactClick(user));
        }
        holder.dial.setContentDescription(parent.getContext().getString(R.string.dial_person, user.name));
        holder.dial.setEnabled(!user.phone.isEmpty());
        holder.dial.setOnClickListener(v -> dialListener.onDial(user));
        convertView.setOnClickListener(v -> contactClickListener.onContactClick(user));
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
        final ImageView avatarImage;
        final ImageButton dial, menu;
        ViewHolder(View view) {
            avatar = view.findViewById(R.id.avatar);
            avatarImage = view.findViewById(R.id.avatar_image);
            name = view.findViewById(R.id.name);
            phone = view.findViewById(R.id.phone);
            dial = view.findViewById(R.id.dial);
            menu = view.findViewById(R.id.contact_menu);
        }
    }
}
