package com.carrot28.callearth;

import android.telecom.Call;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

final class CallController {
    private static final CallController INSTANCE = new CallController();

    private final List<Call> calls = new ArrayList<>();
    private final CopyOnWriteArrayList<Runnable> listeners = new CopyOnWriteArrayList<>();
    private final Call.Callback callback = new Call.Callback() {
        @Override public void onStateChanged(Call call, int state) { notifyChanged(); }
        @Override public void onDetailsChanged(Call call, Call.Details details) { notifyChanged(); }
    };

    static CallController get() { return INSTANCE; }

    synchronized void add(Call call) {
        if (!calls.contains(call)) {
            calls.add(call);
            call.registerCallback(callback);
        }
        notifyChanged();
    }

    synchronized void remove(Call call) {
        call.unregisterCallback(callback);
        calls.remove(call);
        notifyChanged();
    }

    synchronized Call current() {
        return calls.isEmpty() ? null : calls.get(calls.size() - 1);
    }

    void addListener(Runnable listener) {
        listeners.addIfAbsent(listener);
    }

    void removeListener(Runnable listener) {
        listeners.remove(listener);
    }

    private void notifyChanged() {
        for (Runnable listener : listeners) listener.run();
    }
}
