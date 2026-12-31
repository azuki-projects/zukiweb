package com.zuki.browser;

import android.content.Context;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Clean modular UI builder for Tabs Switcher, Bookmarks, History, Downloads,
 * Website Permissions Manager, and Settings & Privacy screens.
 */
public class SecondaryPanelsController {
    private final Context context;
    private final TabManager tabManager;
    private final BookmarkManager bookmarkManager;
    private final HistoryManager historyManager;
    private final DownloadManager downloadManager;
    private final CookieManager cookieManager;
    private final SettingsManager settings;
    private final StorageManager storage;
    private final Callbacks callbacks;

    public interface Callbacks {
        void onClosePanel();
        void onOpenUrl(String url);
        void onNewTab(String url, boolean incognito);
        void onTabSelected(String tabId);
        void onTabsChanged();
        void onToolbarSettingsChanged();
        void onClearBrowsingData();
    }

    public SecondaryPanelsController(Context context,
                                     TabManager tabManager,
                                     BookmarkManager bookmarkManager,
                                     HistoryManager historyManager,
                                     DownloadManager downloadManager,
                                     CookieManager cookieManager,
                                     SettingsManager settings,
                                     Callbacks callbacks) {
        this.context = context;
        this.tabManager = tabManager;
        this.bookmarkManager = bookmarkManager;
        this.historyManager = historyManager;
        this.downloadManager = downloadManager;
        this.cookieManager = cookieManager;
        this.settings = settings;
        this.storage = StorageManager.getInstance(context);
        this.callbacks = callbacks;
    }

