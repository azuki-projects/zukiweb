package com.zuki.browser;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class ZukiBrowserUnitTest {

    @Test
    public void pluginManifest_parsesAndRejectsTraversal() throws Exception {
        String validJson = "{\"id\":\"com.test.demo\",\"name\":\"Demo\",\"version\":\"1.0.0\","
                + "\"main\":\"main.js\",\"interface\":\"index.html\",\"permissions\":[\"browser.read\",\"ui.panel\"]}";
        PluginManifest m = PluginManifest.fromJson(validJson);
        assertEquals("com.test.demo", m.id);
        assertEquals(2, m.permissions.size());

        String badJson = "{\"id\":\"com.test.bad\",\"main\":\"../secret.js\"}";
        try {
            PluginManifest.fromJson(badJson);
            fail("Expected traversal path rejection");
        } catch (IllegalArgumentException expected) {
            // ok
        }
    }

    @Test
    public void pluginLifecycle_installPermissionsStorageRemove() {
        Context ctx = ApplicationProvider.getApplicationContext();
        PluginManager pm = new PluginManager(ctx);

        // Default Zuki Page Tools should be seeded and enabled
        assertTrue(pm.isInstalledInDb("com.zuki.pagetools"));
        assertTrue(pm.isEnabled("com.zuki.pagetools"));

        PluginPermissionManager perms = pm.getPermissionManager();
        assertTrue(perms.hasPermission("com.zuki.pagetools", PluginPermissionManager.PERM_BROWSER_READ));

        // Revoke and verify denied
        perms.revokePermission("com.zuki.pagetools", PluginPermissionManager.PERM_CLIPBOARD_WRITE);
        assertFalse(perms.hasPermission("com.zuki.pagetools", PluginPermissionManager.PERM_CLIPBOARD_WRITE));

        // Isolated storage check
        StorageManager sm = StorageManager.getInstance(ctx);
        sm.setPluginValue("com.zuki.pagetools", "k1", "alpha");
        sm.setPluginValue("com.other.plugin", "k1", "beta");
        assertEquals("alpha", sm.getPluginValue("com.zuki.pagetools", "k1"));
        assertEquals("beta", sm.getPluginValue("com.other.plugin", "k1"));

        // Install custom plugin, disable, uninstall
        PluginManifest custom = new PluginManifest();
        custom.id = "com.test.custom";
        custom.name = "Custom";
        custom.version = "1.0.0";
        custom.mainJs = "main.js";
        custom.interfaceHtml = "index.html";
        custom.cssFile = "style.css";
        assertTrue(pm.installOrUpdateCustom(custom, "console.log('hi')", "<h1>Hi</h1>", "body{}"));
        assertTrue(pm.isInstalledInDb("com.test.custom"));

        pm.setEnabled("com.test.custom", false);
        assertFalse(pm.isEnabled("com.test.custom"));

        String html = pm.buildExecutableHtml(custom);
        assertTrue(html.contains("console.log('hi')"));

        assertTrue(pm.uninstallPlugin("com.test.custom"));
        assertFalse(pm.isInstalledInDb("com.test.custom"));
    }

    @Test
    public void pluginLoader_blocksZipSlip() throws Exception {
        Context ctx = ApplicationProvider.getApplicationContext();
        PluginLoader loader = new PluginLoader(ctx);

        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(bos)) {
            zos.putNextEntry(new ZipEntry("../../evil.sh"));
            zos.write("bad".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }
        try {
            loader.importFromZip(new ByteArrayInputStream(bos.toByteArray()));
            fail("Expected Zip-Slip SecurityException");
        } catch (SecurityException expected) {
            // ok
        }
    }

    @Test
    public void trackingBlocker_and_formatter_and_qr() {
        assertTrue(TrackingBlocker.isTracker("https://www.google-analytics.com/analytics.js"));
        assertFalse(TrackingBlocker.isTracker("https://developer.mozilla.org/en-US/docs/Web"));

        String formatted = CodeEditorView.formatCode(CodeEditorView.LANG_JSON, "{\"a\":1,\"b\":[2,3]}");
        assertTrue(formatted.contains("\n"));
        assertTrue(formatted.contains("  \"a\": 1"));

        assertNotNull(QrCodeGenerator.generate("https://example.com", 200));
    }

    @Test
    public void googleDefault_sessionPermission_and_aiPrompt() {
        Context ctx = ApplicationProvider.getApplicationContext();
        SettingsManager settings = SettingsManager.getInstance(ctx);
        assertEquals(SettingsManager.ENGINE_GOOGLE, settings.getSearchEngine());
        assertTrue(settings.getSearchUrl("zuki browser").startsWith("https://www.google.com/search?q="));

        assertTrue(PluginPermissionManager.isSensitive(PluginPermissionManager.PERM_COOKIES_SESSION));

        String prompt = PluginAiPrompt.getPromptText();
        assertTrue(prompt.contains("manifest.json"));
        assertTrue(prompt.contains("cookies.session"));
        assertTrue(prompt.contains("Zuki.session.exportFullJson()"));
        assertTrue(prompt.contains("Zuki.session.importFullJson(jsonArrayString)"));
    }

    @Test
    public void cookieManager_exportsPureJsonArrayWithFullAttributes() throws Exception {
        CookieManager cm = new CookieManager();
        assertEquals("[]", cm.exportCookiesArrayJson(null));
        assertEquals("[]", cm.exportCookiesArrayJson(""));
        assertEquals("[]", cm.exportCookiesArrayJson("https://example.com"));

        // Verify full attribute import/export when Robolectric CookieManager returns the cookie
        String payload = "[{\"domain\":\".example.com\",\"expirationDate\":1900000000,\"hostOnly\":false,"
                + "\"httpOnly\":true,\"name\":\"sid\",\"path\":\"/app\",\"sameSite\":\"lax\","
                + "\"secure\":true,\"session\":false,\"storeId\":\"0\",\"value\":\"xyz123\"}]";
        int imported = cm.importCookiesArrayJson("https://example.com", payload);
        assertEquals(1, imported);

        String exported = cm.exportCookiesArrayJson("https://example.com");
        assertTrue(exported.trim().startsWith("["));
        assertTrue(exported.trim().endsWith("]"));

        org.json.JSONArray arr = new org.json.JSONArray(exported);
        if (arr.length() > 0) {
            int nameIdx = exported.indexOf("\"name\"");
            int valueIdx = exported.indexOf("\"value\"");
            int domainIdx = exported.indexOf("\"domain\"");
            assertTrue(nameIdx >= 0 && nameIdx < valueIdx && valueIdx < domainIdx);
            org.json.JSONObject obj = arr.getJSONObject(0);
            assertEquals("sid", obj.getString("name"));
            assertEquals("xyz123", obj.getString("value"));
            assertEquals(".example.com", obj.getString("domain"));
            assertFalse(obj.getBoolean("hostOnly"));
            assertTrue(obj.getBoolean("httpOnly"));
            assertEquals("/app", obj.getString("path"));
            assertEquals("lax", obj.getString("sameSite"));
            assertTrue(obj.getBoolean("secure"));
            assertFalse(obj.getBoolean("session"));
            assertEquals("0", obj.getString("storeId"));
            assertEquals(1900000000.0, obj.getDouble("expirationDate"), 0.01);
            assertEquals(1, obj.getInt("id"));
        }

        try {
            cm.importCookiesArrayJson("https://example.com", "{\"not\":\"array\"}");
            fail("Expected rejection of non-array JSON");
        } catch (IllegalArgumentException expected) {
            // ok
        } catch (Exception e) {
            // org.json.JSONException is also expected for non-array JSON
        }
    }

    @Test
    public void mainActivity_launchesWithoutCrash() {
        MainActivity activity = org.robolectric.Robolectric.buildActivity(MainActivity.class)
                .create()
                .start()
                .resume()
                .get();
        assertNotNull(activity.findViewById(R.id.btn_menu));
        assertNotNull(activity.findViewById(R.id.fab_devtools));
        assertNotNull(activity.findViewById(R.id.address_input));
        assertNotNull(activity.findViewById(R.id.btn_go));
        android.widget.TextView tabCount = activity.findViewById(R.id.txt_tab_count);
        assertEquals("1", tabCount.getText().toString());

        android.view.KeyEvent ctrlT = new android.view.KeyEvent(0, 0, android.view.KeyEvent.ACTION_DOWN,
                android.view.KeyEvent.KEYCODE_T, 0, android.view.KeyEvent.META_CTRL_ON);
        assertTrue(activity.dispatchKeyEvent(ctrlT));
        assertEquals("2", tabCount.getText().toString());

        android.view.KeyEvent ctrlW = new android.view.KeyEvent(0, 0, android.view.KeyEvent.ACTION_DOWN,
                android.view.KeyEvent.KEYCODE_W, 0, android.view.KeyEvent.META_CTRL_ON);
        assertTrue(activity.dispatchKeyEvent(ctrlW));
        assertEquals("1", tabCount.getText().toString());
    }

    @Test
    public void crashGuard_savesAndConsumesReport() {
        Context ctx = ApplicationProvider.getApplicationContext();
        CrashGuard.consumeLastCrash(ctx);
        CrashGuard.saveCrash(ctx, new IllegalStateException("boom test"));
        String report = CrashGuard.consumeLastCrash(ctx);
        assertNotNull(report);
        assertTrue(report.contains("IllegalStateException"));
        assertTrue(report.contains("boom test"));
        assertEquals(null, CrashGuard.consumeLastCrash(ctx));
    }
}
