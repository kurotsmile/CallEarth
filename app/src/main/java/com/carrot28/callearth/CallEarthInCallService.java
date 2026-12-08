package com.carrot28.callearth;

import android.content.Intent;
import android.telecom.Call;
import android.telecom.CallAudioState;
import android.telecom.InCallService;

public final class CallEarthInCallService extends InCallService {
    private static CallEarthInCallService instance;

    @Override public void onCreate() {
        super.onCreate();
        instance = this;
    }

    @Override public void onCallAdded(Call call) {
        super.onCallAdded(call);
        CallController.get().add(call);
        Intent intent = new Intent(this, InCallActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(intent);
    }

    @Override public void onCallRemoved(Call call) {
        CallController.get().remove(call);
        super.onCallRemoved(call);
    }

    @Override public void onDestroy() {
        if (instance == this) instance = null;
        super.onDestroy();
    }

    static void setCallMuted(boolean muted) {
        if (instance != null) instance.setMuted(muted);
    }

    static void setSpeakerEnabled(boolean enabled) {
        if (instance != null) {
            instance.setAudioRoute(enabled ? CallAudioState.ROUTE_SPEAKER : CallAudioState.ROUTE_EARPIECE);
        }
    }
}
