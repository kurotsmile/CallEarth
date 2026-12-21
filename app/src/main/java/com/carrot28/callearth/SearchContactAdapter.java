package com.carrot28.callearth;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;

import java.util.List;
import java.util.Locale;

final class SearchContactAdapter extends BaseAdapter {
    interface ContactClickListener { void onContactClick(SearchContact contact); }
    interface DialListener { void onDial(SearchContact contact); }

    private final LayoutInflater inflater;
    private final List<SearchContact> contacts;
    private final AvatarLoader avatarLoader;
    private final ContactClickListener clickListener;
    private final DialListener dialListener;

    SearchContactAdapter(Context context, List<SearchContact> contacts, AvatarLoader avatarLoader,
                         ContactClickListener clickListener, DialListener dialListener) {
        inflater = LayoutInflater.from(context);
        this.contacts = contacts;
        this.avatarLoader = avatarLoader;
        this.clickListener = clickListener;
        this.dialListener = dialListener;
    }

    @Override public int getCount() { return contacts.size(); }
    @Override public SearchContact getItem(int position) { return contacts.get(position); }
    @Override public long getItemId(int position) { return position; }

    @Override public View getView(int position, View convertView, ViewGroup parent) {
        ViewHolder holder;
        if (convertView == null) {
            convertView = inflater.inflate(R.layout.item_search_contact, parent, false);
            holder = new ViewHolder(convertView);
            convertView.setTag(holder);
        } else {
            holder = (ViewHolder) convertView.getTag();
        }
        SearchContact result = getItem(position);
        User user = result.user;
        holder.name.setText(user.name);
        holder.phone.setText(user.phone);
        holder.initials.setText(initials(user.name));
        holder.initials.setVisibility(View.VISIBLE);
        holder.avatar.setImageDrawable(null);
        holder.avatar.setVisibility(View.GONE);
        holder.avatar.setTag(result.directoryContact ? user.id : null);
        holder.sourceIcon.setImageResource(result.directoryContact
                ? R.drawable.ic_source_phone_directory : R.drawable.ic_source_my_contacts);
        holder.sourceLabel.setText(result.directoryContact
                ? R.string.phone_directory : R.string.my_contacts);
        if (result.directoryContact) {
            avatarLoader.load(user.id, bitmap -> {
                Object tag = holder.avatar.getTag();
                if (!(tag instanceof Long) || ((Long) tag) != user.id) return;
                holder.avatar.setImageBitmap(bitmap);
                holder.avatar.setVisibility(View.VISIBLE);
                holder.initials.setVisibility(View.GONE);
            });
        }
        holder.dial.setEnabled(!user.phone.isEmpty());
        holder.dial.setContentDescription(parent.getContext().getString(R.string.dial_person, user.name));
        holder.dial.setOnClickListener(v -> dialListener.onDial(result));
        convertView.setOnClickListener(v -> clickListener.onContactClick(result));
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
        final TextView initials, name, phone, sourceLabel;
        final ImageView avatar, sourceIcon;
        final ImageButton dial;

        ViewHolder(View view) {
            initials = view.findViewById(R.id.search_contact_initials);
            avatar = view.findViewById(R.id.search_contact_avatar);
            name = view.findViewById(R.id.search_contact_name);
            phone = view.findViewById(R.id.search_contact_phone);
            sourceIcon = view.findViewById(R.id.search_contact_source_icon);
            sourceLabel = view.findViewById(R.id.search_contact_source_label);
            dial = view.findViewById(R.id.search_contact_dial);
        }
    }
}
