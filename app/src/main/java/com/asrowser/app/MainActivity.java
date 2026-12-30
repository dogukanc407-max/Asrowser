package com.asrowser.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.app.DownloadManager;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.os.Message;
import android.provider.Settings;
import android.view.autofill.AutofillManager;
import android.webkit.CookieManager;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.URLUtil;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebStorage;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import org.mozilla.geckoview.StorageController;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.ScrollView;
import android.widget.TextView;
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
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MainActivity extends Activity {
    private static final String UBLOCK = "https://addons.mozilla.org/firefox/downloads/latest/ublock-origin/latest.xpi";
    private static final Pattern AMO = Pattern.compile("^https://addons\\.mozilla\\.org/(?:[^/]+/)?(?:firefox|android)/addon/([^/?#]+)");

    private static GeckoRuntime runtime;

    private static final class Tab {
        GeckoSession session;   // Firefox motoru
        WebView web;            // Android WebView (session == null iken)
        Bundle saved;
        String url = "", title = "";
        boolean priv, canBack, canForward, secure, desktop, pending, home = true;
        Bitmap thumb;
    }

    private static final List<Tab> tabs = new ArrayList<>();
    private final Map<String, WebExtension> extensions = new LinkedHashMap<>();
    private final Map<String, WebExtension.Action> actions = new LinkedHashMap<>();
    private static Tab current;
    private static boolean reopenSettings;
    private SharedPreferences prefs;
    private FrameLayout webHolder;
    private Store store;
    private GeckoView view;
    private EditText address, findInput;
    private ProgressBar progress;
    private TextView tabButton, findCount;
    private ImageView siteIcon, reloadButton, backButton, forwardButton;
    private LinearLayout findBar;
    private ScrollView homeView;
    private LinearLayout homeContent;

    private static final String[][] SEARCH = {
            {"DuckDuckGo", "https://duckduckgo.com/?q="}, {"Google", "https://www.google.com/search?q="},
            {"Bing", "https://www.bing.com/search?q="}, {"Brave", "https://search.brave.com/search?q="}};
    private static final int[] ACCENT_LIGHT = {0xFF5B4BE7, 0xFF1A73E8, 0xFF0F8A5F, 0xFFD9630A, 0xFFC93384};
    private static final int[] ACCENT_DARK = {0xFF9D90FF, 0xFF8AB4F8, 0xFF5FD3A6, 0xFFFFA45C, 0xFFFF86C2};

    // Sira "dil" ayarinin degeridir; 0 = telefonun dili.
    private static final String[] LANGUAGE_TAGS = {"", "tr", "en", "de", "fr", "es", "ru"};
    private static final String[] LANGUAGE_NAMES = {"", "Türkçe", "English", "Deutsch", "Français", "Español", "Русский"};

    private String[] strings(int id) { return getResources().getStringArray(id); }

    private String[] languageNames() {
        String[] names = LANGUAGE_NAMES.clone();
        names[0] = getString(R.string.system);
        return names;
    }

    @Override
    protected void attachBaseContext(Context base) {
        SharedPreferences saved = base.getSharedPreferences("ayar", Context.MODE_PRIVATE);
        int theme = saved.getInt("tema", 0);
        int language = saved.getInt("dil", 0);
        if (theme != 0 || language != 0) {
            Configuration c = new Configuration(base.getResources().getConfiguration());
            if (theme != 0) {
                c.uiMode = (c.uiMode & ~Configuration.UI_MODE_NIGHT_MASK)
                        | (theme == 2 ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO);
            }
            if (language != 0) c.setLocale(Locale.forLanguageTag(LANGUAGE_TAGS[language]));
            base = base.createConfigurationContext(c);
        }
        super.attachBaseContext(base);
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        store = new Store(this);
        prefs = getSharedPreferences("ayar", Context.MODE_PRIVATE);
        if (runtime == null) {
            GeckoRuntimeSettings settings = new GeckoRuntimeSettings.Builder()
                    .contentBlocking(new ContentBlocking.Settings.Builder()
                            .antiTracking(ContentBlocking.AntiTracking.STRICT)
                            .enhancedTrackingProtectionLevel(ContentBlocking.EtpLevel.STRICT)
                            .build())
                    .build();
            runtime = GeckoRuntime.create(getApplicationContext(), settings);
        }
        applyWebTheme();
        buildUi();
        setUpExtensions();
        Uri link = getIntent().getData();
        if (tabs.isEmpty()) {
            current = null;
            newTab(link != null ? link.toString() : null, false);
        } else {
            for (Tab t : tabs) {
                if (t.session != null) attach(t);
                else createWebView(t);
            }
            Tab shown = current != null ? current : tabs.get(0);
            current = null;
            select(shown);
            if (state == null && link != null) newTab(link.toString(), false);
        }
        if (reopenSettings) {
            reopenSettings = false;
            showSettings();
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent.getData() != null) newTab(intent.getData().toString(), false);
    }

    @Override
    protected void onDestroy() {
        view.releaseSession();
        webHolder.removeAllViews();
        for (Tab t : tabs) {
            if (isFinishing()) {
                if (t.session != null) t.session.close();
            } else if (t.web != null) {
                t.saved = new Bundle();
                t.web.saveState(t.saved);
            }
            if (t.web != null) {
                t.web.destroy();
                t.web = null;
            }
        }
        if (isFinishing()) {
            tabs.clear();
            current = null;
        }
        super.onDestroy();
    }

    // ---------- arayuz ----------

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private int color(int id) {
        if (id != R.color.accent) return getColor(id);
        boolean dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        return (dark ? ACCENT_DARK : ACCENT_LIGHT)[prefs.getInt("renk", 0)];
    }

    private GradientDrawable rounded(int fill, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(radius));
        return d;
    }

    private RippleDrawable ripple() {
        return new RippleDrawable(ColorStateList.valueOf(0x33808080), null, rounded(Color.WHITE, 24));
    }

    private ImageView icon(int res, int tint) {
        ImageView v = new ImageView(this);
        v.setImageResource(res);
        v.setImageTintList(ColorStateList.valueOf(tint));
        v.setScaleType(ImageView.ScaleType.CENTER);
        return v;
    }

    private ImageView iconButton(int res, String label, Runnable action) {
        ImageView v = icon(res, color(R.color.text));
        v.setContentDescription(label);
        v.setBackground(ripple());
        v.setOnClickListener(x -> action.run());
        return v;
    }

    private TextView text(String value, int size, int tint) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(tint);
        return t;
    }

    private TextView oneLine(String value, int size, int tint) {
        TextView t = text(value, size, tint);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    private LinearLayout column() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        return c;
    }

    private LinearLayout.LayoutParams weight() { return new LinearLayout.LayoutParams(0, dp(48), 1); }

    private LinearLayout.LayoutParams square(int size) { return new LinearLayout.LayoutParams(dp(size), dp(size)); }

    private GridLayout.LayoutParams cellParams() {
        GridLayout.LayoutParams p = new GridLayout.LayoutParams(
                GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f));
        p.width = 0;
        return p;
    }

    private void buildUi() {
        LinearLayout root = column();
        root.setOnApplyWindowInsetsListener((v, i) -> {
            v.setPadding(i.getSystemWindowInsetLeft(), i.getSystemWindowInsetTop(),
                    i.getSystemWindowInsetRight(), i.getSystemWindowInsetBottom());
            return i.consumeSystemWindowInsets();
        });

        // Ust cubuk: hap bicimli adres alani
        FrameLayout topBar = new FrameLayout(this);
        topBar.setPadding(dp(12), dp(8), dp(12), dp(6));
        LinearLayout pill = new LinearLayout(this);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setBackground(rounded(color(R.color.field), 26));
        siteIcon = icon(R.drawable.ic_search, color(R.color.muted));
        pill.addView(siteIcon, new LinearLayout.LayoutParams(dp(44), dp(48)));
        address = new EditText(this);
        address.setSingleLine(true);
        address.setTextSize(15);
        address.setBackground(null);
        address.setHint(getString(R.string.address_hint));
        address.setTextColor(color(R.color.text));
        address.setHintTextColor(color(R.color.muted));
        address.setSelectAllOnFocus(true);
        address.setImeOptions(EditorInfo.IME_ACTION_GO);
        address.setInputType(EditorInfo.TYPE_CLASS_TEXT | EditorInfo.TYPE_TEXT_VARIATION_URI);
        address.setOnEditorActionListener((v, id, e) -> { go(address.getText().toString()); return true; });
        address.setOnFocusChangeListener((v, focus) -> {
            if (current != null) address.setText(focus ? current.url : shortUrl(current));
            if (focus) address.selectAll();
        });
        pill.addView(address, weight());
        reloadButton = iconButton(R.drawable.ic_reload, getString(R.string.reload), this::reload);
        pill.addView(reloadButton, square(48));
        topBar.addView(pill);
        root.addView(topBar);
        root.setFocusableInTouchMode(true);

        buildFindBar(root);

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setProgressTintList(ColorStateList.valueOf(color(R.color.accent)));
        root.addView(progress, new LinearLayout.LayoutParams(-1, dp(3)));

        // Sayfa ve ana ekran ust uste
        FrameLayout content = new FrameLayout(this);
        view = new GeckoView(this);
        content.addView(view);
        webHolder = new FrameLayout(this);
        content.addView(webHolder);
        homeView = new ScrollView(this);
        homeView.setFillViewport(true);
        homeContent = column();
        homeContent.setPadding(dp(20), dp(32), dp(20), dp(20));
        homeView.addView(homeContent);
        content.addView(homeView);
        root.addView(content, new LinearLayout.LayoutParams(-1, 0, 1));

        // Alt cubuk: basparmakla ulasilir
        LinearLayout bar = new LinearLayout(this);
        bar.setBackgroundColor(color(R.color.surface));
        bar.setPadding(dp(8), dp(4), dp(8), dp(4));
        backButton = iconButton(R.drawable.ic_back, getString(R.string.back), this::back);
        forwardButton = iconButton(R.drawable.ic_forward, getString(R.string.forward), this::forward);
        bar.addView(backButton, weight());
        bar.addView(forwardButton, weight());
        bar.addView(iconButton(R.drawable.ic_home, getString(R.string.home), this::goHome), weight());
        FrameLayout tabsSlot = new FrameLayout(this);
        tabsSlot.setBackground(ripple());
        tabsSlot.setContentDescription(getString(R.string.tabs));
        tabsSlot.setOnClickListener(v -> openTabSwitcher());
        tabButton = text("1", 12, color(R.color.text));
        tabButton.setGravity(Gravity.CENTER);
        tabButton.setTypeface(Typeface.DEFAULT_BOLD);
        GradientDrawable box = rounded(Color.TRANSPARENT, 6);
        box.setStroke(dp(2), color(R.color.text));
        tabButton.setBackground(box);
        tabsSlot.addView(tabButton, new FrameLayout.LayoutParams(dp(23), dp(23), Gravity.CENTER));
        bar.addView(tabsSlot, weight());
        bar.addView(iconButton(R.drawable.ic_more, getString(R.string.menu), this::showMenu), weight());
        root.addView(bar);

        setContentView(root);
    }

    private void buildFindBar(LinearLayout root) {
        findBar = new LinearLayout(this);
        findBar.setGravity(Gravity.CENTER_VERTICAL);
        findBar.setPadding(dp(16), 0, dp(8), 0);
        findBar.setBackgroundColor(color(R.color.surface));
        findBar.setVisibility(View.GONE);
        findInput = new EditText(this);
        findInput.setSingleLine(true);
        findInput.setHint(getString(R.string.find_in_page));
        findInput.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        findInput.setOnEditorActionListener((v, id, e) -> { find(0); return true; });
        findBar.addView(findInput, weight());
        findCount = text("", 13, color(R.color.muted));
        findBar.addView(findCount);
        findBar.addView(iconButton(R.drawable.ic_back, getString(R.string.previous), () -> find(GeckoSession.FINDER_FIND_BACKWARDS)), square(44));
        findBar.addView(iconButton(R.drawable.ic_forward, getString(R.string.next), () -> find(0)), square(44));
        findBar.addView(iconButton(R.drawable.ic_close, getString(R.string.close), this::closeFind), square(44));
        root.addView(findBar);
    }

    private void find(int flags) {
        String query = findInput.getText().toString();
        if (query.isEmpty()) return;
        if (current.web != null) {
            if (!query.equals(findCount.getTag())) {
                findCount.setTag(query);
                current.web.findAllAsync(query);
            } else {
                current.web.findNext(flags == 0);
            }
            return;
        }
        current.session.getFinder().find(query, flags)
                .accept(r -> { if (r != null) findCount.setText(r.current + "/" + r.total); });
    }

    private void closeFind() {
        if (current != null) {
            if (current.web != null) current.web.clearMatches();
            else current.session.getFinder().clear();
        }
        findCount.setTag(null);
        findBar.setVisibility(View.GONE);
        findCount.setText("");
        findInput.setText("");
    }

    private static String shortUrl(Tab tab) {
        if (tab.home) return "";
        if (!tab.url.startsWith("http")) return tab.url;
        String host = Uri.parse(tab.url).getHost();
        if (host == null) return tab.url;
        return host.startsWith("www.") ? host.substring(4) : host;
    }

    /** Cubuklari ve ana ekrani gecerli sekmeye gore gunceller. */
    private void refreshUi() {
        if (current == null) return;
        if (!address.hasFocus()) address.setText(shortUrl(current));
        siteIcon.setImageResource(current.priv ? R.drawable.ic_private
                : !current.home && current.secure ? R.drawable.ic_lock : R.drawable.ic_search);
        reloadButton.setVisibility(current.home ? View.INVISIBLE : View.VISIBLE);
        backButton.setAlpha(current.canBack || !current.home ? 1f : 0.3f);
        forwardButton.setAlpha(current.canForward ? 1f : 0.3f);
        forwardButton.setEnabled(current.canForward);
        tabButton.setText(String.valueOf(tabs.size()));
        if (current.home) buildHome();
        homeView.setVisibility(current.home ? View.VISIBLE : View.GONE);
    }

    private void buildHome() {
        homeContent.removeAllViews();
        boolean priv = current.priv;
        homeView.setBackgroundColor(color(priv ? R.color.private_bg : R.color.bg));
        int main = priv ? Color.WHITE : color(R.color.text);
        int soft = priv ? 0xFFC9C2E8 : color(R.color.muted);

        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.logo);
        LinearLayout.LayoutParams lp = square(84);
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        homeContent.addView(logo, lp);
        TextView title = text(priv ? getString(R.string.private_tab) : "Asrowser", 28, main);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, dp(12), 0, dp(4));
        homeContent.addView(title);
        TextView sub = text(priv ? getString(R.string.private_note)
                : getString(R.string.trackers_blocked), 13, soft);
        sub.setGravity(Gravity.CENTER);
        homeContent.addView(sub);
        if (priv) return;

        String[][] sites = {
                {"YouTube", "https://m.youtube.com/"}, {"Google", "https://www.google.com/"},
                {"Wikipedia", getString(R.string.wiki_url)}, {"X", "https://x.com/"},
                {"Instagram", "https://www.instagram.com/"}, {"Reddit", "https://www.reddit.com/"},
                {"GitHub", "https://github.com/"}, {getString(R.string.addons), "https://addons.mozilla.org/android/"}};
        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(4);
        grid.setPadding(0, dp(28), 0, dp(12));
        for (String[] site : sites) {
            LinearLayout cell = column();
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            cell.setPadding(0, dp(10), 0, dp(10));
            cell.setBackground(ripple());
            cell.setOnClickListener(v -> load(site[1]));
            TextView letter = text(site[0].substring(0, 1), 20, color(R.color.accent));
            letter.setTypeface(Typeface.DEFAULT_BOLD);
            letter.setGravity(Gravity.CENTER);
            letter.setBackground(rounded(color(R.color.surface), 18));
            cell.addView(letter, square(54));
            TextView label = oneLine(site[0], 12, main);
            label.setPadding(0, dp(6), 0, 0);
            label.setGravity(Gravity.CENTER);
            cell.addView(label, new LinearLayout.LayoutParams(-1, -2));
            grid.addView(cell, cellParams());
        }
        homeContent.addView(grid, new LinearLayout.LayoutParams(-1, -2));

        List<Store.Item> marks = store.list("yerimi");
        if (marks.isEmpty()) return;
        homeContent.addView(text(getString(R.string.bookmarks), 13, soft));
        for (Store.Item item : marks.subList(0, Math.min(5, marks.size()))) {
            homeContent.addView(row(R.drawable.ic_star, item.title.isEmpty() ? item.url : item.title, item.url, () -> load(item.url)));
        }
    }

    /** Simge, baslik ve istege bagli alt satirdan olusan liste ogesi. */
    private LinearLayout row(int res, String title, String sub, Runnable action) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(52));
        row.setBackground(ripple());
        row.setOnClickListener(v -> action.run());
        row.addView(icon(res, color(R.color.accent)), square(48));
        LinearLayout texts = column();
        texts.addView(oneLine(title, 15, color(R.color.text)));
        if (sub != null) texts.addView(oneLine(sub, 12, color(R.color.muted)));
        row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
        return row;
    }

    /** Alttan acilan panel. */
    private Dialog sheet(String title, View body) {
        Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = column();
        box.setPadding(dp(8), dp(10), dp(8), dp(12));
        box.setBackground(rounded(color(R.color.surface), 24));
        View handle = new View(this);
        handle.setBackground(rounded(color(R.color.line), 2));
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(dp(40), dp(4));
        hp.gravity = Gravity.CENTER_HORIZONTAL;
        box.addView(handle, hp);
        if (title != null) {
            TextView t = text(title, 18, color(R.color.text));
            t.setTypeface(Typeface.DEFAULT_BOLD);
            t.setPadding(dp(14), dp(12), dp(14), dp(8));
            box.addView(t);
        }
        ScrollView scroll = new ScrollView(this);
        scroll.addView(body);
        box.addView(scroll, new LinearLayout.LayoutParams(-1, -2));
        dialog.setContentView(box);
        Window window = dialog.getWindow();
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setGravity(Gravity.BOTTOM);
        dialog.show();
        window.setLayout(-1, -2);
        return dialog;
    }

    private void toast(String text) { Toast.makeText(this, text, Toast.LENGTH_LONG).show(); }

    private void load(String url) {
        current.home = false;
        current.pending = true;
        current.url = url;
        if (current.web != null) current.web.loadUrl(url);
        else current.session.loadUri(url);
        refreshUi();
        (current.web != null ? current.web : view).requestFocus();
    }

    private void goHome() {
        closeFind();
        if (current.web != null) current.web.stopLoading();
        else current.session.stop();
        current.pending = false;
        current.home = true;
        current.url = "";
        current.title = "";
        if (current.web != null) current.web.loadUrl("about:blank");
        else current.session.loadUri("about:blank");
        address.clearFocus();
        refreshUi();
    }

    private void back() {
        if (current.canBack) {
            if (current.web != null) current.web.goBack();
            else current.session.goBack();
        } else if (!current.home) goHome();
    }

    private void forward() {
        if (current.web != null) current.web.goForward();
        else current.session.goForward();
    }

    private void reload() {
        if (current.web != null) current.web.reload();
        else current.session.reload();
    }

    private void go(String input) {
        String text = input.trim();
        if (text.isEmpty()) return;
        String url;
        if (text.contains("://") || text.startsWith("about:")) url = text;
        else if (text.contains(".") && !text.contains(" ")) url = "https://" + text;
        else url = SEARCH[prefs.getInt("arama", 0)][1] + Uri.encode(text);
        load(url);
        ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(address.getWindowToken(), 0);
        address.clearFocus();
    }

    // ---------- sekmeler ----------

    private Tab createTab(boolean priv, boolean web) {
        Tab tab = new Tab();
        tab.priv = priv;
        if (web) {
            createWebView(tab);
        } else {
            tab.session = new GeckoSession(new GeckoSessionSettings.Builder()
                    .usePrivateMode(priv).useTrackingProtection(true).build());
            attach(tab);
            for (WebExtension e : extensions.values()) attachTabDelegate(tab, e);
        }
        tabs.add(tab);
        return tab;
    }

    /** Gizli sekmeler her zaman GeckoView: WebView'da ayri gizli oturum yok. */
    private void newTab(String url, boolean priv) {
        newTab(url, priv, !priv && prefs.getInt("motor", 0) == 1);
    }

    private void newTab(String url, boolean priv, boolean web) {
        Tab tab = createTab(priv, web);
        if (tab.session != null) tab.session.open(runtime);
        select(tab);
        if (url != null) load(url);
    }

    private void select(Tab tab) {
        if (current != null && current != tab) {
            closeFind();
            if (current.session != null) current.session.setActive(false);
            else current.web.onPause();
        }
        view.releaseSession();
        webHolder.removeAllViews();
        current = tab;
        if (tab.session != null) {
            view.setVisibility(View.VISIBLE);
            view.setSession(tab.session);
            tab.session.setActive(true);
            runtime.getWebExtensionController().setTabActive(tab.session, true);
        } else {
            view.setVisibility(View.GONE);
            webHolder.addView(tab.web);
            tab.web.onResume();
        }
        progress.setVisibility(View.INVISIBLE);
        address.clearFocus();
        refreshUi();
    }

    private void closeTab(Tab tab) {
        int i = tabs.indexOf(tab);
        if (i < 0) return;
        tabs.remove(i);
        if (tab == current) {
            view.releaseSession();
            webHolder.removeAllViews();
            current = null;
        }
        if (tab.session != null) tab.session.close();
        else tab.web.destroy();
        if (tabs.isEmpty()) newTab(null, false);
        else if (current == null) select(tabs.get(Math.max(0, i - 1)));
        else refreshUi();
    }

    // ---------- Android WebView ----------

    /** Adres degisimi; iki motor da kullanir. */
    private void located(Tab tab, String url) {
        if (url == null || url.equals("about:blank")) {
            if (tab.pending) return;
            tab.home = true;
            tab.url = "";
        } else {
            tab.pending = false;
            tab.home = false;
            tab.url = url;
        }
        if (tab == current) refreshUi();
    }

    private void createWebView(Tab tab) {
        WebView web = new WebView(this);
        tab.web = web;
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setSupportMultipleWindows(true);
        settings.setBuiltInZoomControls(true);
        settings.setDisplayZoomControls(false);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        if (tab.desktop) applyWebDesktop(tab);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest request) {
                String scheme = String.valueOf(request.getUrl().getScheme());
                if (scheme.equals("http") || scheme.equals("https")) return false;
                if (request.hasGesture() && (scheme.equals("tel") || scheme.equals("mailto") || scheme.equals("market"))) {
                    try { startActivity(new Intent(Intent.ACTION_VIEW, request.getUrl())); }
                    catch (ActivityNotFoundException e) { toast(getString(R.string.no_app)); }
                }
                return true;
            }

            @Override
            public void doUpdateVisitedHistory(WebView v, String url, boolean isReload) {
                tab.canBack = v.canGoBack();
                tab.canForward = v.canGoForward();
                tab.secure = url.startsWith("https://");
                located(tab, url);
            }

            @Override
            public void onPageFinished(WebView v, String url) {
                if (!tab.home && url.startsWith("http")) store.add("gecmis", tab.title, url);
            }

            @Override
            public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail detail) {
                boolean shown = tab == current;
                if (shown) webHolder.removeAllViews();
                v.destroy();
                createWebView(tab);
                if (!tab.url.isEmpty()) tab.web.loadUrl(tab.url);
                if (shown) select(tab);
                return true;
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView v, int value) {
                if (tab != current) return;
                progress.setProgress(value);
                progress.setVisibility(value < 100 ? View.VISIBLE : View.INVISIBLE);
            }

            @Override
            public void onReceivedTitle(WebView v, String title) { tab.title = title == null ? "" : title; }

            @Override
            public boolean onCreateWindow(WebView v, boolean dialog, boolean userGesture, Message result) {
                if (!userGesture) return false;
                Tab child = createTab(false, true);
                child.home = false;
                child.pending = true;
                ((WebView.WebViewTransport) result.obj).setWebView(child.web);
                result.sendToTarget();
                view.post(() -> select(child));
                return true;
            }

            @Override
            public void onCloseWindow(WebView v) { closeTab(tab); }
        });
        web.setFindListener((active, total, done) -> {
            if (tab == current) findCount.setText((total == 0 ? 0 : active + 1) + "/" + total);
        });
        web.setDownloadListener((url, agent, disposition, mime, length) -> askWebDownload(url, agent, disposition, mime));
        if (tab.saved != null) {
            web.restoreState(tab.saved);
            tab.saved = null;
        }
    }

    private void askWebDownload(String url, String agent, String disposition, String mime) {
        if (!url.startsWith("http")) {
            toast(getString(R.string.webview_no_download));
            return;
        }
        String file = URLUtil.guessFileName(url, disposition, mime);
        new AlertDialog.Builder(this).setTitle(getString(R.string.download_q)).setMessage(file + "\n\n" + Uri.parse(url).getHost())
                .setPositiveButton(getString(R.string.download), (d, w) -> {
                    DownloadManager.Request request = new DownloadManager.Request(Uri.parse(url))
                            .addRequestHeader("User-Agent", agent)
                            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                            .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, file);
                    String cookie = CookieManager.getInstance().getCookie(url);
                    if (cookie != null) request.addRequestHeader("Cookie", cookie);
                    ((DownloadManager) getSystemService(DOWNLOAD_SERVICE)).enqueue(request);
                })
                .setNegativeButton(getString(R.string.cancel), null).show();
    }

    private void applyWebDesktop(Tab tab) {
        WebSettings settings = tab.web.getSettings();
        String mobile = WebSettings.getDefaultUserAgent(this);
        settings.setUserAgentString(tab.desktop
                ? mobile.replaceFirst("\\([^)]*\\)", "(X11; Linux x86_64)").replace(" Mobile", "") : null);
        settings.setUseWideViewPort(tab.desktop);
        settings.setLoadWithOverviewMode(tab.desktop);
    }

    // ---------- ayarlar ----------

    private void applyWebTheme() {
        int theme = prefs.getInt("tema", 0);
        runtime.getSettings().setPreferredColorScheme(theme == 1 ? GeckoRuntimeSettings.COLOR_SCHEME_LIGHT
                : theme == 2 ? GeckoRuntimeSettings.COLOR_SCHEME_DARK : GeckoRuntimeSettings.COLOR_SCHEME_SYSTEM);
        // Sitelere bildirilen dil; null = telefonun dili.
        int language = prefs.getInt("dil", 0);
        runtime.getSettings().setLocales(language == 0 ? null : new String[]{LANGUAGE_TAGS[language]});
    }

    private void pick(String title, String[] options, String key, Runnable after) {
        new AlertDialog.Builder(this).setTitle(title)
                .setSingleChoiceItems(options, prefs.getInt(key, 0), (d, i) -> {
                    d.dismiss();
                    prefs.edit().putInt(key, i).commit();
                    after.run();
                })
                .setNegativeButton(getString(R.string.cancel), null).show();
    }

    private String passwordManagerName() {
        AutofillManager manager = getSystemService(AutofillManager.class);
        ComponentName service = manager == null ? null : manager.getAutofillServiceComponentName();
        if (service == null) return getString(R.string.not_selected);
        try {
            PackageManager pm = getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(service.getPackageName(), 0)).toString();
        } catch (PackageManager.NameNotFoundException e) {
            return getString(R.string.selected_unknown);
        }
    }

    private void choosePasswordManager() {
        try {
            startActivityForResult(new Intent(Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE,
                    Uri.parse("package:" + getPackageName())), 1);
        } catch (ActivityNotFoundException e) {
            toast(getString(R.string.search_autofill));
            startActivity(new Intent(Settings.ACTION_SETTINGS));
        }
    }

    private void showSettings() {
        Dialog dialog = new Dialog(this, R.style.App);
        LinearLayout page = column();
        page.setBackgroundColor(color(R.color.bg));
        page.setFitsSystemWindows(true);
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(iconButton(R.drawable.ic_back, getString(R.string.close), dialog::dismiss), square(52));
        TextView title = text(getString(R.string.settings), 20, color(R.color.text));
        title.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(title);
        page.addView(head);

        LinearLayout body = column();
        body.setPadding(dp(8), 0, dp(8), dp(24));
        Runnable redraw = () -> { dialog.dismiss(); showSettings(); };
        Runnable restyle = () -> { dialog.dismiss(); reopenSettings = true; recreate(); };

        section(body, getString(R.string.appearance));
        body.addView(row(R.drawable.ic_find, getString(R.string.language), languageNames()[prefs.getInt("dil", 0)],
                () -> pick(getString(R.string.language), languageNames(), "dil", restyle)));
        body.addView(row(R.drawable.ic_desktop, getString(R.string.theme), strings(R.array.themes)[prefs.getInt("tema", 0)],
                () -> pick(getString(R.string.theme), strings(R.array.themes), "tema", restyle)));
        body.addView(row(R.drawable.ic_star, getString(R.string.accent), strings(R.array.accents)[prefs.getInt("renk", 0)],
                () -> pick(getString(R.string.accent), strings(R.array.accents), "renk", restyle)));

        section(body, getString(R.string.browsing));
        String[] searchNames = new String[SEARCH.length];
        for (int i = 0; i < SEARCH.length; i++) searchNames[i] = SEARCH[i][0];
        body.addView(row(R.drawable.ic_search, getString(R.string.search_engine), searchNames[prefs.getInt("arama", 0)],
                () -> pick(getString(R.string.search_engine), searchNames, "arama", redraw)));
        body.addView(row(R.drawable.ic_puzzle, getString(R.string.engine), strings(R.array.engines)[prefs.getInt("motor", 0)],
                () -> pick(getString(R.string.engine), strings(R.array.engines), "motor", () -> {
                    redraw.run();
                    toast(getString(R.string.new_tabs_only));
                })));
        TextView note = text(getString(R.string.webview_note),
                12, color(R.color.muted));
        note.setPadding(dp(48), 0, dp(14), dp(8));
        body.addView(note);

        section(body, getString(R.string.passwords));
        body.addView(row(R.drawable.ic_lock, getString(R.string.password_manager), passwordManagerName(), () -> {
            dialog.dismiss();
            choosePasswordManager();
        }));

        section(body, getString(R.string.privacy));
        body.addView(row(R.drawable.ic_history, getString(R.string.clear_history), null, () -> confirmClear(getString(R.string.clear_history_q), () -> store.clear("gecmis"))));
        body.addView(row(R.drawable.ic_close, getString(R.string.clear_data), getString(R.string.signs_out),
                () -> confirmClear(getString(R.string.clear_data_q), () -> {
                    runtime.getStorageController().clearData(StorageController.ClearFlags.ALL);
                    CookieManager.getInstance().removeAllCookies(null);
                    WebStorage.getInstance().deleteAllData();
                })));

        ScrollView scroll = new ScrollView(this);
        scroll.addView(body);
        page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        dialog.setContentView(page);
        dialog.show();
        dialog.getWindow().setLayout(-1, -1);
    }

    private void section(LinearLayout body, String name) {
        TextView t = text(name, 13, color(R.color.accent));
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(dp(14), dp(18), 0, dp(4));
        body.addView(t);
    }

    private void confirmClear(String question, Runnable action) {
        new AlertDialog.Builder(this).setMessage(question)
                .setPositiveButton(getString(R.string.delete), (d, w) -> { action.run(); toast(getString(R.string.deleted)); refreshUi(); })
                .setNegativeButton(getString(R.string.cancel), null).show();
    }

    // ---------- sekme listesi ----------

    private void openTabSwitcher() {
        Tab shown = current;
        if (shown.home) { showTabs(); return; }
        if (shown.web != null) {
            if (shown.web.getWidth() > 0 && shown.web.getHeight() > 0) {
                Bitmap bitmap = Bitmap.createBitmap(shown.web.getWidth() / 3 + 1, shown.web.getHeight() / 3 + 1, Bitmap.Config.RGB_565);
                Canvas canvas = new Canvas(bitmap);
                canvas.scale(1 / 3f, 1 / 3f);
                canvas.translate(-shown.web.getScrollX(), -shown.web.getScrollY());
                shown.web.draw(canvas);
                shown.thumb = bitmap;
            }
            showTabs();
            return;
        }
        view.capturePixels().accept(bitmap -> {
            if (bitmap != null) shown.thumb = Bitmap.createScaledBitmap(bitmap,
                    Math.max(1, bitmap.getWidth() / 3), Math.max(1, bitmap.getHeight() / 3), true);
            showTabs();
        }, error -> showTabs());
    }

    private void showTabs() {
        Dialog dialog = new Dialog(this, R.style.App);
        LinearLayout page = column();
        page.setBackgroundColor(color(R.color.bg));
        page.setFitsSystemWindows(true);
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(20), dp(10), dp(8), dp(6));
        TextView title = text(getString(R.string.tabs) + " (" + tabs.size() + ")", 20, color(R.color.text));
        title.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        head.addView(iconButton(R.drawable.ic_private, getString(R.string.new_private_tab), () -> { dialog.dismiss(); newTab(null, true); }), square(48));
        head.addView(iconButton(R.drawable.ic_plus, getString(R.string.new_tab), () -> { dialog.dismiss(); newTab(null, false); }), square(48));
        head.addView(iconButton(R.drawable.ic_close, getString(R.string.close), dialog::dismiss), square(48));
        page.addView(head);

        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(2);
        grid.setPadding(dp(8), 0, dp(8), dp(16));
        for (Tab tab : tabs) {
            LinearLayout card = column();
            GradientDrawable bg = rounded(color(tab.priv ? R.color.private_bg : R.color.surface), 16);
            bg.setStroke(dp(2), color(tab == current ? R.color.accent : R.color.line));
            card.setBackground(bg);
            card.setPadding(dp(4), 0, dp(4), dp(4));
            card.setOnClickListener(v -> { dialog.dismiss(); select(tab); });
            LinearLayout top = new LinearLayout(this);
            top.setGravity(Gravity.CENTER_VERTICAL);
            String label = tab.home ? (tab.priv ? getString(R.string.private_tab) : getString(R.string.new_tab)) : tab.title.isEmpty() ? shortUrl(tab) : tab.title;
            TextView caption = oneLine(label, 12, tab.priv ? Color.WHITE : color(R.color.text));
            caption.setPadding(dp(8), 0, 0, 0);
            top.addView(caption, new LinearLayout.LayoutParams(0, -2, 1));
            ImageView close = iconButton(R.drawable.ic_close, getString(R.string.close_tab), () -> {
                dialog.dismiss();
                closeTab(tab);
                showTabs();
            });
            if (tab.priv) close.setImageTintList(ColorStateList.valueOf(Color.WHITE));
            top.addView(close, square(40));
            card.addView(top);
            ImageView preview = new ImageView(this);
            if (tab.thumb != null && !tab.home) {
                preview.setImageBitmap(tab.thumb);
                preview.setScaleType(ImageView.ScaleType.CENTER_CROP);
            } else {
                preview.setImageResource(R.drawable.logo);
                preview.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
                preview.setPadding(dp(40), dp(40), dp(40), dp(40));
            }
            preview.setBackground(rounded(color(R.color.field), 12));
            preview.setClipToOutline(true);
            card.addView(preview, new LinearLayout.LayoutParams(-1, dp(180)));
            GridLayout.LayoutParams gp = cellParams();
            gp.setMargins(dp(6), dp(6), dp(6), dp(6));
            grid.addView(card, gp);
        }
        ScrollView scroll = new ScrollView(this);
        scroll.addView(grid, new FrameLayout.LayoutParams(-1, -2));
        page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        dialog.setContentView(page);
        dialog.show();
        dialog.getWindow().setLayout(-1, -1);
    }

    private void attach(Tab tab) {
        tab.session.setNavigationDelegate(new GeckoSession.NavigationDelegate() {
            @Override
            public void onLocationChange(GeckoSession s, String url, List<GeckoSession.PermissionDelegate.ContentPermission> perms, Boolean hasUserGesture) {
                located(tab, url);
            }

            @Override
            public void onCanGoBack(GeckoSession s, boolean canGoBack) {
                tab.canBack = canGoBack;
                if (tab == current) refreshUi();
            }

            @Override
            public void onCanGoForward(GeckoSession s, boolean canGoForward) {
                tab.canForward = canGoForward;
                if (tab == current) refreshUi();
            }

            @Override
            public GeckoResult<GeckoSession> onNewSession(GeckoSession s, String uri) {
                Tab child = createTab(tab.priv, false);
                child.home = false;
                child.pending = true;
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
            public void onSecurityChange(GeckoSession s, SecurityInformation info) {
                tab.secure = info.isSecure;
                if (tab == current) refreshUi();
            }

            @Override
            public void onPageStop(GeckoSession s, boolean success) {
                if (success && !tab.home && !tab.priv && tab.url.startsWith("http")) store.add("gecmis", tab.title, tab.url);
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
        new AlertDialog.Builder(this).setTitle(getString(R.string.download_q)).setMessage(file + "\n\n" + Uri.parse(response.uri).getHost())
                .setPositiveButton(getString(R.string.download), (d, w) -> new Thread(() -> save(response, file)).start())
                .setNegativeButton(getString(R.string.cancel), null).show();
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
            runOnUiThread(() -> toast(getString(R.string.downloaded) + ": " + file));
        } catch (Exception e) {
            if (target != null) getContentResolver().delete(target, null, null);
            runOnUiThread(() -> toast(getString(R.string.download_failed) + ": " + e.getMessage()));
        }
    }

    // ---------- menu ----------

    private void showMenu() {
        LinearLayout body = column();
        Dialog[] dialog = new Dialog[1];
        java.util.function.BiConsumer<Integer, Map.Entry<String, Runnable>> add = (res, item) -> body.addView(
                row(res, item.getKey(), null, () -> { dialog[0].dismiss(); item.getValue().run(); }));
        Matcher amo = AMO.matcher(current.url);
        if (amo.find()) {
            String slug = amo.group(1);
            add.accept(R.drawable.ic_plus, Map.entry(getString(R.string.install_this),
                    () -> install("https://addons.mozilla.org/firefox/downloads/latest/" + slug + "/latest.xpi")));
        }
        add.accept(R.drawable.ic_plus, Map.entry(getString(R.string.new_tab), () -> newTab(null, false)));
        add.accept(R.drawable.ic_private, Map.entry(getString(R.string.new_private_tab), () -> newTab(null, true)));
        add.accept(R.drawable.ic_more, Map.entry(getString(R.string.settings), this::showSettings));
        if (!current.home) {
            add.accept(R.drawable.ic_star, Map.entry(getString(R.string.add_bookmark), () -> {
                store.add("yerimi", current.title, current.url);
                toast(getString(R.string.bookmark_added));
            }));
            add.accept(R.drawable.ic_share, Map.entry(getString(R.string.share), () -> startActivity(Intent.createChooser(
                    new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, current.url), getString(R.string.share)))));
            add.accept(R.drawable.ic_find, Map.entry(getString(R.string.find_in_page), () -> {
                findBar.setVisibility(View.VISIBLE);
                findInput.requestFocus();
            }));
            add.accept(R.drawable.ic_desktop, Map.entry(current.desktop ? getString(R.string.mobile_site) : getString(R.string.desktop_site), this::toggleDesktop));
        }
        add.accept(R.drawable.ic_star, Map.entry(getString(R.string.bookmarks), () -> showList(getString(R.string.bookmarks), "yerimi")));
        add.accept(R.drawable.ic_history, Map.entry(getString(R.string.history), () -> showList(getString(R.string.history), "gecmis")));
        add.accept(R.drawable.ic_download, Map.entry(getString(R.string.downloads), () -> startActivity(new Intent(DownloadManager.ACTION_VIEW_DOWNLOADS))));
        add.accept(R.drawable.ic_puzzle, Map.entry(getString(R.string.my_addons), this::showExtensions));
        add.accept(R.drawable.ic_search, Map.entry(getString(R.string.addon_store), () -> load("https://addons.mozilla.org/android/")));
        add.accept(R.drawable.ic_shield, Map.entry(getString(R.string.install_adblock), () -> install(UBLOCK)));
        dialog[0] = sheet(null, body);
    }

    private void toggleDesktop() {
        current.desktop = !current.desktop;
        if (current.web != null) {
            applyWebDesktop(current);
            current.web.reload();
            return;
        }
        current.session.getSettings().setUserAgentMode(current.desktop
                ? GeckoSessionSettings.USER_AGENT_MODE_DESKTOP : GeckoSessionSettings.USER_AGENT_MODE_MOBILE);
        current.session.getSettings().setViewportMode(current.desktop
                ? GeckoSessionSettings.VIEWPORT_MODE_DESKTOP : GeckoSessionSettings.VIEWPORT_MODE_MOBILE);
        current.session.reload();
    }

    private void showList(String heading, String key) {
        List<Store.Item> items = store.list(key);
        LinearLayout body = column();
        Dialog[] dialog = new Dialog[1];
        if (items.isEmpty()) {
            TextView empty = text(getString(R.string.empty), 14, color(R.color.muted));
            empty.setPadding(dp(14), dp(16), dp(14), dp(24));
            body.addView(empty);
        } else {
            body.addView(row(R.drawable.ic_close, getString(R.string.delete_all), null, () -> new AlertDialog.Builder(this)
                    .setMessage(getString(R.string.delete_all_q, heading))
                    .setPositiveButton(getString(R.string.delete), (d, w) -> { store.clear(key); dialog[0].dismiss(); refreshUi(); })
                    .setNegativeButton(getString(R.string.cancel), null).show()));
        }
        for (Store.Item item : items) {
            LinearLayout entry = row(key.equals("gecmis") ? R.drawable.ic_history : R.drawable.ic_star,
                    item.title.isEmpty() ? item.url : item.title, item.url, () -> { dialog[0].dismiss(); load(item.url); });
            entry.addView(iconButton(R.drawable.ic_close, getString(R.string.delete), () -> {
                store.remove(key, item.url);
                body.removeView(entry);
                refreshUi();
            }), square(48));
            body.addView(entry);
        }
        dialog[0] = sheet(heading, body);
    }

    // ---------- eklentiler ----------

    private void setUpExtensions() {
        WebExtensionController controller = runtime.getWebExtensionController();
        controller.setPromptDelegate(new WebExtensionController.PromptDelegate() {
            @Override
            public GeckoResult<WebExtension.PermissionPromptResponse> onInstallPromptRequest(
                    WebExtension extension, String[] permissions, String[] origins, String[] data) {
                GeckoResult<WebExtension.PermissionPromptResponse> result = new GeckoResult<>();
                confirm(extension, getString(R.string.install_q), permissions, origins, data,
                        ok -> result.complete(new WebExtension.PermissionPromptResponse(ok, false, false)));
                return result;
            }

            @Override
            public GeckoResult<AllowOrDeny> onUpdatePrompt(WebExtension extension, String[] permissions, String[] origins, String[] data) {
                return ask(extension, getString(R.string.update_perm), permissions, origins, data);
            }

            @Override
            public GeckoResult<AllowOrDeny> onOptionalPrompt(WebExtension extension, String[] permissions, String[] origins, String[] data) {
                return ask(extension, getString(R.string.extra_perm), permissions, origins, data);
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
        String message = getString(R.string.permissions) + ": " + String.join(", ", p)
                + "\n\n" + getString(R.string.sites) + ": " + String.join(", ", o)
                + "\n\n" + getString(R.string.data_collection) + ": " + String.join(", ", d);
        new AlertDialog.Builder(this).setTitle(name(e) + ": " + title).setMessage(message)
                .setPositiveButton(getString(R.string.allow), (x, w) -> answer.accept(true))
                .setNegativeButton(getString(R.string.deny), (x, w) -> answer.accept(false))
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
                Tab tab = createTab(false, false);
                tab.home = false;
                tab.pending = true;
                view.post(() -> select(tab));
                return GeckoResult.fromValue(tab.session);
            }

            @Override
            public void onOpenOptionsPage(WebExtension source) { openOptions(source); }
        });
        for (Tab t : tabs) if (t.session != null) attachTabDelegate(t, extension);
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
        if (e.metaData.optionsPageUrl == null) toast(getString(R.string.no_options));
        else newTab(e.metaData.optionsPageUrl, false, false);
    }

    private void install(String url) {
        toast(getString(R.string.addon_downloading));
        runtime.getWebExtensionController()
                .install(url, WebExtensionController.INSTALLATION_METHOD_MANAGER)
                .accept(e -> {
                    toast(getString(R.string.installed) + ": " + name(e));
                    refreshExtensions();
                }, error -> toast(getString(R.string.install_failed)));
    }

    private void showExtensions() {
        LinearLayout body = column();
        Dialog[] dialog = new Dialog[1];
        for (WebExtension e : extensions.values()) {
            body.addView(row(R.drawable.ic_puzzle, name(e), e.metaData.enabled ? getString(R.string.on) : getString(R.string.off),
                    () -> { dialog[0].dismiss(); showExtension(e); }));
        }
        body.addView(row(R.drawable.ic_plus, getString(R.string.find_addon), null,
                () -> { dialog[0].dismiss(); load("https://addons.mozilla.org/android/"); }));
        dialog[0] = sheet(getString(R.string.my_addons), body);
    }

    private void showExtension(WebExtension e) {
        WebExtensionController controller = runtime.getWebExtensionController();
        int source = WebExtensionController.EnableSource.USER;
        LinearLayout body = column();
        Dialog[] dialog = new Dialog[1];
        body.addView(row(R.drawable.ic_puzzle, getString(R.string.open_popup), null, () -> {
            dialog[0].dismiss();
            WebExtension.Action action = actions.get(e.id);
            if (action != null) action.click();
            else toast(getString(R.string.no_popup));
        }));
        body.addView(row(R.drawable.ic_more, getString(R.string.settings), null, () -> { dialog[0].dismiss(); openOptions(e); }));
        body.addView(row(R.drawable.ic_shield, e.metaData.enabled ? getString(R.string.disable) : getString(R.string.enable), null, () -> {
            dialog[0].dismiss();
            (e.metaData.enabled ? controller.disable(e, source) : controller.enable(e, source))
                    .accept(x -> refreshExtensions());
        }));
        body.addView(row(R.drawable.ic_close, getString(R.string.remove), null, () -> {
            dialog[0].dismiss();
            controller.uninstall(e).accept(x -> refreshExtensions());
        }));
        dialog[0] = sheet(name(e), body);
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (findBar.getVisibility() == View.VISIBLE) closeFind();
            else if (current.canBack) back();
            else if (tabs.size() > 1) closeTab(current);
            else if (!current.home) goHome();
            else finish();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }
}
