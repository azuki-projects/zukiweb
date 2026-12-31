package com.zuki.browser;

import android.content.Context;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * UI controller for the Installed Plugins Manager and Extension Marketplace.
 */
public class PluginsPanelController {
    private final Context context;
    private final PluginManager pluginManager;
    private final DownloadManager downloadManager;
    private final PluginPanelCallbacks callbacks;

    private View rootView;
    private RecyclerView recycler;
    private LinearLayout filterSection;
    private LinearLayout categoryRow;
    private boolean showMarketplace = false;
    private String searchQuery = "";
    private String selectedCategory = "All";

    public interface PluginPanelCallbacks {
        void onClosePlugins();
        void onOpenPluginPanel(PluginManifest manifest);
        void onRequestImportZip();
        void onOpenPluginWizard();
    }

    public PluginsPanelController(Context context,
                                  PluginManager pluginManager,
                                  DownloadManager downloadManager,
                                  PluginPanelCallbacks callbacks) {
        this.context = context;
        this.pluginManager = pluginManager;
        this.downloadManager = downloadManager;
        this.callbacks = callbacks;
    }

    public View buildView(ViewGroup parent) {
        rootView = LayoutInflater.from(context).inflate(R.layout.panel_plugins, parent, false);
        recycler = rootView.findViewById(R.id.plugins_recycler);
        recycler.setLayoutManager(new LinearLayoutManager(context));
        filterSection = rootView.findViewById(R.id.marketplace_filters);
        categoryRow = rootView.findViewById(R.id.category_chip_row);

        rootView.findViewById(R.id.plugins_btn_close).setOnClickListener(v -> callbacks.onClosePlugins());
        rootView.findViewById(R.id.btn_copy_ai_prompt).setOnClickListener(v -> showAiPromptDialog());
        rootView.findViewById(R.id.btn_import_plugin_zip).setOnClickListener(v -> callbacks.onRequestImportZip());
        rootView.findViewById(R.id.btn_create_plugin).setOnClickListener(v -> callbacks.onOpenPluginWizard());

        Button tabInstalled = rootView.findViewById(R.id.btn_tab_installed);
        Button tabMarket = rootView.findViewById(R.id.btn_tab_marketplace);
        tabInstalled.setOnClickListener(v -> {
            showMarketplace = false;
            refresh();
        });
        tabMarket.setOnClickListener(v -> {
            showMarketplace = true;
            refresh();
        });

        EditText search = rootView.findViewById(R.id.plugin_search_input);
        search.addTextChangedListener(new PluginSearchWatcher(this));

        buildCategoryChips();
        refresh();
        return rootView;
    }

    public static final class PluginSearchWatcher implements TextWatcher {
        private final PluginsPanelController owner;
        public PluginSearchWatcher(PluginsPanelController owner) { this.owner = owner; }
        @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
        @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
        @Override public void afterTextChanged(Editable s) {
            owner.searchQuery = s.toString();
            owner.refreshList();
        }
    }

