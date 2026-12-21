package com.carrot28.callearth;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.ImageView;
import android.widget.TextView;

final class CountryAdapter extends ArrayAdapter<DirectoryClient.Country> {
    private final AppIconLoader icons;

    CountryAdapter(Context context, AppIconLoader icons) {
        super(context, R.layout.item_country);
        this.icons = icons;
    }

    @Override public View getView(int position, View recycled, ViewGroup parent) {
        return bind(position, recycled, parent, false);
    }

    @Override public View getDropDownView(int position, View recycled, ViewGroup parent) {
        return bind(position, recycled, parent, true);
    }

    private View bind(int position, View row, ViewGroup parent, boolean dropdown) {
        if (row == null) {
            row = LayoutInflater.from(getContext()).inflate(R.layout.item_country, parent, false);
        }
        DirectoryClient.Country country = getItem(position);
        int padding = dropdown ? Math.round(12 * getContext().getResources().getDisplayMetrics().density) : 0;
        row.setPaddingRelative(padding, 0, padding, 0);
        TextView name = row.findViewById(R.id.country_name);
        name.setMaxLines(dropdown ? 3 : 1);
        name.setText(country.name);
        ImageView flag = row.findViewById(R.id.country_flag);
        flag.setTag(country);
        flag.setImageResource(R.drawable.ic_country);
        flag.setColorFilter(getContext().getColor(R.color.navy));
        icons.load(country.iconUrl, bitmap -> {
            if (flag.getTag() != country) return;
            flag.clearColorFilter();
            flag.setImageBitmap(bitmap);
        });
        return row;
    }
}
