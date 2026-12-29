package com.tarayici.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ContentValues;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.Toast;

import org.mozilla.geckoview.AllowOrDeny;
import org.mozilla.geckoview.ContentBlocking;
import org.mozilla.geckoview.GeckoResult;
import org.mozilla.geckoview.GeckoRuntime;
import org.mozilla.geckoview.GeckoRuntimeSettings;
import org.mozilla.geckoview.GeckoSession;
import org.mozilla.geckoview.GeckoSessionSettings;
import org.mozilla.geckoview.GeckoView;
import org.mozilla.geckoview.WebExtension;
import org.mozilla.geckoview.WebExtensionController;
import org.mozilla.geckoview.WebResponse;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MainActivity extends Activity {
    private static final String HOME = "https://duckduckgo.com/";
    private static final String UBLOCK = "https://addons.mozilla.org/firefox/downloads/latest/ublock-origin/latest.xpi";
    private static final Pattern AMO = Pattern.compile("^https://addons\\.mozilla\\.org/(?:[^/]+/)?(?:firefox|android)/addon/([^/?#]+)");

    private static GeckoRuntime runtime;

    private static final class Tab {
        GeckoSession session;
        String url = "", title = "";
        boolean priv, canBack;
    }

    private final List<Tab> tabs = new ArrayList<>();
    private final Map<String, WebExtension> extensions = new LinkedHashMap<>();
    private final Map<String, WebExtension.Action> actions = new LinkedHashMap<>();
    private Tab current;
    private Store store;
    private GeckoView view;
    private EditText address;
    private ProgressBar progress;
    private Button tabButton;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        store = new Store(this);
        if (runtime == null) {
            GeckoRuntimeSettings settings = new GeckoRuntimeSettings.Builder()
                    .contentBlocking(new ContentBlocking.Settings.Builder()
                            .antiTracking(ContentBlocking.AntiTracking.STRICT)
                            .enhancedTrackingProtectionLevel(ContentBlocking.EtpLevel.STRICT)
                            .build())
                    .build();
            runtime = GeckoRuntime.create(getApplicationContext(), settings);
        }
        buildUi();
        setUpExtensions();
        Uri link = getIntent().getData();
        newTab(link != null ? link.toString() : HOME, false);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent.getData() != null) newTab(intent.getData().toString(), false);
    }

    @Override
    protected void onDestroy() {
        view.releaseSession();
        for (Tab t : tabs) t.session.close();
        super.onDestroy();
    }

    // ---------- arayuz ----------

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true);

        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        address = new EditText(this);
        address.setSingleLine(true);
        address.setHint("Ara veya adres yaz");
        address.setSelectAllOnFocus(true);
        address.setImeOptions(EditorInfo.IME_ACTION_GO);
        address.setInputType(EditorInfo.TYPE_CLASS_TEXT | EditorInfo.TYPE_TEXT_VARIATION_URI);
        address.setOnEditorActionListener((v, id, e) -> { go(address.getText().toString()); return true; });
        bar.addView(address, new LinearLayout.LayoutParams(0, -2, 1));
        tabButton = button("1", v -> showTabs());
        bar.addView(tabButton);
        bar.addView(button("⋮", v -> showMenu()));
        root.addView(bar);

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        root.addView(progress, new LinearLayout.LayoutParams(-1, 8));
        view = new GeckoView(this);
        root.addView(view, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
    }

    private Button button(String text, View.OnClickListener onClick) {
        Button b = new Button(this);
        b.setText(text);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setOnClickListener(onClick);
        return b;
    }

    private void toast(String text) { Toast.makeText(this, text, Toast.LENGTH_LONG).show(); }

    private void choose(String title, List<String> labels, java.util.function.IntConsumer picked) {
        new AlertDialog.Builder(this).setTitle(title)
                .setItems(labels.toArray(new String[0]), (d, i) -> picked.accept(i))
                .setNegativeButton("Kapat", null).show();
    }

    private void go(String input) {
        String text = input.trim();
        if (text.isEmpty()) return;
        String url;
        if (text.contains("://") || text.startsWith("about:")) url = text;
        else if (text.contains(".") && !text.contains(" ")) url = "https://" + text;
        else url = HOME + "?q=" + Uri.encode(text);
        current.session.loadUri(url);
        ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(address.getWindowToken(), 0);
        address.clearFocus();
    }

    // ---------- sekmeler ----------

    private Tab createTab(boolean priv) {
        Tab tab = new Tab();
        tab.priv = priv;
        tab.session = new GeckoSession(new GeckoSessionSettings.Builder()
                .usePrivateMode(priv).useTrackingProtection(true).build());
        attach(tab);
        for (WebExtension e : extensions.values()) attachTabDelegate(tab, e);
        tabs.add(tab);
        return tab;
    }

    private void newTab(String url, boolean priv) {
        Tab tab = createTab(priv);
        tab.session.open(runtime);
        select(tab);
        tab.session.loadUri(url);
    }

    private void select(Tab tab) {
        if (current != null && current != tab) current.session.setActive(false);
        view.releaseSession();
        current = tab;
        view.setSession(tab.session);
        tab.session.setActive(true);
        runtime.getWebExtensionController().setTabActive(tab.session, true);
        address.setText(tab.url);
        progress.setVisibility(View.INVISIBLE);
        tabButton.setText(String.valueOf(tabs.size()));
    }

    private void closeTab(Tab tab) {
        int i = tabs.indexOf(tab);
        if (i < 0) return;
        tabs.remove(i);
        if (tab == current) { view.releaseSession(); current = null; }
        tab.session.close();
        if (tabs.isEmpty()) newTab(HOME, false);
        else if (current == null) select(tabs.get(Math.max(0, i - 1)));
        else tabButton.setText(String.valueOf(tabs.size()));
    }

    private void showTabs() {
        List<String> labels = new ArrayList<>();
        labels.add("+ Yeni sekme");
        labels.add("+ Yeni gizli sekme");
        for (Tab t : tabs) {
            labels.add((t == current ? "● " : "") + (t.priv ? "[Gizli] " : "") + (t.title.isEmpty() ? t.url : t.title));
        }
        choose("Sekmeler", labels, i -> {
            if (i < 2) newTab(HOME, i == 1);
            else select(tabs.get(i - 2));
        });
    }

    private void attach(Tab tab) {
        tab.session.setNavigationDelegate(new GeckoSession.NavigationDelegate() {
            @Override
            public void onLocationChange(GeckoSession s, String url, List<GeckoSession.PermissionDelegate.ContentPermission> perms, Boolean hasUserGesture) {
                tab.url = url == null ? "" : url;
                if (tab == current && !address.hasFocus()) address.setText(tab.url);
            }

            @Override
            public void onCanGoBack(GeckoSession s, boolean canGoBack) { tab.canBack = canGoBack; }

            @Override
            public GeckoResult<GeckoSession> onNewSession(GeckoSession s, String uri) {
                Tab child = createTab(tab.priv);
                // Gecko bu oturumu kendisi acar; acildiktan sonra ekrana bagla.
                view.post(() -> select(child));
                return GeckoResult.fromValue(child.session);
            }
        });
        tab.session.setProgressDelegate(new GeckoSession.ProgressDelegate() {
            @Override
            public void onProgressChange(GeckoSession s, int value) {
                if (tab != current) return;
                progress.setProgress(value);
                progress.setVisibility(value < 100 ? View.VISIBLE : View.INVISIBLE);
            }

            @Override
            public void onPageStop(GeckoSession s, boolean success) {
                if (success && !tab.priv && tab.url.startsWith("http")) store.add("gecmis", tab.title, tab.url);
            }
        });
        tab.session.setContentDelegate(new GeckoSession.ContentDelegate() {
            @Override
            public void onTitleChange(GeckoSession s, String title) { tab.title = title == null ? "" : title; }

            @Override
            public void onCloseRequest(GeckoSession s) { closeTab(tab); }

            @Override
            public void onExternalResponse(GeckoSession s, WebResponse response) { askDownload(response); }

            @Override
            public void onCrash(GeckoSession s) { reopen(tab); }

            @Override
            public void onKill(GeckoSession s) { reopen(tab); }
        });
    }

    private void reopen(Tab tab) {
        tab.session.open(runtime);
        if (!tab.url.isEmpty()) tab.session.loadUri(tab.url);
    }

    // ---------- indirme ----------

    private void askDownload(WebResponse response) {
        if (response.body == null) return;
        String name = Uri.parse(response.uri).getLastPathSegment();
        String header = response.headers.get("content-disposition");
        if (header == null) header = response.headers.get("Content-Disposition");
        if (header != null) {
            Matcher m = Pattern.compile("filename=\"?([^\";]+)").matcher(header);
            if (m.find()) name = m.group(1);
        }
        String file = (name == null || name.isEmpty()) ? "indirilen" : name.replaceAll("[\\\\/:*?\"<>|]", "_");
        new AlertDialog.Builder(this).setTitle("İndirilsin mi?").setMessage(file + "\n\n" + Uri.parse(response.uri).getHost())
                .setPositiveButton("İndir", (d, w) -> new Thread(() -> save(response, file)).start())
                .setNegativeButton("Vazgeç", null).show();
    }

    private void save(WebResponse response, String file) {
        Uri target = null;
        try (InputStream in = response.body) {
            ContentValues values = new ContentValues();
            values.put(MediaStore.Downloads.DISPLAY_NAME, file);
            values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
            values.put(MediaStore.Downloads.IS_PENDING, 1);
            target = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
            try (OutputStream out = getContentResolver().openOutputStream(target)) {
                byte[] buffer = new byte[65536];
                int n;
                while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
            }
            ContentValues done = new ContentValues();
            done.put(MediaStore.Downloads.IS_PENDING, 0);
            getContentResolver().update(target, done, null, null);
            runOnUiThread(() -> toast("İndirildi: " + file));
        } catch (Exception e) {
            if (target != null) getContentResolver().delete(target, null, null);
            runOnUiThread(() -> toast("İndirme başarısız: " + e.getMessage()));
        }
    }

    // ---------- menu ----------

    private void showMenu() {
        Map<String, Runnable> items = new LinkedHashMap<>();
        if (current.canBack) items.put("← Geri", () -> current.session.goBack());
        items.put("→ İleri", () -> current.session.goForward());
        items.put("⟳ Yenile", () -> current.session.reload());
        items.put("Ana sayfa", () -> current.session.loadUri(HOME));
        items.put("Yer imlerine ekle", () -> {
            store.add("yerimi", current.title, current.url);
            toast("Eklendi");
        });
        items.put("Yer imleri", () -> showList("Yer imleri", "yerimi"));
        items.put("Geçmiş", () -> showList("Geçmiş", "gecmis"));
        items.put("İndirilenler", () -> startActivity(new Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS)));
        Matcher amo = AMO.matcher(current.url);
        if (amo.find()) {
            String slug = amo.group(1);
            items.put("★ Bu eklentiyi kur", () -> install("https://addons.mozilla.org/firefox/downloads/latest/" + slug + "/latest.xpi"));
        }
        items.put("Eklenti mağazası", () -> current.session.loadUri("https://addons.mozilla.org/android/"));
        items.put("Reklam engelleyici kur (uBlock Origin)", () -> install(UBLOCK));
        items.put("Eklentilerim", this::showExtensions);
        List<String> labels = new ArrayList<>(items.keySet());
        List<Runnable> runs = new ArrayList<>(items.values());
        choose("Menü", labels, i -> runs.get(i).run());
    }

    private void showList(String title, String key) {
        List<Store.Item> items = store.list(key);
        List<String> labels = new ArrayList<>();
        for (Store.Item i : items) labels.add((i.title.isEmpty() ? i.url : i.title) + "\n" + i.url);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(title)
                .setItems(labels.toArray(new String[0]), (d, i) -> current.session.loadUri(items.get(i).url))
                .setPositiveButton("Tümünü sil", (d, w) -> store.clear(key))
                .setNegativeButton("Kapat", null).create();
        dialog.show();
        dialog.getListView().setOnItemLongClickListener((p, v, i, id) -> {
            store.remove(key, items.get(i).url);
            dialog.dismiss();
            toast("Silindi");
            return true;
        });
    }

    // ---------- eklentiler ----------

    private void setUpExtensions() {
        WebExtensionController controller = runtime.getWebExtensionController();
        controller.setPromptDelegate(new WebExtensionController.PromptDelegate() {
            @Override
            public GeckoResult<WebExtension.PermissionPromptResponse> onInstallPromptRequest(
                    WebExtension extension, String[] permissions, String[] origins, String[] data) {
                GeckoResult<WebExtension.PermissionPromptResponse> result = new GeckoResult<>();
                confirm(extension, "Kurulsun mu?", permissions, origins, data,
                        ok -> result.complete(new WebExtension.PermissionPromptResponse(ok, false, false)));
                return result;
            }

            @Override
            public GeckoResult<AllowOrDeny> onUpdatePrompt(WebExtension extension, String[] permissions, String[] origins, String[] data) {
                return ask(extension, "Güncelleme yeni izin istiyor", permissions, origins, data);
            }

            @Override
            public GeckoResult<AllowOrDeny> onOptionalPrompt(WebExtension extension, String[] permissions, String[] origins, String[] data) {
                return ask(extension, "Ek izin isteniyor", permissions, origins, data);
            }
        });
        refreshExtensions();
    }

    private GeckoResult<AllowOrDeny> ask(WebExtension e, String title, String[] p, String[] o, String[] d) {
        GeckoResult<AllowOrDeny> result = new GeckoResult<>();
        confirm(e, title, p, o, d, ok -> result.complete(ok ? AllowOrDeny.ALLOW : AllowOrDeny.DENY));
        return result;
    }

    private void confirm(WebExtension e, String title, String[] p, String[] o, String[] d,
                         java.util.function.Consumer<Boolean> answer) {
        String message = "İzinler: " + String.join(", ", p)
                + "\n\nSiteler: " + String.join(", ", o)
                + "\n\nVeri toplama: " + String.join(", ", d);
        new AlertDialog.Builder(this).setTitle(name(e) + ": " + title).setMessage(message)
                .setPositiveButton("İzin ver", (x, w) -> answer.accept(true))
                .setNegativeButton("Reddet", (x, w) -> answer.accept(false))
                .setOnCancelListener(x -> answer.accept(false)).show();
    }

    private static String name(WebExtension e) {
        return e.metaData.name == null ? e.id : e.metaData.name;
    }

    private void refreshExtensions() {
        runtime.getWebExtensionController().list().accept(list -> {
            extensions.clear();
            if (list != null) for (WebExtension e : list) {
                if (e.isBuiltIn) continue;
                extensions.put(e.id, e);
                attachExtension(e);
            }
            actions.keySet().retainAll(extensions.keySet());
        });
    }

    private void attachExtension(WebExtension extension) {
        extension.setActionDelegate(new WebExtension.ActionDelegate() {
            @Override
            public void onBrowserAction(WebExtension e, GeckoSession s, WebExtension.Action action) {
                if (s == null) actions.put(e.id, action);
            }

            @Override
            public GeckoResult<GeckoSession> onTogglePopup(WebExtension e, WebExtension.Action action) { return popup(e); }

            @Override
            public GeckoResult<GeckoSession> onOpenPopup(WebExtension e, WebExtension.Action action) { return popup(e); }
        });
        extension.setTabDelegate(new WebExtension.TabDelegate() {
            @Override
            public GeckoResult<GeckoSession> onNewTab(WebExtension source, WebExtension.CreateTabDetails details) {
                Tab tab = createTab(false);
                view.post(() -> select(tab));
                return GeckoResult.fromValue(tab.session);
            }

            @Override
            public void onOpenOptionsPage(WebExtension source) { openOptions(source); }
        });
        for (Tab t : tabs) attachTabDelegate(t, extension);
    }

    private void attachTabDelegate(Tab tab, WebExtension extension) {
        tab.session.getWebExtensionController().setTabDelegate(extension, new WebExtension.SessionTabDelegate() {
            @Override
            public GeckoResult<AllowOrDeny> onCloseTab(WebExtension source, GeckoSession session) {
                view.post(() -> closeTab(tab));
                return GeckoResult.fromValue(AllowOrDeny.ALLOW);
            }

            @Override
            public GeckoResult<AllowOrDeny> onUpdateTab(WebExtension e, GeckoSession session, WebExtension.UpdateTabDetails details) {
                return GeckoResult.fromValue(AllowOrDeny.ALLOW);
            }
        });
    }

    private GeckoResult<GeckoSession> popup(WebExtension extension) {
        GeckoSession session = new GeckoSession();
        session.open(runtime);
        GeckoView popupView = new GeckoView(this);
        popupView.setSession(session);
        Dialog dialog = new Dialog(this);
        dialog.setTitle(name(extension));
        int height = (int) (getResources().getDisplayMetrics().heightPixels * 0.7);
        dialog.setContentView(popupView, new LinearLayout.LayoutParams(-1, height));
        session.setContentDelegate(new GeckoSession.ContentDelegate() {
            @Override
            public void onCloseRequest(GeckoSession s) { dialog.dismiss(); }
        });
        dialog.setOnDismissListener(d -> { popupView.releaseSession(); session.close(); });
        dialog.show();
        dialog.getWindow().setLayout(-1, -2);
        return GeckoResult.fromValue(session);
    }

    private void openOptions(WebExtension e) {
        if (e.metaData.optionsPageUrl == null) toast("Bu eklentinin ayar sayfası yok");
        else newTab(e.metaData.optionsPageUrl, false);
    }

    private void install(String url) {
        toast("Eklenti indiriliyor...");
        runtime.getWebExtensionController()
                .install(url, WebExtensionController.INSTALLATION_METHOD_MANAGER)
                .accept(e -> {
                    toast("Kuruldu: " + name(e));
                    refreshExtensions();
                }, error -> toast("Kurulamadı. Eklenti Android'i desteklemiyor olabilir."));
    }

    private void showExtensions() {
        List<WebExtension> list = new ArrayList<>(extensions.values());
        if (list.isEmpty()) { toast("Henüz eklenti yok"); return; }
        List<String> labels = new ArrayList<>();
        for (WebExtension e : list) labels.add(name(e) + (e.metaData.enabled ? "" : " (kapalı)"));
        choose("Eklentilerim", labels, i -> showExtension(list.get(i)));
    }

    private void showExtension(WebExtension e) {
        WebExtensionController controller = runtime.getWebExtensionController();
        int source = WebExtensionController.EnableSource.USER;
        List<String> labels = new ArrayList<>();
        labels.add("Aç (eklenti penceresi)");
        labels.add("Ayarlar");
        labels.add(e.metaData.enabled ? "Devre dışı bırak" : "Etkinleştir");
        labels.add("Kaldır");
        choose(name(e), labels, i -> {
            if (i == 0) {
                WebExtension.Action action = actions.get(e.id);
                if (action != null) action.click();
                else toast("Bu eklentinin penceresi yok");
            } else if (i == 1) {
                openOptions(e);
            } else if (i == 2) {
                (e.metaData.enabled ? controller.disable(e, source) : controller.enable(e, source))
                        .accept(x -> refreshExtensions());
            } else {
                controller.uninstall(e).accept(x -> refreshExtensions());
            }
        });
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (current.canBack) current.session.goBack();
            else if (tabs.size() > 1) closeTab(current);
            else finish();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }
}
