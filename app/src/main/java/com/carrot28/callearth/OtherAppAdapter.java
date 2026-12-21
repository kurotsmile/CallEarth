package com.carrot28.callearth;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.TextView;

import java.util.List;

final class OtherAppAdapter extends BaseAdapter {
    private final LayoutInflater inflater;
    private final List<AppItem> apps;
    private final AppIconLoader iconLoader;

    OtherAppAdapter(Context context, List<AppItem> apps, AppIconLoader iconLoader) {
        this.inflater = LayoutInflater.from(context);
        this.apps = apps;
        this.iconLoader = iconLoader;
    }

    @Override public int getCount() { return apps.size(); }
    @Override public AppItem getItem(int position) { return apps.get(position); }
    @Override public long getItemId(int position) { return position; }

    @Override public View getView(int position, View convertView, ViewGroup parent) {
        ViewHolder holder;
        if (convertView == null) {
            convertView = inflater.inflate(R.layout.item_other_app, parent, false);
            holder = new ViewHolder(convertView);
            convertView.setTag(holder);
        } else {
            holder = (ViewHolder) convertView.getTag();
        }
        AppItem app = getItem(position);
        holder.title.setText(app.title);
        String detail = app.description.isEmpty() ? app.type : app.description;
        holder.description.setText(detail);
        holder.description.setVisibility(detail.isEmpty() ? View.GONE : View.VISIBLE);
        holder.icon.setImageResource(R.drawable.ic_carrot_app);
        holder.icon.setColorFilter(parent.getContext().getColor(R.color.navy));
        holder.icon.setTag(app.icon);
        iconLoader.load(app.icon, bitmap -> {
            if (!app.icon.equals(holder.icon.getTag())) return;
            holder.icon.clearColorFilter();
            holder.icon.setImageBitmap(bitmap);
        });
        return convertView;
    }

    private static final class ViewHolder {
        final ImageView icon;
        final TextView title;
        final TextView description;

        ViewHolder(View view) {
            icon = view.findViewById(R.id.other_app_icon);
            title = view.findViewById(R.id.other_app_title);
            description = view.findViewById(R.id.other_app_description);
        }
    }
}
