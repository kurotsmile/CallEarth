package com.carrot28.callearth;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.view.View;
import android.widget.Toast;

import com.google.android.gms.ads.AdError;
import com.google.android.gms.ads.AdRequest;
import com.google.android.gms.ads.FullScreenContentCallback;
import com.google.android.gms.ads.LoadAdError;
import com.google.android.gms.ads.MobileAds;
import com.google.android.gms.ads.interstitial.InterstitialAd;
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback;
import com.google.android.gms.ads.rewarded.RewardedAd;
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback;
import com.google.android.ump.ConsentInformation;
import com.google.android.ump.ConsentRequestParameters;
import com.google.android.ump.UserMessagingPlatform;

final class ContactAds {
    private static final String QUIET_UNTIL = "quiet_until";
    private static final String LAST_AD = "last_ad";
    private final Activity activity;
    private final SharedPreferences prefs;
    private final ConsentInformation consent;
    private final AdFrequency frequency = new AdFrequency(System.currentTimeMillis());
    private boolean started, initialized, showing, loadingInterstitial, loadingReward;
    private long interstitialTime, rewardTime;
    private InterstitialAd interstitial;
    private RewardedAd rewarded;
    private int generation;

    ContactAds(Activity activity) {
        this.activity = activity;
        prefs = activity.getSharedPreferences("ads", Activity.MODE_PRIVATE);
        consent = UserMessagingPlatform.getConsentInformation(activity);
    }

    private boolean available() {
        return !activity.isFinishing() && !activity.isDestroyed()
                && activity.findViewById(R.id.phone_input) == null
                && CallController.get().current() == null;
    }

    void start() {
        if (!available()) return;
        if (started) {
            preload();
            return;
        }
        started = true;
        consent.requestConsentInfoUpdate(activity, new ConsentRequestParameters.Builder().build(),
                () -> {
                    if (!available()) {
                        started = false;
                        return;
                    }
                    UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity,
                            error -> consentUpdated());
                }, error -> consentUpdated());
    }

    private void consentUpdated() {
        if (!available()) {
            started = false;
            return;
        }
        bindPrivacy(activity.findViewById(R.id.menu_ad_privacy));
        if (!consent.canRequestAds()) return;
        if (initialized) {
            preload();
            return;
        }
        new Thread(() -> MobileAds.initialize(activity.getApplicationContext(),
                status -> activity.runOnUiThread(() -> {
                    initialized = true;
                    preload();
                })), "AdMob-init").start();
    }

    void bindPrivacy(View button) {
        if (button == null) return;
        boolean required = consent.getPrivacyOptionsRequirementStatus()
                == ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED;
        button.setVisibility(required ? View.VISIBLE : View.GONE);
        button.setOnClickListener(v -> UserMessagingPlatform.showPrivacyOptionsForm(activity, error -> {
            generation++;
            interstitial = null;
            rewarded = null;
            loadingReward = loadingInterstitial = false;
            rewardTime = interstitialTime = 0;
            if (error != null) toast(R.string.ad_privacy_error);
            consentUpdated();
        }));
    }

    private boolean quiet() {
        return System.currentTimeMillis() < prefs.getLong(QUIET_UNTIL, 0);
    }

    // Retry failed loads on subsequent navigation. Never display from a load callback.
    private void preload() {
        if (!initialized || !available() || !consent.canRequestAds() || quiet() || showing) return;
        long now = System.currentTimeMillis();
        int requestGeneration = generation;
        if (now - interstitialTime >= 55 * AdFrequency.MINUTE) interstitial = null;
        if (now - rewardTime >= 55 * AdFrequency.MINUTE) rewarded = null;
        if (interstitial == null && !loadingInterstitial && now - interstitialTime >= AdFrequency.MINUTE) {
            loadingInterstitial = true;
            interstitialTime = now;
            InterstitialAd.load(activity, activity.getString(R.string.ad_interstitial),
                    new AdRequest.Builder().build(), new InterstitialAdLoadCallback() {
                @Override public void onAdLoaded(InterstitialAd ad) {
                    if (generation != requestGeneration) return;
                    loadingInterstitial = false;
                    interstitial = ad;
                }
                @Override public void onAdFailedToLoad(LoadAdError error) {
                    if (generation == requestGeneration) loadingInterstitial = false;
                }
            });
        }
        String unit = activity.getString(R.string.ad_rewarded);
        if (!unit.isEmpty() && rewarded == null && !loadingReward && now - rewardTime >= AdFrequency.MINUTE) {
            loadingReward = true;
            rewardTime = now;
            RewardedAd.load(activity, unit, new AdRequest.Builder().build(), new RewardedAdLoadCallback() {
                @Override public void onAdLoaded(RewardedAd ad) {
                    if (generation != requestGeneration) return;
                    loadingReward = false;
                    rewarded = ad;
                }
                @Override public void onAdFailedToLoad(LoadAdError error) {
                    if (generation == requestGeneration) loadingReward = false;
                }
            });
        }
    }

    void returnedFromDetail() {
        preload();
        if (!frequency.returnedFromDetail(System.currentTimeMillis(), prefs.getLong(LAST_AD, 0),
                prefs.getLong(QUIET_UNTIL, 0)) || interstitial == null || !available()
                || showing || !activity.hasWindowFocus() || !consent.canRequestAds()) return;
        InterstitialAd ad = interstitial;
        interstitial = null;
        showing = true;
        ad.setFullScreenContentCallback(callback(null));
        ad.show(activity);
    }

    void email(Runnable compose) {
        preload();
        if (quiet() || rewarded == null || showing || !available() || !consent.canRequestAds()) {
            compose.run();
            return;
        }
        new AlertDialog.Builder(activity)
                .setTitle(R.string.ad_offer)
                .setMessage(activity.getString(R.string.ad_explanation, AdFrequency.REWARD_MINUTES))
                .setNegativeButton(R.string.ad_skip, (dialog, which) -> compose.run())
                .setPositiveButton(R.string.ad_watch, (dialog, which) -> showReward(compose))
                .show();
    }

    private void showReward(Runnable compose) {
        preload();
        if (rewarded == null || !available() || showing || quiet() || !consent.canRequestAds()) {
            compose.run();
            return;
        }
        RewardedAd ad = rewarded;
        rewarded = null;
        showing = true;
        ad.setFullScreenContentCallback(callback(compose));
        ad.show(activity, item -> {
            prefs.edit().putLong(QUIET_UNTIL, frequency.earnedUntil(System.currentTimeMillis())).apply();
            interstitial = null;
            toast(R.string.ad_earned);
        });
    }

    private FullScreenContentCallback callback(Runnable after) {
        return new FullScreenContentCallback() {
            private boolean finished;

            @Override public void onAdShowedFullScreenContent() {
                frequency.adShown();
                prefs.edit().putLong(LAST_AD, System.currentTimeMillis()).apply();
            }

            @Override public void onAdDismissedFullScreenContent() { finish(); }
            @Override public void onAdFailedToShowFullScreenContent(AdError error) { finish(); }

            private void finish() {
                if (finished) return;
                finished = true;
                showing = false;
                if (after != null && available()) after.run();
                preload();
            }
        };
    }

    private void toast(int message) {
        Toast.makeText(activity.getApplicationContext(), message, Toast.LENGTH_SHORT).show();
    }
}