    private void buildCategoryChips() {
        categoryRow.removeAllViews();
        String[] cats = {"All", "Utilities", "Developer", "Appearance", "Productivity"};
        for (String c : cats) {
            Button b = new Button(context);
            b.setText(c);
            b.setAllCaps(false);
            b.setTextSize(11);
            boolean active = c.equals(selectedCategory);
            b.setTextColor(context.getColor(active ? R.color.zuki_accent : R.color.zuki_text_secondary));
            b.setBackgroundResource(active ? R.drawable.bg_badge_accent : R.drawable.bg_card_elevated);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(36));
            lp.rightMargin = dp(6);
            b.setLayoutParams(lp);
            b.setOnClickListener(v -> {
                selectedCategory = c;
                buildCategoryChips();
                refreshList();
            });
            categoryRow.addView(b);
        }
    }

    public void refresh() {
        if (rootView == null) return;
        filterSection.setVisibility(showMarketplace ? View.VISIBLE : View.GONE);
        Button tabInstalled = rootView.findViewById(R.id.btn_tab_installed);
        Button tabMarket = rootView.findViewById(R.id.btn_tab_marketplace);
        tabInstalled.setBackgroundResource(showMarketplace ? R.drawable.bg_btn_chip : R.drawable.bg_btn_primary);
        tabInstalled.setTextColor(context.getColor(showMarketplace ? R.color.zuki_text_primary : R.color.zuki_accent_text));
        tabMarket.setBackgroundResource(showMarketplace ? R.drawable.bg_btn_primary : R.drawable.bg_btn_chip);
        tabMarket.setTextColor(context.getColor(showMarketplace ? R.color.zuki_accent_text : R.color.zuki_text_primary));
        refreshList();
    }

    private void refreshList() {
        List<PluginManager.PluginRecord> data = showMarketplace
                ? pluginManager.getMarketplacePlugins(searchQuery, selectedCategory)
                : pluginManager.getInstalledPlugins();
        recycler.setAdapter(new PluginAdapter(data));
    }

    private void showPermissionsDialog(PluginManifest manifest) {
        PluginPermissionManager pm = pluginManager.getPermissionManager();
        Set<String> granted = pm.getGrantedPermissions(manifest.id);
        String[] perms = manifest.permissions.toArray(new String[0]);
        if (perms.length == 0) {
            Toast.makeText(context, "This plugin requests no special permissions.", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] labels = new String[perms.length];
        boolean[] checked = new boolean[perms.length];
        for (int i = 0; i < perms.length; i++) {
            labels[i] = perms[i] + "\n" + PluginPermissionManager.describePermission(perms[i]);
            checked[i] = granted.contains(perms[i]);
        }
        new AlertDialog.Builder(context)
                .setTitle("Permissions: " + manifest.name)
                .setMultiChoiceItems(labels, checked, (d, which, isChecked) -> checked[which] = isChecked)
                .setPositiveButton("Save", (d, w) -> {
                    List<String> updated = new ArrayList<>();
                    for (int i = 0; i < perms.length; i++) {
                        if (checked[i]) updated.add(perms[i]);
                    }
                    pm.setGrantedPermissions(manifest.id, updated);
                    Toast.makeText(context, "Permissions updated", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showAiPromptDialog() {
        String promptText = PluginAiPrompt.getPromptText();
        android.widget.ScrollView sv = new android.widget.ScrollView(context);
        TextView tv = new TextView(context);
        tv.setText(promptText);
        tv.setTextSize(11);
        tv.setTypeface(android.graphics.Typeface.MONOSPACE);
        tv.setTextColor(context.getColor(R.color.zuki_text_primary));
        tv.setTextIsSelectable(true);
        tv.setPadding(dp(16), dp(12), dp(16), dp(12));
        sv.addView(tv);

        new AlertDialog.Builder(context)
                .setTitle("AI Plugin ZIP Prompt")
                .setMessage("Copy and paste this text into any AI to generate a ready-to-import Zuki plugin ZIP.")
                .setView(sv)
                .setPositiveButton("Copy Text", (d, w) -> {
                    android.content.ClipboardManager cm = (android.content.ClipboardManager)
                            context.getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) {
                        cm.setPrimaryClip(android.content.ClipData.newPlainText("Zuki AI Plugin Prompt", promptText));
                        Toast.makeText(context, "AI plugin prompt copied!", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNeutralButton("Share", (d, w) -> {
                    android.content.Intent share = new android.content.Intent(android.content.Intent.ACTION_SEND);
                    share.setType("text/plain");
                    share.putExtra(android.content.Intent.EXTRA_TEXT, promptText);
                    context.startActivity(android.content.Intent.createChooser(share, "Share AI Plugin Prompt"));
                })
                .setNegativeButton("Close", null)
                .show();
    }

    private class PluginAdapter extends RecyclerView.Adapter<PluginAdapter.VH> {
        private final List<PluginManager.PluginRecord> items;

        PluginAdapter(List<PluginManager.PluginRecord> items) {
            this.items = items;
        }

        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_plugin_card, parent, false);
            return new VH(v);
        }

        @Override
        public void onBindViewHolder(@NonNull VH h, int position) {
            PluginManager.PluginRecord rec = items.get(position);
            PluginManifest m = rec.manifest;
            h.icon.setText(m.icon == null || m.icon.isEmpty() ? "🧩" : m.icon);
            h.name.setText(m.name);
            h.meta.setText("v" + m.version + " • " + m.author + " • " + m.category);
            h.desc.setText(m.description);
            h.permsBadge.setText(m.permissions.size() + " permissions • " + m.id);

            if (rec.installed) {
                h.sw.setVisibility(View.VISIBLE);
                h.sw.setOnCheckedChangeListener(null);
                h.sw.setChecked(rec.enabled);
                h.sw.setOnCheckedChangeListener((btn, isChecked) -> {
                    pluginManager.setEnabled(m.id, isChecked);
                    h.btnPrimary.setEnabled(isChecked);
                });
                h.btnPrimary.setText("Open");
                h.btnPrimary.setEnabled(rec.enabled);
                h.btnPrimary.setOnClickListener(v -> callbacks.onOpenPluginPanel(m));
                h.btnPerms.setVisibility(View.VISIBLE);
                h.btnPerms.setOnClickListener(v -> showPermissionsDialog(m));
                h.btnExport.setVisibility(View.VISIBLE);
                h.btnExport.setOnClickListener(v -> {
                    try {
                        File zip = pluginManager.exportPluginZip(m.id, downloadManager.getExportsDir());
                        downloadManager.recordSavedFile(zip.getName(), "plugin:" + m.id, "application/zip", zip, "Plugin Export");
                        downloadManager.shareFile(context, zip, "application/zip");
                    } catch (Exception e) {
                        Toast.makeText(context, "Export failed: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                    }
                });
                h.btnRemove.setVisibility(View.VISIBLE);
                h.btnRemove.setOnClickListener(v -> new AlertDialog.Builder(context)
                        .setTitle("Uninstall " + m.name + "?")
                        .setMessage("Removes plugin files and clears its isolated storage.")
                        .setPositiveButton("Uninstall", (d, w) -> {
                            pluginManager.uninstallPlugin(m.id);
                            refreshList();
                            Toast.makeText(context, "Uninstalled " + m.name, Toast.LENGTH_SHORT).show();
                        })
                        .setNegativeButton("Cancel", null)
                        .show());
            } else {
                h.sw.setVisibility(View.GONE);
                h.btnPrimary.setText("Install");
                h.btnPrimary.setEnabled(true);
                h.btnPrimary.setOnClickListener(v -> {
                    if (pluginManager.installCatalogPlugin(m.id)) {
                        Toast.makeText(context, "Installed " + m.name, Toast.LENGTH_SHORT).show();
                        refreshList();
                    } else {
                        Toast.makeText(context, "Install failed", Toast.LENGTH_SHORT).show();
                    }
                });
                h.btnPerms.setVisibility(View.VISIBLE);
                h.btnPerms.setText("Perms");
                h.btnPerms.setOnClickListener(v -> {
                    StringBuilder sb = new StringBuilder();
                    for (String p : m.permissions) {
                        sb.append("• ").append(p).append(": ").append(PluginPermissionManager.describePermission(p)).append("\n");
                    }
                    new AlertDialog.Builder(context)
                            .setTitle("Requested Permissions")
                            .setMessage(sb.toString())
                            .setPositiveButton("OK", null)
                            .show();
                });
                h.btnExport.setVisibility(View.GONE);
                h.btnRemove.setVisibility(View.GONE);
            }
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        class VH extends RecyclerView.ViewHolder {
            TextView icon, name, meta, desc, permsBadge;
            Switch sw;
            Button btnPrimary, btnPerms, btnExport, btnRemove;

            VH(@NonNull View v) {
                super(v);
                icon = v.findViewById(R.id.plugin_icon);
                name = v.findViewById(R.id.plugin_name);
                meta = v.findViewById(R.id.plugin_meta);
                desc = v.findViewById(R.id.plugin_desc);
                permsBadge = v.findViewById(R.id.plugin_perms_badge);
                sw = v.findViewById(R.id.plugin_switch);
                btnPrimary = v.findViewById(R.id.plugin_btn_primary);
                btnPerms = v.findViewById(R.id.plugin_btn_perms);
                btnExport = v.findViewById(R.id.plugin_btn_export);
                btnRemove = v.findViewById(R.id.plugin_btn_remove);
            }
        }
    }

    private int dp(int v) {
        return Math.round(v * context.getResources().getDisplayMetrics().density);
    }
}
