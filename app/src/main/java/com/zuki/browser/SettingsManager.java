package com.zuki.browser;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * SharedPreferences-backed settings manager for Zuki Browser.
 */
public class SettingsManager {
    private static final String PREF_NAME = "zuki_settings";

    public static final String KEY_SEARCH_ENGINE = "search_engine";
    public static final String KEY_HOMEPAGE = "homepage";
    public static final String KEY_CUSTOM_UA = "custom_ua";
    public static final String KEY_UA_PRESET = "ua_preset";
    public static final String KEY_JS_DEFAULT = "js_default";
    public static final String KEY_DESKTOP_DEFAULT = "desktop_default";
    public static final String KEY_TRACKING_PROTECTION = "tracking_protection";
    public static final String KEY_POPUP_BLOCKER = "popup_blocker";
    public static final String KEY_DO_NOT_TRACK = "do_not_track";
    public static final String KEY_THIRD_PARTY_COOKIES = "third_party_cookies";
    public static final String KEY_DARK_FORCE = "force_dark_web";
    public static final String KEY_ZOOM_DEFAULT = "zoom_default";
    public static final String KEY_SHOW_DEVTOOLS_FAB = "show_devtools_fab";
    public static final String KEY_SHOW_HOME_BUTTON = "show_home_button";
    public static final String KEY_SHOW_PLUGINS_BTN = "show_plugins_btn";
    public static final String KEY_FULLSCREEN = "fullscreen_mode";

    public static final String ENGINE_DUCKDUCKGO = "DuckDuckGo";
    public static final String ENGINE_GOOGLE = "Google";
    public static final String ENGINE_BING = "Bing";
    public static final String ENGINE_BRAVE = "Brave";
    public static final String ENGINE_ECOSIA = "Ecosia";

    public static final String BUILTIN_HOME = "zuki://home";

    private static SettingsManager instance;
    private final SharedPreferences prefs;

    public static synchronized SettingsManager getInstance(Context context) {
        if (instance == null) {
            instance = new SettingsManager(context.getApplicationContext());
        }
        return instance;
    }

    private SettingsManager(Context context) {
        prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
    }

    public String getSearchEngine() {
        return prefs.getString(KEY_SEARCH_ENGINE, ENGINE_GOOGLE);
    }

    public void setSearchEngine(String engine) {
        prefs.edit().putString(KEY_SEARCH_ENGINE, engine).apply();
    }

    public String getSearchUrl(String query) {
        String encoded = android.net.Uri.encode(query);
        switch (getSearchEngine()) {
            case ENGINE_DUCKDUCKGO:
                return "https://duckduckgo.com/?q=" + encoded;
            case ENGINE_BING:
                return "https://www.bing.com/search?q=" + encoded;
            case ENGINE_BRAVE:
                return "https://search.brave.com/search?q=" + encoded;
            case ENGINE_ECOSIA:
                return "https://www.ecosia.org/search?q=" + encoded;
            case ENGINE_GOOGLE:
            default:
                return "https://www.google.com/search?q=" + encoded;
        }
    }

    public String getHomepage() {
        String val = prefs.getString(KEY_HOMEPAGE, BUILTIN_HOME);
        return (val == null || val.trim().isEmpty()) ? BUILTIN_HOME : val.trim();
    }

    public void setHomepage(String url) {
        prefs.edit().putString(KEY_HOMEPAGE, url == null ? BUILTIN_HOME : url.trim()).apply();
    }

    public String getCustomUserAgent() {
        return prefs.getString(KEY_CUSTOM_UA, "");
    }

    public void setCustomUserAgent(String ua) {
        prefs.edit().putString(KEY_CUSTOM_UA, ua == null ? "" : ua.trim()).apply();
    }

    public String getUaPreset() {
        return prefs.getString(KEY_UA_PRESET, "Default Mobile");
    }

    public void setUaPreset(String preset) {
        prefs.edit().putString(KEY_UA_PRESET, preset).apply();
    }

    public boolean isJsEnabledDefault() {
        return prefs.getBoolean(KEY_JS_DEFAULT, true);
    }

    public void setJsEnabledDefault(boolean enabled) {
        prefs.edit().putBoolean(KEY_JS_DEFAULT, enabled).apply();
    }

    public boolean isDesktopDefault() {
        return prefs.getBoolean(KEY_DESKTOP_DEFAULT, false);
    }

    public void setDesktopDefault(boolean enabled) {
        prefs.edit().putBoolean(KEY_DESKTOP_DEFAULT, enabled).apply();
    }

    public boolean isTrackingProtectionEnabled() {
        return prefs.getBoolean(KEY_TRACKING_PROTECTION, true);
    }

    public void setTrackingProtectionEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_TRACKING_PROTECTION, enabled).apply();
    }

    public boolean isPopupBlockerEnabled() {
        return prefs.getBoolean(KEY_POPUP_BLOCKER, true);
    }

    public void setPopupBlockerEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_POPUP_BLOCKER, enabled).apply();
    }

    public boolean isDoNotTrackEnabled() {
        return prefs.getBoolean(KEY_DO_NOT_TRACK, true);
    }

    public void setDoNotTrackEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_DO_NOT_TRACK, enabled).apply();
    }

    public boolean areThirdPartyCookiesEnabled() {
        return prefs.getBoolean(KEY_THIRD_PARTY_COOKIES, false);
    }

    public void setThirdPartyCookiesEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_THIRD_PARTY_COOKIES, enabled).apply();
    }

    public boolean isForceDarkWeb() {
        return prefs.getBoolean(KEY_DARK_FORCE, false);
    }

    public void setForceDarkWeb(boolean enabled) {
        prefs.edit().putBoolean(KEY_DARK_FORCE, enabled).apply();
    }

    public int getDefaultZoom() {
        return prefs.getInt(KEY_ZOOM_DEFAULT, 100);
    }

    public void setDefaultZoom(int zoom) {
        prefs.edit().putInt(KEY_ZOOM_DEFAULT, Math.max(50, Math.min(250, zoom))).apply();
    }

    public boolean isShowDevtoolsFab() {
        return prefs.getBoolean(KEY_SHOW_DEVTOOLS_FAB, true);
    }

    public void setShowDevtoolsFab(boolean show) {
        prefs.edit().putBoolean(KEY_SHOW_DEVTOOLS_FAB, show).apply();
    }

    public boolean isShowHomeButton() {
        return prefs.getBoolean(KEY_SHOW_HOME_BUTTON, true);
    }

    public void setShowHomeButton(boolean show) {
        prefs.edit().putBoolean(KEY_SHOW_HOME_BUTTON, show).apply();
    }

    public boolean isShowPluginsButton() {
        return prefs.getBoolean(KEY_SHOW_PLUGINS_BTN, true);
    }

    public void setShowPluginsButton(boolean show) {
        prefs.edit().putBoolean(KEY_SHOW_PLUGINS_BTN, show).apply();
    }

    public boolean isFullscreenMode() {
        return prefs.getBoolean(KEY_FULLSCREEN, false);
    }

    public void setFullscreenMode(boolean fs) {
        prefs.edit().putBoolean(KEY_FULLSCREEN, fs).apply();
    }
}
