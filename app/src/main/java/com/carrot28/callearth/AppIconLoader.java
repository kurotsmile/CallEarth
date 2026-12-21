package com.carrot28.callearth;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class AppIconLoader {
    interface Callback { void onLoaded(Bitmap bitmap); }

    private final ExecutorService executor = Executors.newFixedThreadPool(3);
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final LruCache<String, Bitmap> cache = new LruCache<String, Bitmap>(6 * 1024) {
        @Override protected int sizeOf(String key, Bitmap bitmap) {
            return Math.max(1, bitmap.getByteCount() / 1024);
        }
    };
    private final Map<String, List<Callback>> pending = new HashMap<>();

    void load(String imageUrl, Callback callback) {
        if (imageUrl == null || !imageUrl.startsWith("https://")) return;
        Bitmap cached = cache.get(imageUrl);
        if (cached != null) {
            callback.onLoaded(cached);
            return;
        }
        synchronized (pending) {
            List<Callback> callbacks = pending.get(imageUrl);
            if (callbacks != null) {
                callbacks.add(callback);
                return;
            }
            callbacks = new ArrayList<>();
            callbacks.add(callback);
            pending.put(imageUrl, callbacks);
        }
        executor.execute(() -> {
            Bitmap bitmap = null;
            HttpURLConnection connection = null;
            try {
                connection = (HttpURLConnection) new URL(imageUrl).openConnection();
                connection.setConnectTimeout(10_000);
                connection.setReadTimeout(10_000);
                connection.setInstanceFollowRedirects(true);
                connection.setRequestProperty("Accept", "image/*");
                connection.setRequestProperty("User-Agent", "CallEarth-Android/1.0");
                if (connection.getResponseCode() >= 200 && connection.getResponseCode() < 300
                        && connection.getContentLength() <= 5 * 1024 * 1024) {
                    try (InputStream input = connection.getInputStream()) {
                        bitmap = BitmapFactory.decodeStream(input);
                    }
                }
            } catch (Exception ignored) {
                // The fallback Carrot icon remains visible.
            } finally {
                if (connection != null) connection.disconnect();
            }
            Bitmap result = bitmap;
            mainHandler.post(() -> finish(imageUrl, result));
        });
    }

    private void finish(String imageUrl, Bitmap bitmap) {
        List<Callback> callbacks;
        synchronized (pending) {
            callbacks = pending.remove(imageUrl);
        }
        if (bitmap != null) cache.put(imageUrl, bitmap);
        if (bitmap != null && callbacks != null) {
            for (Callback callback : callbacks) callback.onLoaded(bitmap);
        }
    }

    void shutdown() {
        executor.shutdownNow();
    }
}
