package com.carrot28.callearth;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class AvatarLoader {
    interface Callback { void onLoaded(Bitmap bitmap); }

    private static final int MAX_IMAGE_BYTES = 5 * 1024 * 1024;
    private static final int TARGET_SIZE_PX = 192;

    private final ExecutorService executor = Executors.newFixedThreadPool(3);
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final LruCache<Long, Bitmap> memoryCache = new LruCache<Long, Bitmap>(8 * 1024) {
        @Override protected int sizeOf(Long key, Bitmap bitmap) {
            return Math.max(1, bitmap.getByteCount() / 1024);
        }
    };
    private final Map<Long, List<Callback>> pending = new HashMap<>();
    private final Set<Long> unavailable = new HashSet<>();

    AvatarLoader() {}

    void load(long userId, Callback callback) {
        Bitmap cached = memoryCache.get(userId);
        if (cached != null) {
            callback.onLoaded(cached);
            return;
        }
        synchronized (pending) {
            if (unavailable.contains(userId)) return;
            List<Callback> callbacks = pending.get(userId);
            if (callbacks != null) {
                callbacks.add(callback);
                return;
            }
            callbacks = new ArrayList<>();
            callbacks.add(callback);
            pending.put(userId, callbacks);
        }
        executor.execute(() -> loadInBackground(userId));
    }

    private void loadInBackground(long userId) {
        Bitmap bitmap = null;
        try {
            bitmap = download(userId);
        } catch (Exception ignored) {
            // Initials remain visible when the contact has no usable avatar.
        }

        Bitmap result = bitmap;
        mainHandler.post(() -> finish(userId, result));
    }

    private void finish(long userId, Bitmap bitmap) {
        List<Callback> callbacks;
        synchronized (pending) {
            callbacks = pending.remove(userId);
            if (bitmap == null) unavailable.add(userId);
        }
        if (bitmap != null) memoryCache.put(userId, bitmap);
        if (callbacks != null && bitmap != null) {
            for (Callback callback : callbacks) callback.onLoaded(bitmap);
        }
    }

    private static Bitmap download(long userId) throws Exception {
        URL url = new URL(DirectoryClient.AVATAR_URL + "?id=" + userId);
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        connection.setConnectTimeout(10_000);
        connection.setReadTimeout(10_000);
        connection.setInstanceFollowRedirects(true);
        connection.setRequestProperty("Accept", "image/*");
        connection.setRequestProperty("User-Agent", "CallEarth-Android/1.0");
        try {
            if (connection.getResponseCode() < 200 || connection.getResponseCode() >= 300) return null;
            String contentType = connection.getContentType();
            if (contentType == null || !contentType.toLowerCase(java.util.Locale.ROOT).startsWith("image/")) return null;
            int declaredLength = connection.getContentLength();
            if (declaredLength > MAX_IMAGE_BYTES) return null;
            byte[] bytes = readLimited(connection.getInputStream());
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = 1;
            while (bounds.outWidth / options.inSampleSize > TARGET_SIZE_PX * 2
                    || bounds.outHeight / options.inSampleSize > TARGET_SIZE_PX * 2) {
                options.inSampleSize *= 2;
            }
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
        } finally {
            connection.disconnect();
        }
    }

    private static byte[] readLimited(InputStream stream) throws Exception {
        try (InputStream input = stream; ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int total = 0;
            int count;
            while ((count = input.read(buffer)) != -1) {
                total += count;
                if (total > MAX_IMAGE_BYTES) throw new java.io.IOException("Avatar is too large");
                output.write(buffer, 0, count);
            }
            return output.toByteArray();
        }
    }

    void shutdown() {
        executor.shutdownNow();
    }
}