    // ==================== TABS SWITCHER ====================
    public View buildTabsView(ViewGroup parent) {
        tabManager.captureThumbnail(tabManager.getCurrentTab());
        View v = LayoutInflater.from(context).inflate(R.layout.panel_tabs, parent, false);
        TextView title = v.findViewById(R.id.tabs_header_title);
        RecyclerView rv = v.findViewById(R.id.tabs_recycler);
        int span = context.getResources().getConfiguration().screenWidthDp >= 600 ? 3 : 2;
        rv.setLayoutManager(new GridLayoutManager(context, span));

        Runnable reload = () -> {
            title.setText("Tabs (" + tabManager.getTabCount() + ")");
            rv.setAdapter(new TabAdapter(tabManager.getTabs(), tabManager.getCurrentTab(),
                    tab -> callbacks.onTabSelected(tab.id),
                    tab -> {
                        tabManager.closeTab(tab.id);
                        if (tabManager.getTabCount() == 0) {
                            callbacks.onNewTab(settings.getHomepage(), false);
                        } else {
                            callbacks.onTabsChanged();
                        }
                    }));
        };
        reload.run();

        v.findViewById(R.id.btn_tabs_close).setOnClickListener(x -> callbacks.onClosePanel());
        v.findViewById(R.id.btn_new_normal_tab).setOnClickListener(x -> callbacks.onNewTab(settings.getHomepage(), false));
        v.findViewById(R.id.btn_new_private_tab).setOnClickListener(x -> callbacks.onNewTab(SettingsManager.BUILTIN_HOME, true));
        v.findViewById(R.id.btn_restore_closed).setOnClickListener(x -> {
            TabManager.ClosedTab closed = tabManager.popRecentlyClosed();
            if (closed != null) {
                callbacks.onNewTab(closed.url, false);
                Toast.makeText(context, "Reopened: " + closed.title, Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(context, "No recently closed tabs", Toast.LENGTH_SHORT).show();
            }
        });
        return v;
    }

    private class TabAdapter extends RecyclerView.Adapter<TabAdapter.VH> {
        private final List<BrowserTab> items;
        private final BrowserTab active;
        private final OnTabAction onClick;
        private final OnTabAction onClose;

        TabAdapter(List<BrowserTab> items, BrowserTab active, OnTabAction onClick, OnTabAction onClose) {
            this.items = items;
            this.active = active;
            this.onClick = onClick;
            this.onClose = onClose;
        }

        @NonNull @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new VH(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_tab_card, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull VH h, int pos) {
            BrowserTab t = items.get(pos);
            h.itemView.setBackgroundResource(t == active ? R.drawable.bg_card_active : R.drawable.bg_card);
            h.title.setText(t.title == null || t.title.isEmpty() ? "New Tab" : t.title);
            h.url.setText(t.url);
            h.badge.setVisibility(t.isIncognito ? View.VISIBLE : View.GONE);
            if (t.thumbnail != null) {
                h.preview.setImageBitmap(t.thumbnail);
            } else {
                h.preview.setImageDrawable(null);
            }
            h.itemView.setOnClickListener(v -> onClick.run(t));
            h.close.setOnClickListener(v -> {
                onClose.run(t);
                items.remove(t);
                notifyDataSetChanged();
            });
        }

        @Override public int getItemCount() { return items.size(); }

        class VH extends RecyclerView.ViewHolder {
            TextView title, url, badge;
            ImageView preview;
            ImageButton close;
            VH(@NonNull View v) {
                super(v);
                title = v.findViewById(R.id.tab_card_title);
                url = v.findViewById(R.id.tab_card_url);
                badge = v.findViewById(R.id.tab_card_badge);
                preview = v.findViewById(R.id.tab_card_preview);
                close = v.findViewById(R.id.tab_card_close);
            }
        }
    }

    private interface OnTabAction { void run(BrowserTab t); }

    // ==================== BOOKMARKS ====================
    public View buildBookmarksView(ViewGroup parent) {
        View v = LayoutInflater.from(context).inflate(R.layout.panel_list, parent, false);
        TextView title = v.findViewById(R.id.list_title);
        title.setText("Bookmarks");
        Button addBtn = v.findViewById(R.id.list_action_primary);
        addBtn.setText("+ Current");
        Button exportBtn = v.findViewById(R.id.list_action_secondary);
        exportBtn.setVisibility(View.VISIBLE);
        exportBtn.setText("Export");
        EditText search = v.findViewById(R.id.list_search);
        TextView empty = v.findViewById(R.id.list_empty);
        RecyclerView rv = v.findViewById(R.id.list_recycler);
        rv.setLayoutManager(new LinearLayoutManager(context));

        Runnable refresh = () -> {
            List<BookmarkManager.BookmarkItem> data = bookmarkManager.getAll(search.getText().toString());
            empty.setVisibility(data.isEmpty() ? View.VISIBLE : View.GONE);
            rv.setAdapter(new SimpleListAdapter<>(data,
                    item -> item.title,
                    item -> item.url,
                    item -> item.folder,
                    false,
                    item -> callbacks.onOpenUrl(item.url),
                    null,
                    item -> {
                        bookmarkManager.removeBookmark(item.id);
                        search.setText(search.getText().toString());
                    }));
        };
        refresh.run();
        watchSearch(search, refresh);

        addBtn.setOnClickListener(x -> {
            BrowserTab cur = tabManager.getCurrentTab();
            if (cur == null) return;
            bookmarkManager.addBookmark(cur.title, cur.url, "General");
            Toast.makeText(context, "Bookmark saved", Toast.LENGTH_SHORT).show();
            refresh.run();
        });
        exportBtn.setOnClickListener(x -> {
            try {
                String json = bookmarkManager.exportAsJson();
                File f = new File(downloadManager.getExportsDir(), "zuki_bookmarks.json");
                try (java.io.FileOutputStream fos = new java.io.FileOutputStream(f)) {
                    fos.write(json.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                }
                downloadManager.shareFile(context, f, "application/json");
            } catch (Exception e) {
                Toast.makeText(context, "Export failed", Toast.LENGTH_SHORT).show();
            }
        });
        v.findViewById(R.id.list_close).setOnClickListener(x -> callbacks.onClosePanel());
        return v;
    }

    // ==================== HISTORY ====================
    public View buildHistoryView(ViewGroup parent) {
        View v = LayoutInflater.from(context).inflate(R.layout.panel_list, parent, false);
        ((TextView) v.findViewById(R.id.list_title)).setText("History");
        Button clearBtn = v.findViewById(R.id.list_action_primary);
        clearBtn.setText("Clear All");
        clearBtn.setTextColor(context.getColor(R.color.zuki_error));
        EditText search = v.findViewById(R.id.list_search);
        TextView empty = v.findViewById(R.id.list_empty);
        RecyclerView rv = v.findViewById(R.id.list_recycler);
        rv.setLayoutManager(new LinearLayoutManager(context));
        SimpleDateFormat fmt = new SimpleDateFormat("MMM d, HH:mm", Locale.US);

        Runnable refresh = () -> {
            List<HistoryManager.HistoryItem> data = historyManager.getAll(search.getText().toString());
            empty.setVisibility(data.isEmpty() ? View.VISIBLE : View.GONE);
            rv.setAdapter(new SimpleListAdapter<>(data,
                    item -> item.title,
                    item -> item.url,
                    item -> fmt.format(new Date(item.visitedAt)),
                    false,
                    item -> callbacks.onOpenUrl(item.url),
                    null,
                    item -> {
                        historyManager.deleteItem(item.id);
                        search.setText(search.getText().toString());
                    }));
        };
        refresh.run();
        watchSearch(search, refresh);

        clearBtn.setOnClickListener(x -> new AlertDialog.Builder(context)
                .setTitle("Clear browsing history?")
                .setPositiveButton("Clear", (d, w) -> {
                    historyManager.clearAll();
                    refresh.run();
                })
                .setNegativeButton("Cancel", null)
                .show());
        v.findViewById(R.id.list_close).setOnClickListener(x -> callbacks.onClosePanel());
        return v;
    }

    // ==================== DOWNLOADS ====================
    public View buildDownloadsView(ViewGroup parent) {
        View v = LayoutInflater.from(context).inflate(R.layout.panel_list, parent, false);
        ((TextView) v.findViewById(R.id.list_title)).setText("Downloads");
        v.findViewById(R.id.list_action_primary).setVisibility(View.GONE);
        v.findViewById(R.id.list_search).setVisibility(View.GONE);
        TextView empty = v.findViewById(R.id.list_empty);
        RecyclerView rv = v.findViewById(R.id.list_recycler);
        rv.setLayoutManager(new LinearLayoutManager(context));

        Runnable refresh = () -> {
            List<DownloadManager.DownloadItem> data = downloadManager.getAll();
            empty.setVisibility(data.isEmpty() ? View.VISIBLE : View.GONE);
            rv.setAdapter(new SimpleListAdapter<>(data,
                    item -> item.filename,
                    item -> item.url,
                    item -> item.status + " • " + DownloadManager.formatSize(Math.max(item.downloadedBytes, item.fileSize)),
                    true,
                    item -> {
                        if (item.localPath != null) {
                            downloadManager.shareFile(context, new File(item.localPath), item.mimeType);
                        }
                    },
                    item -> {
                        if (item.localPath != null) {
                            downloadManager.shareFile(context, new File(item.localPath), item.mimeType);
                        }
                    },
                    item -> {
                        downloadManager.deleteDownload(item);
                        v.post(() -> {});
                        refreshDownloads(rv, empty);
                    }));
        };
        refresh.run();
        downloadManager.setListener(() -> refreshDownloads(rv, empty));
        v.findViewById(R.id.list_close).setOnClickListener(x -> callbacks.onClosePanel());
        return v;
    }

    private void refreshDownloads(RecyclerView rv, TextView empty) {
        List<DownloadManager.DownloadItem> data = downloadManager.getAll();
        empty.setVisibility(data.isEmpty() ? View.VISIBLE : View.GONE);
        rv.setAdapter(new SimpleListAdapter<>(data,
                item -> item.filename,
                item -> item.url,
                item -> item.status + " • " + DownloadManager.formatSize(Math.max(item.downloadedBytes, item.fileSize)),
                true,
                item -> { if (item.localPath != null) downloadManager.shareFile(context, new File(item.localPath), item.mimeType); },
                item -> { if (item.localPath != null) downloadManager.shareFile(context, new File(item.localPath), item.mimeType); },
                item -> {
                    downloadManager.deleteDownload(item);
                    refreshDownloads(rv, empty);
                }));
    }

    // ==================== SITE PERMISSIONS MANAGER ====================
    public View buildSitePermissionsView(ViewGroup parent) {
        View v = LayoutInflater.from(context).inflate(R.layout.panel_list, parent, false);
        ((TextView) v.findViewById(R.id.list_title)).setText("Site Permissions");
        Button addCurrent = v.findViewById(R.id.list_action_primary);
        addCurrent.setText("+ Current");
        v.findViewById(R.id.list_search).setVisibility(View.GONE);
        TextView empty = v.findViewById(R.id.list_empty);
        RecyclerView rv = v.findViewById(R.id.list_recycler);
        rv.setLayoutManager(new LinearLayoutManager(context));

        Runnable refresh = () -> {
            List<StorageManager.SiteSettingItem> data = storage.getAllSiteSettings();
            empty.setVisibility(data.isEmpty() ? View.VISIBLE : View.GONE);
            rv.setAdapter(new SimpleListAdapter<>(data,
                    item -> item.host,
                    item -> "JS: " + (item.jsEnabled ? "Allowed" : "Blocked") + "  •  Pop-ups: " + (item.popupsAllowed ? "Allowed" : "Blocked"),
                    item -> "Tap to edit",
                    false,
                    item -> showSiteEditDialog(item.host, item.jsEnabled, item.popupsAllowed, () -> buildAndRefreshSites(rv, empty)),
                    null,
                    item -> {
                        storage.deleteSiteSetting(item.host);
                        buildAndRefreshSites(rv, empty);
                    }));
        };
        refresh.run();
        addCurrent.setOnClickListener(x -> {
            BrowserTab t = tabManager.getCurrentTab();
            String host = t != null ? BrowserManager.getHost(t.url) : "";
            if (host.isEmpty()) {
                Toast.makeText(context, "Open a website first", Toast.LENGTH_SHORT).show();
                return;
            }
            showSiteEditDialog(host,
                    storage.isJsEnabledForHost(host, settings.isJsEnabledDefault()),
                    storage.arePopupsAllowedForHost(host),
                    refresh);
        });
        v.findViewById(R.id.list_close).setOnClickListener(x -> callbacks.onClosePanel());
        return v;
    }

    private void buildAndRefreshSites(RecyclerView rv, TextView empty) {
        List<StorageManager.SiteSettingItem> data = storage.getAllSiteSettings();
        empty.setVisibility(data.isEmpty() ? View.VISIBLE : View.GONE);
        rv.setAdapter(new SimpleListAdapter<>(data,
                item -> item.host,
                item -> "JS: " + (item.jsEnabled ? "Allowed" : "Blocked") + "  •  Pop-ups: " + (item.popupsAllowed ? "Allowed" : "Blocked"),
                item -> "Tap to edit",
                false,
                item -> showSiteEditDialog(item.host, item.jsEnabled, item.popupsAllowed, () -> buildAndRefreshSites(rv, empty)),
                null,
                item -> {
                    storage.deleteSiteSetting(item.host);
                    buildAndRefreshSites(rv, empty);
                }));
    }

    private void showSiteEditDialog(String host, boolean js, boolean popups, Runnable after) {
        boolean[] checks = {js, popups};
        String[] labels = {"JavaScript Enabled", "Allow Pop-ups"};
        new AlertDialog.Builder(context)
                .setTitle(host)
                .setMultiChoiceItems(labels, checks, (d, i, val) -> checks[i] = val)
                .setPositiveButton("Save", (d, w) -> {
                    storage.setJsEnabledForHost(host, checks[0]);
                    storage.setPopupsAllowedForHost(host, checks[1]);
                    after.run();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    // ==================== SETTINGS & PRIVACY ====================
    public View buildSettingsView(ViewGroup parent) {
        View v = LayoutInflater.from(context).inflate(R.layout.panel_settings, parent, false);
        v.findViewById(R.id.settings_btn_close).setOnClickListener(x -> callbacks.onClosePanel());
        LinearLayout content = v.findViewById(R.id.settings_content);

        addSectionHeader(content, "GENERAL & NAVIGATION");
        addActionRow(content, "Search Engine", settings.getSearchEngine(), () -> {
            String[] engines = {SettingsManager.ENGINE_GOOGLE, SettingsManager.ENGINE_DUCKDUCKGO,
                    SettingsManager.ENGINE_BING, SettingsManager.ENGINE_BRAVE, SettingsManager.ENGINE_ECOSIA};
            new AlertDialog.Builder(context)
                    .setTitle("Default Search Engine")
                    .setItems(engines, (d, i) -> {
                        settings.setSearchEngine(engines[i]);
                        Toast.makeText(context, "Search engine: " + engines[i], Toast.LENGTH_SHORT).show();
                    })
                    .show();
        });
        addActionRow(content, "Custom Homepage", settings.getHomepage(), () -> {
            EditText et = new EditText(context);
            et.setText(settings.getHomepage());
            et.setTextColor(context.getColor(R.color.zuki_text_primary));
            et.setPadding(48, 32, 48, 32);
            new AlertDialog.Builder(context)
                    .setTitle("Set Homepage (zuki://home for default)")
                    .setView(et)
                    .setPositiveButton("Save", (d, w) -> settings.setHomepage(et.getText().toString()))
                    .setNegativeButton("Cancel", null)
                    .show();
        });
        addToggleRow(content, "Force Dark CSS on Websites", "Applies smart dark inversion globally",
                settings.isForceDarkWeb(), settings::setForceDarkWeb);
        addToggleRow(content, "Default Desktop Mode", "Use desktop layout for new tabs",
                settings.isDesktopDefault(), settings::setDesktopDefault);

        addSectionHeader(content, "PRIVACY & SECURITY");
        addToggleRow(content, "Tracking Protection", "Block common ad & analytics domains",
                settings.isTrackingProtectionEnabled(), settings::setTrackingProtectionEnabled);
        addToggleRow(content, "Pop-up Blocker", "Prevent unsolicited new windows",
                settings.isPopupBlockerEnabled(), settings::setPopupBlockerEnabled);
        addToggleRow(content, "Do Not Track (DNT)", "Send DNT: 1 and Sec-GPC: 1 headers",
                settings.isDoNotTrackEnabled(), settings::setDoNotTrackEnabled);
        addToggleRow(content, "JavaScript Enabled (Default)", "Override individually per site",
                settings.isJsEnabledDefault(), settings::setJsEnabledDefault);
        addToggleRow(content, "Third-Party Cookies", "Allow cross-site cookies",
                settings.areThirdPartyCookiesEnabled(), settings::setThirdPartyCookiesEnabled);

        addSectionHeader(content, "TOOLBAR CUSTOMIZATION");
        addToggleRow(content, "Show Floating DevTools Button", "Quick </> access over webpages",
                settings.isShowDevtoolsFab(), val -> {
                    settings.setShowDevtoolsFab(val);
                    callbacks.onToolbarSettingsChanged();
                });
        addToggleRow(content, "Show Home Button", "Display Home icon in bottom bar",
                settings.isShowHomeButton(), val -> {
                    settings.setShowHomeButton(val);
                    callbacks.onToolbarSettingsChanged();
                });
        addToggleRow(content, "Show Plugins Shortcut", "Display Plugins icon in bottom bar",
                settings.isShowPluginsButton(), val -> {
                    settings.setShowPluginsButton(val);
                    callbacks.onToolbarSettingsChanged();
                });

        addSectionHeader(content, "DATA & COOKIES");
        addActionRow(content, "Clear All Cookies", "Remove stored website cookies", () -> {
            cookieManager.clearAllCookies();
            Toast.makeText(context, "All cookies cleared", Toast.LENGTH_SHORT).show();
        });
        addActionRow(content, "Clear Browsing Data", "Clear history, cache, and cookies", () ->
                new AlertDialog.Builder(context)
                        .setTitle("Clear all browsing data?")
                        .setMessage("This removes browsing history, cache, and cookies. Bookmarks and plugins stay safe.")
                        .setPositiveButton("Clear Now", (d, w) -> callbacks.onClearBrowsingData())
                        .setNegativeButton("Cancel", null)
                        .show());

        return v;
    }

    private void addSectionHeader(LinearLayout parent, String title) {
        TextView tv = new TextView(context);
        tv.setText(title);
        tv.setTextSize(10);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setTextColor(context.getColor(R.color.zuki_accent));
        tv.setPadding(dp(4), dp(14), 0, dp(6));
        parent.addView(tv);
    }

    private void addToggleRow(LinearLayout parent, String title, String sub, boolean checked, BoolConsumer onChange) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setBackgroundResource(R.drawable.bg_card);
        row.setPadding(dp(14), dp(10), dp(10), dp(10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(8);
        row.setLayoutParams(lp);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);

        LinearLayout texts = new LinearLayout(context);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView t = new TextView(context);
        t.setText(title);
        t.setTextColor(context.getColor(R.color.zuki_text_primary));
        t.setTextSize(14);
        t.setTypeface(null, Typeface.BOLD);
        TextView s = new TextView(context);
        s.setText(sub);
        s.setTextColor(context.getColor(R.color.zuki_text_secondary));
        s.setTextSize(11);
        texts.addView(t);
        texts.addView(s);

        Switch sw = new Switch(context);
        sw.setChecked(checked);
        sw.setMinimumHeight(dp(48));
        sw.setOnCheckedChangeListener((btn, isChecked) -> onChange.accept(isChecked));
        row.addView(texts);
        row.addView(sw);
        parent.addView(row);
    }

    private void addActionRow(LinearLayout parent, String title, String sub, Runnable onClick) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setBackgroundResource(R.drawable.bg_card);
        row.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(8);
        row.setLayoutParams(lp);

        TextView t = new TextView(context);
        t.setText(title);
        t.setTextColor(context.getColor(R.color.zuki_text_primary));
        t.setTextSize(14);
        t.setTypeface(null, Typeface.BOLD);
        TextView s = new TextView(context);
        s.setText(sub);
        s.setTextColor(context.getColor(R.color.zuki_text_secondary));
        s.setTextSize(12);
        row.addView(t);
        row.addView(s);
        row.setOnClickListener(v -> onClick.run());
        parent.addView(row);
    }

    private interface BoolConsumer { void accept(boolean v); }

    private void watchSearch(EditText et, Runnable onChanged) {
        et.addTextChangedListener(new ListSearchWatcher(onChanged));
    }

    public static final class ListSearchWatcher implements TextWatcher {
        private final Runnable onChanged;
        public ListSearchWatcher(Runnable onChanged) { this.onChanged = onChanged; }
        @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
        @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
        @Override public void afterTextChanged(Editable s) { onChanged.run(); }
    }

    private interface StrFn<T> { String apply(T t); }
    private interface ItemFn<T> { void accept(T t); }

    private static class SimpleListVH extends RecyclerView.ViewHolder {
        TextView title, sub, meta;
        ImageButton action, delete;
        SimpleListVH(@NonNull View v) {
            super(v);
            title = v.findViewById(R.id.row_title);
            sub = v.findViewById(R.id.row_subtitle);
            meta = v.findViewById(R.id.row_meta);
            action = v.findViewById(R.id.row_action);
            delete = v.findViewById(R.id.row_delete);
        }
    }

    private class SimpleListAdapter<T> extends RecyclerView.Adapter<SimpleListVH> {
        private final List<T> items;
        private final StrFn<T> titleFn, subFn, metaFn;
        private final boolean showShare;
        private final ItemFn<T> onClick, onShare, onDelete;

        SimpleListAdapter(List<T> items, StrFn<T> titleFn, StrFn<T> subFn, StrFn<T> metaFn,
                          boolean showShare, ItemFn<T> onClick, ItemFn<T> onShare, ItemFn<T> onDelete) {
            this.items = items;
            this.titleFn = titleFn;
            this.subFn = subFn;
            this.metaFn = metaFn;
            this.showShare = showShare;
            this.onClick = onClick;
            this.onShare = onShare;
            this.onDelete = onDelete;
        }

        @NonNull @Override
        public SimpleListVH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new SimpleListVH(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_list_row, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull SimpleListVH h, int pos) {
            T item = items.get(pos);
            h.title.setText(titleFn.apply(item));
            h.sub.setText(subFn.apply(item));
            String m = metaFn.apply(item);
            h.meta.setVisibility(m == null || m.isEmpty() ? View.GONE : View.VISIBLE);
            h.meta.setText(m);
            h.itemView.setOnClickListener(v -> onClick.accept(item));
            if (showShare && onShare != null) {
                h.action.setVisibility(View.VISIBLE);
                h.action.setOnClickListener(v -> onShare.accept(item));
            } else {
                h.action.setVisibility(View.GONE);
            }
            h.delete.setOnClickListener(v -> onDelete.accept(item));
        }

        @Override public int getItemCount() { return items.size(); }
    }

    private int dp(int v) {
        return Math.round(v * context.getResources().getDisplayMetrics().density);
    }
}
