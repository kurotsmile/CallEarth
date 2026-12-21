package com.carrot28.callearth;

import android.content.Context;
import android.graphics.Color;
import android.provider.CallLog;
import android.text.format.DateUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageButton;
import android.widget.TextView;

import java.text.DateFormat;
import java.util.Date;
import java.util.List;

final class CallHistoryAdapter extends BaseAdapter {
    interface DialListener { void onDial(CallHistoryEntry entry); }

    interface DeleteListener { void onDelete(CallHistoryEntry entry, String caller, String detail); }

    private final DeleteListener deleteListener;
    private final Context context;
    private final LayoutInflater inflater;
    private final List<CallHistoryEntry> entries;
    private final DialListener dialListener;
    private final DateFormat dateFormat = DateFormat.getDateTimeInstance(
            DateFormat.MEDIUM, DateFormat.SHORT);

    CallHistoryAdapter(Context context, List<CallHistoryEntry> entries, DialListener dialListener,
                       DeleteListener deleteListener) {
        this.context = context;
        this.inflater = LayoutInflater.from(context);
        this.entries = entries;
        this.dialListener = dialListener;
        this.deleteListener = deleteListener;
    }

    @Override public int getCount() { return entries.size(); }
    @Override public CallHistoryEntry getItem(int position) { return entries.get(position); }
    @Override public long getItemId(int position) { return getItem(position).id; }

    @Override public View getView(int position, View convertView, ViewGroup parent) {
        ViewHolder holder;
        if (convertView == null) {
            convertView = inflater.inflate(R.layout.item_call_history, parent, false);
            holder = new ViewHolder(convertView);
            convertView.setTag(holder);
        } else {
            holder = (ViewHolder) convertView.getTag();
        }

        CallHistoryEntry entry = getItem(position);
        String displayName = entry.name.trim();
        boolean canDial = isCallableNumber(entry.number);
        holder.name.setText(displayName.isEmpty()
                ? (canDial ? entry.number : context.getString(R.string.unknown_caller))
                : displayName);
        holder.number.setText(displayName.isEmpty() || !canDial ? "" : entry.number);
        holder.number.setVisibility(displayName.isEmpty() || !canDial ? View.GONE : View.VISIBLE);
        holder.typeIcon.setText(typeIcon(entry.type));
        holder.typeIcon.setTextColor(typeColor(entry.type));
        String detail = context.getString(
                R.string.call_history_detail,
                typeLabel(entry.type),
                dateFormat.format(new Date(entry.date)),
                DateUtils.formatElapsedTime(Math.max(0, entry.durationSeconds)));
        holder.detail.setText(detail);
        String caller = holder.name.getText().toString();
        holder.delete.setContentDescription(context.getString(R.string.delete_history_action, caller));
        holder.delete.setOnClickListener(view -> deleteListener.onDelete(entry, caller, detail));

        holder.dial.setEnabled(canDial);
        holder.dial.setAlpha(canDial ? 1f : .35f);
        holder.dial.setContentDescription(canDial
                ? context.getString(R.string.dial_number, entry.number)
                : context.getString(R.string.number_unavailable));
        holder.dial.setOnClickListener(canDial ? view -> dialListener.onDial(entry) : null);
        convertView.setOnClickListener(canDial ? view -> dialListener.onDial(entry) : null);
        convertView.setClickable(canDial);
        return convertView;
    }

    private static boolean isCallableNumber(String number) {
        String value = number == null ? "" : number.trim();
        return !value.isEmpty() && !value.startsWith("-");
    }

    private String typeLabel(int type) {
        switch (type) {
            case CallLog.Calls.INCOMING_TYPE: return context.getString(R.string.call_type_incoming);
            case CallLog.Calls.OUTGOING_TYPE: return context.getString(R.string.call_type_outgoing);
            case CallLog.Calls.MISSED_TYPE: return context.getString(R.string.call_type_missed);
            case CallLog.Calls.VOICEMAIL_TYPE: return context.getString(R.string.call_type_voicemail);
            case 5: return context.getString(R.string.call_type_rejected);
            case 6: return context.getString(R.string.call_type_blocked);
            case 7: return context.getString(R.string.call_type_answered_elsewhere);
            default: return context.getString(R.string.call_type_other);
        }
    }

    private static String typeIcon(int type) {
        if (type == CallLog.Calls.OUTGOING_TYPE) return "↗";
        if (type == CallLog.Calls.MISSED_TYPE || type == 5 || type == 6) return "↙";
        return "↙";
    }

    private int typeColor(int type) {
        return type == CallLog.Calls.MISSED_TYPE || type == 5 || type == 6
                ? Color.rgb(179, 38, 30)
                : context.getColor(R.color.navy);
    }

    private static final class ViewHolder {
        final TextView typeIcon;
        final TextView name;
        final TextView number;
        final TextView detail;
        final ImageButton dial;
        final ImageButton delete;

        ViewHolder(View view) {
            typeIcon = view.findViewById(R.id.history_type_icon);
            name = view.findViewById(R.id.history_name);
            number = view.findViewById(R.id.history_number);
            detail = view.findViewById(R.id.history_detail);
            dial = view.findViewById(R.id.history_dial);
            delete = view.findViewById(R.id.history_delete);
        }
    }
}
