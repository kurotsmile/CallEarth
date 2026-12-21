package com.carrot28.callearth;

final class AppItem {
    final String id;
    final String title;
    final String description;
    final String icon;
    final String type;
    final String url;

    AppItem(String id, String title, String description, String icon, String type, String url) {
        this.id = id == null ? "" : id;
        this.title = title == null || title.trim().isEmpty() ? this.id : title.trim();
        this.description = description == null ? "" : description.trim();
        this.icon = icon == null ? "" : icon.trim();
        this.type = type == null ? "" : type.trim();
        this.url = url == null ? "" : url.trim();
    }
}
