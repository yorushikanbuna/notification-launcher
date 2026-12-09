package com.yorushikanbuna.notificationlauncher;

import android.content.Context;
import android.content.SharedPreferences;

final class RuleStore {
    record Rule(String source, String keyword, String target, boolean enabled) {
        boolean isConfigured() {
            return !source.isEmpty() && !keyword.isEmpty() && !target.isEmpty();
        }
    }

    private final SharedPreferences preferences;

    RuleStore(Context context) {
        preferences = context.getSharedPreferences("rule", Context.MODE_PRIVATE);
    }

    Rule load() {
        return new Rule(preferences.getString("source", ""), preferences.getString("keyword", ""),
                preferences.getString("target", ""), preferences.getBoolean("enabled", true));
    }

    void save(Rule rule) {
        preferences.edit().putString("source", rule.source()).putString("keyword", rule.keyword())
                .putString("target", rule.target()).apply();
    }

    void setEnabled(boolean enabled) {
        preferences.edit().putBoolean("enabled", enabled).apply();
    }

    boolean shouldReturnHome() {
        return preferences.getBoolean("return_home", false);
    }

    void setReturnHome(boolean enabled) {
        preferences.edit().putBoolean("return_home", enabled).apply();
    }

    void registerListener(SharedPreferences.OnSharedPreferenceChangeListener listener) {
        preferences.registerOnSharedPreferenceChangeListener(listener);
    }

    void unregisterListener(SharedPreferences.OnSharedPreferenceChangeListener listener) {
        preferences.unregisterOnSharedPreferenceChangeListener(listener);
    }
}
