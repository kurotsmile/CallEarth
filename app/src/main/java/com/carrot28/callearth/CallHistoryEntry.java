package com.carrot28.callearth;

final class CallHistoryEntry {
    final long id;
    final String name;
    final String number;
    final int type;
    final long date;
    final long durationSeconds;

    CallHistoryEntry(long id, String name, String number, int type, long date, long durationSeconds) {
        this.id = id;
        this.name = name == null ? "" : name;
        this.number = number == null ? "" : number;
        this.type = type;
        this.date = date;
        this.durationSeconds = durationSeconds;
    }
}
