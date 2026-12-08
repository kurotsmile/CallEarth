package com.carrot28.callearth;

import android.app.Activity;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.telecom.Call;
import android.telecom.VideoProfile;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

public final class InCallActivity extends Activity {
    private final Runnable callListener = this::refresh;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable finishAfterCall = this::finishAndRemoveTask;
    private boolean muted;
    private boolean speaker;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_in_call);
        findViewById(R.id.answer_call).setOnClickListener(v -> {
            Call call = CallController.get().current();
            if (call != null) call.answer(VideoProfile.STATE_AUDIO_ONLY);
        });
        findViewById(R.id.reject_call).setOnClickListener(v -> {
            Call call = CallController.get().current();
            if (call != null) call.reject(false, null);
        });
        findViewById(R.id.end_call).setOnClickListener(v -> {
            Call call = CallController.get().current();
            if (call != null) call.disconnect();
        });
        findViewById(R.id.mute_call).setOnClickListener(v -> {
            muted = !muted;
            CallEarthInCallService.setCallMuted(muted);
            v.setSelected(muted);
            v.setAlpha(muted ? 1f : .7f);
        });
        findViewById(R.id.speaker_call).setOnClickListener(v -> {
            speaker = !speaker;
            CallEarthInCallService.setSpeakerEnabled(speaker);
            v.setSelected(speaker);
            v.setAlpha(speaker ? 1f : .7f);
        });
    }

    @Override protected void onStart() {
        super.onStart();
        CallController.get().addListener(callListener);
        refresh();
    }

    @Override protected void onStop() {
        CallController.get().removeListener(callListener);
        super.onStop();
    }

    private void refresh() {
        runOnUiThread(() -> {
            Call call = CallController.get().current();
            if (call == null) {
                ((TextView) findViewById(R.id.call_state)).setText(R.string.call_ended);
                findViewById(R.id.incoming_actions).setVisibility(View.GONE);
                findViewById(R.id.ongoing_actions).setVisibility(View.GONE);
                handler.removeCallbacks(finishAfterCall);
                handler.postDelayed(finishAfterCall, 1500);
                return;
            }
            handler.removeCallbacks(finishAfterCall);
            Call.Details details = call.getDetails();
            Uri handle = details == null ? null : details.getHandle();
            String number = handle == null ? "" : handle.getSchemeSpecificPart();
            String name = details == null ? null : details.getCallerDisplayName();
            if (name == null || name.trim().isEmpty()) name = number.isEmpty() ? getString(R.string.unknown_caller) : number;
            ((TextView) findViewById(R.id.caller_name)).setText(name);
            TextView numberView = findViewById(R.id.caller_number);
            numberView.setText(number);
            numberView.setVisibility(number.equals(name) || number.isEmpty() ? View.GONE : View.VISIBLE);

            int state = call.getState();
            ((TextView) findViewById(R.id.call_state)).setText(stateLabel(state));
            boolean incoming = state == Call.STATE_RINGING;
            findViewById(R.id.incoming_actions).setVisibility(incoming ? View.VISIBLE : View.GONE);
            findViewById(R.id.ongoing_actions).setVisibility(incoming ? View.GONE : View.VISIBLE);
            if (state == Call.STATE_DISCONNECTED || state == Call.STATE_DISCONNECTING) {
                findViewById(R.id.incoming_actions).setVisibility(View.GONE);
                findViewById(R.id.ongoing_actions).setVisibility(View.GONE);
            }
        });
    }

    private int stateLabel(int state) {
        switch (state) {
            case Call.STATE_RINGING: return R.string.incoming_call;
            case Call.STATE_DIALING: return R.string.dialing;
            case Call.STATE_CONNECTING: return R.string.connecting;
            case Call.STATE_ACTIVE: return R.string.call_active;
            case Call.STATE_HOLDING: return R.string.call_on_hold;
            case Call.STATE_DISCONNECTED:
            case Call.STATE_DISCONNECTING: return R.string.call_ended;
            default: return R.string.connecting;
        }
    }
}
