package com.carrot28.callearth;

import android.text.Html;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class DirectoryClient {
    static final String DIRECTORY_URL = "https://admin.carrot28.com/api_CallEarth.php";
    static final String AVATAR_URL = "https://admin.carrot28.com/api_CallEarth_avatar.php";
    private static final Pattern ROW = Pattern.compile("<tr[^>]*>(.*?)</tr>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern CELL = Pattern.compile("<t[dh][^>]*>(.*?)</t[dh]>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern TAG = Pattern.compile("<[^>]+>");

    static final class Result {
        final List<User> users;
        final boolean authenticationRequired;
        final int page;
        final int total;
        final boolean hasMore;

        Result(List<User> users, boolean authenticationRequired, int page, int total, boolean hasMore) {
            this.users = users;
            this.authenticationRequired = authenticationRequired;
            this.page = page;
            this.total = total;
            this.hasMore = hasMore;
        }
    }

    static final class Country {
        final long id;
        final String name;

        final String iconUrl;
        final String language;
        final String region;

        Country(long id, String name, String iconUrl) {
            this(id, name, iconUrl, "", "");
        }

        Country(long id, String name, String iconUrl, String language, String region) {
            this.language = language;
            this.region = region;
            this.id = id;
            this.name = name;
            this.iconUrl = iconUrl;
        }
    }

    List<Country> loadCountries() throws IOException {
        HttpURLConnection connection = open(DIRECTORY_URL + "?action=countries");
        try {
            int status = connection.getResponseCode();
            if (status != 200) throw new IOException("HTTP " + status);
            JSONObject root = new JSONObject(read(connection.getInputStream()));
            if (!root.optBoolean("ok")) throw new IOException("Invalid country response");
            JSONArray rows = root.getJSONArray("countries");
            List<Country> countries = new ArrayList<>();
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.getJSONObject(i);
                long id = row.getLong("id");
                String name = first(row, "name");
                if (id > 0 && !name.isEmpty()) countries.add(new Country(id, name, first(row, "icon").trim(),
                        first(row, "lang_key").trim(), first(row, "lang_country").trim()));
            }
            if (countries.isEmpty()) throw new IOException("Empty country list");
            return countries;
        } catch (org.json.JSONException error) {
            throw new IOException("Invalid country JSON", error);
        } finally {
            connection.disconnect();
        }
    }

    Result load(int page, int limit, long countryId) throws IOException {
        int safePage = Math.max(1, page);
        int safeLimit = Math.max(1, Math.min(100, limit));
        HttpURLConnection connection = open(DIRECTORY_URL + "?action=list&page=" + safePage + "&limit=" + safeLimit
                + (countryId > 0 ? "&country_id=" + countryId : ""));
        int status = connection.getResponseCode();
        InputStream stream = status >= 200 && status < 400 ? connection.getInputStream() : connection.getErrorStream();
        String body = read(stream);
        String contentType = connection.getContentType() == null ? "" : connection.getContentType();
        connection.disconnect();

        if (status == 401 || status == 403 || looksLikeLogin(body)) {
            return new Result(new ArrayList<>(), true, safePage, 0, false);
        }
        if (status < 200 || status >= 300) throw new IOException("HTTP " + status);

        boolean json = contentType.contains("json") || body.trim().startsWith("[") || body.trim().startsWith("{");
        List<User> users = json ? parseJson(body) : parseHtmlTable(body);
        int resultPage = safePage;
        int total = users.size();
        boolean hasMore = users.size() >= safeLimit;
        if (json && body.trim().startsWith("{")) {
            try {
                JSONObject root = new JSONObject(body);
                resultPage = root.optInt("page", safePage);
                total = root.optInt("total", users.size());
                hasMore = root.optBoolean("has_more", resultPage * safeLimit < total);
            } catch (Exception ignored) {
                // The parsed users remain usable with conservative pagination defaults.
            }
        }
        return new Result(users, false, resultPage, total, hasMore);
    }

    UserDetail loadDetail(long userId) throws IOException {
        if (userId <= 0) throw new IOException("Invalid user id");
        String url = DIRECTORY_URL + "?action=detail&id="
                + URLEncoder.encode(String.valueOf(userId), StandardCharsets.UTF_8.name());
        HttpURLConnection connection = open(url);
        int status = connection.getResponseCode();
        InputStream stream = status >= 200 && status < 400 ? connection.getInputStream() : connection.getErrorStream();
        String body = read(stream);
        connection.disconnect();
        if (status < 200 || status >= 300) throw new IOException("HTTP " + status);
        try {
            JSONObject root = new JSONObject(body);
            if (!root.optBoolean("ok", false)) throw new IOException("Invalid detail response");
            JSONObject user = root.optJSONObject("user");
            if (user == null) throw new IOException("Missing user detail");
            return UserDetail.fromJson(userId, user);
        } catch (org.json.JSONException invalidJson) {
            throw new IOException("Invalid detail JSON", invalidJson);
        }
    }

    User findByPhone(String phone) throws IOException {
        String value = phone == null ? "" : phone.trim();
        if (value.isEmpty()) return null;
        String url = DIRECTORY_URL + "?action=list&page=1&limit=1&phone="
                + URLEncoder.encode(value, StandardCharsets.UTF_8.name());
        HttpURLConnection connection = open(url);
        int status = connection.getResponseCode();
        InputStream stream = status >= 200 && status < 400
                ? connection.getInputStream() : connection.getErrorStream();
        String body = read(stream);
        connection.disconnect();
        if (status < 200 || status >= 300) throw new IOException("HTTP " + status);
        List<User> matches = parseJson(body);
        return matches.isEmpty() ? null : matches.get(0);
    }

    User findSimilarByPhone(String phone) throws IOException {
        String value = phone == null ? "" : phone.trim();
        if (value.isEmpty()) return null;
        String url = DIRECTORY_URL + "?action=list&page=1&limit=1&phone_like="
                + URLEncoder.encode(value, StandardCharsets.UTF_8.name());
        HttpURLConnection connection = open(url);
        int status = connection.getResponseCode();
        InputStream stream = status >= 200 && status < 400
                ? connection.getInputStream() : connection.getErrorStream();
        String body = read(stream);
        connection.disconnect();
        if (status < 200 || status >= 300) throw new IOException("HTTP " + status);
        List<User> matches = parseJson(body);
        return matches.isEmpty() ? null : matches.get(0);
    }

    enum Submission { PENDING, DUPLICATE_EMAIL, DUPLICATE_PHONE, DUPLICATE_BOTH, INVALID_EMAIL, INVALID_PHONE, INVALID_COUNTRY }

    Submission addDraftContact(String name, String phone, String email, long countryId) throws IOException {
        HttpURLConnection connection = open(DIRECTORY_URL + "?action=add");
        connection.setRequestMethod("POST");
        connection.setDoOutput(true);
        connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        JSONObject payload = new JSONObject();
        try {
            payload.put("name", name);
            payload.put("email", email);
            if (countryId > 0) payload.put("country_id", countryId);
            payload.put("phone", phone);
        } catch (org.json.JSONException error) {
            throw new IOException("Could not create contact request", error);
        }
        byte[] bodyBytes = payload.toString().getBytes(StandardCharsets.UTF_8);
        connection.setFixedLengthStreamingMode(bodyBytes.length);
        try (java.io.OutputStream output = connection.getOutputStream()) {
            output.write(bodyBytes);
        }
        int status = connection.getResponseCode();
        InputStream stream = status >= 200 && status < 400
                ? connection.getInputStream() : connection.getErrorStream();
        String body = read(stream);
        connection.disconnect();
        try {
            JSONObject root = new JSONObject(body);
            if (status == 201 && root.optBoolean("ok") && "pending".equals(root.optString("status"))) {
                return Submission.PENDING;
            }
            switch (root.optString("code")) {
                case "duplicate_email": return Submission.DUPLICATE_EMAIL;
                case "duplicate_phone": return Submission.DUPLICATE_PHONE;
                case "duplicate_both": return Submission.DUPLICATE_BOTH;
                case "invalid_country": return Submission.INVALID_COUNTRY;
                case "invalid_email": return Submission.INVALID_EMAIL;
                case "invalid_phone": return Submission.INVALID_PHONE;
                default: throw new IOException("Contact submission failed: HTTP " + status);
            }
        } catch (org.json.JSONException invalidJson) {
            throw new IOException("Invalid add contact response", invalidJson);
        }
    }

    List<AppItem> loadApps(int limit) throws IOException {
        int safeLimit = Math.max(1, Math.min(15, limit));
        HttpURLConnection connection = open(DIRECTORY_URL + "?action=apps&limit=" + safeLimit);
        int status = connection.getResponseCode();
        InputStream stream = status >= 200 && status < 400
                ? connection.getInputStream() : connection.getErrorStream();
        String body = read(stream);
        connection.disconnect();
        if (status < 200 || status >= 300) throw new IOException("HTTP " + status);
        List<AppItem> apps = new ArrayList<>();
        try {
            JSONObject root = new JSONObject(body);
            if (!root.optBoolean("ok", false)) throw new IOException("Invalid apps response");
            JSONArray items = root.optJSONArray("apps");
            if (items == null) return apps;
            for (int i = 0; i < items.length(); i++) {
                JSONObject item = items.optJSONObject(i);
                if (item == null) continue;
                String id = item.optString("id", "").trim();
                if (id.isEmpty()) continue;
                apps.add(new AppItem(id, item.optString("title", id),
                        item.optString("description", ""), item.optString("icon", ""),
                        item.optString("type", ""), item.optString("url", "")));
            }
            return apps;
        } catch (org.json.JSONException invalidJson) {
            throw new IOException("Invalid apps JSON", invalidJson);
        }
    }

    List<User> search(String query, int limit) throws IOException {
        String value = query == null ? "" : query.trim();
        if (value.isEmpty()) return new ArrayList<>();
        int safeLimit = Math.max(1, Math.min(100, limit));
        String url = DIRECTORY_URL + "?action=list&page=1&limit=" + safeLimit + "&q="
                + URLEncoder.encode(value, StandardCharsets.UTF_8.name());
        HttpURLConnection connection = open(url);
        int status = connection.getResponseCode();
        InputStream stream = status >= 200 && status < 400
                ? connection.getInputStream() : connection.getErrorStream();
        String body = read(stream);
        connection.disconnect();
        if (status < 200 || status >= 300) throw new IOException("HTTP " + status);
        return parseJson(body);
    }

    private static HttpURLConnection open(String url) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        connection.setRequestMethod("GET");
        connection.setConnectTimeout(12_000);
        connection.setReadTimeout(12_000);
        connection.setRequestProperty("Accept", "application/json");
        connection.setRequestProperty("User-Agent", "CallEarth-Android/1.0");
        return connection;
    }

    private static String read(InputStream stream) throws IOException {
        if (stream == null) return "";
        StringBuilder value = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) value.append(line).append('\n');
        }
        return value.toString();
    }

    private static boolean looksLikeLogin(String body) {
        String lower = body.toLowerCase(java.util.Locale.ROOT);
        return lower.contains("name=\"password\"") || lower.contains("action\" value=\"login\"") || lower.contains("carrot admin - login");
    }

    private static List<User> parseJson(String body) {
        List<User> users = new ArrayList<>();
        try {
            Object root = body.trim().startsWith("[") ? new JSONArray(body) : new JSONObject(body);
            JSONArray items;
            if (root instanceof JSONArray) items = (JSONArray) root;
            else {
                JSONObject object = (JSONObject) root;
                items = object.optJSONArray("users");
                if (items == null) items = object.optJSONArray("data");
            }
            if (items == null) return users;
            for (int i = 0; i < items.length(); i++) {
                JSONObject item = items.optJSONObject(i);
                if (item == null) continue;
                long id = item.optLong("id", 0);
                String name = first(item, "name", "full_name", "display_name", "username");
                String phone = first(item, "phone", "phone_number", "mobile", "tel");
                String country = first(item, "country", "country_name", "location");
                if (id > 0 && (!name.isEmpty() || !phone.isEmpty())) users.add(new User(id, name, phone, country));
            }
        } catch (Exception ignored) {
            // Invalid JSON is treated as an empty response; the UI remains truthful.
        }
        return users;
    }

    private static String first(JSONObject item, String... keys) {
        for (String key : keys) {
            String value = item.optString(key, "");
            if (!value.trim().isEmpty() && !"null".equalsIgnoreCase(value)) return value;
        }
        return "";
    }

    private static List<User> parseHtmlTable(String body) {
        List<User> users = new ArrayList<>();
        Matcher rows = ROW.matcher(body);
        while (rows.find()) {
            List<String> cells = new ArrayList<>();
            Matcher cell = CELL.matcher(rows.group(1));
            while (cell.find()) cells.add(clean(cell.group(1)));
            if (cells.size() < 2 || cells.get(0).equalsIgnoreCase("name")) continue;
            String name = cells.get(0);
            String phone = findPhone(cells);
            String country = cells.size() > 2 ? cells.get(cells.size() - 1) : "";
            if (!name.isEmpty() && !phone.isEmpty()) users.add(new User(0, name, phone, country));
        }
        return users;
    }

    private static String clean(String html) {
        String withoutTags = TAG.matcher(html).replaceAll(" ").replaceAll("\\s+", " ").trim();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            return Html.fromHtml(withoutTags, Html.FROM_HTML_MODE_LEGACY).toString().trim();
        }
        //noinspection deprecation -- required for the declared Android 6 minimum.
        return Html.fromHtml(withoutTags).toString().trim();
    }

    private static String findPhone(List<String> cells) {
        for (String value : cells) {
            String compact = value.replaceAll("[\\s().-]", "");
            if (compact.matches("\\+?[0-9]{6,15}")) return value;
        }
        return "";
    }
}
