package com.carrot28.callearth;

final class User {
    final String name;
    final String phone;
    final String country;

    User(String name, String phone, String country) {
        this.name = name == null || name.trim().isEmpty() ? "Unknown" : name.trim();
        this.phone = phone == null ? "" : phone.trim();
        this.country = country == null ? "" : country.trim();
    }

    String searchableText() {
        return (name + " " + phone + " " + country).toLowerCase(java.util.Locale.ROOT);
    }
}
