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
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class DirectoryClient {
    static final String DIRECTORY_URL = "https://admin.carrot28.com/api_CallEarth.php";
    private static final Pattern ROW = Pattern.compile("<tr[^>]*>(.*?)</tr>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern CELL = Pattern.compile("<t[dh][^>]*>(.*?)</t[dh]>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern TAG = Pattern.compile("<[^>]+>");

    static final class Result {
        final List<User> users;
        final boolean authenticationRequired;

        Result(List<User> users, boolean authenticationRequired) {
            this.users = users;
            this.authenticationRequired = authenticationRequired;
        }
    }

    Result load() throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(DIRECTORY_URL).openConnection();
        connection.setRequestMethod("GET");
        connection.setConnectTimeout(12_000);
        connection.setReadTimeout(12_000);
        connection.setRequestProperty("Accept", "application/json");
        connection.setRequestProperty("User-Agent", "CallEarth-Android/1.0");
        int status = connection.getResponseCode();
        InputStream stream = status >= 200 && status < 400 ? connection.getInputStream() : connection.getErrorStream();
        String body = read(stream);
        String contentType = connection.getContentType() == null ? "" : connection.getContentType();
        connection.disconnect();

        if (status == 401 || status == 403 || looksLikeLogin(body)) {
            return new Result(new ArrayList<>(), true);
        }
        if (status < 200 || status >= 300) throw new IOException("HTTP " + status);

        List<User> users = contentType.contains("json") || body.trim().startsWith("[") || body.trim().startsWith("{")
                ? parseJson(body) : parseHtmlTable(body);
        return new Result(users, false);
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
                String name = first(item, "name", "full_name", "display_name", "username");
                String phone = first(item, "phone", "phone_number", "mobile", "tel");
                String country = first(item, "country", "country_name", "location");
                if (!name.isEmpty() || !phone.isEmpty()) users.add(new User(name, phone, country));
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
            if (!name.isEmpty() && !phone.isEmpty()) users.add(new User(name, phone, country));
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
