package com.tarayici.app;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;

/** Yer imleri ve gecmis. En yeni kayit basta. */
final class Store {
    static final class Item {
        final String title, url;
        Item(String title, String url) { this.title = title; this.url = url; }
    }

    private final SharedPreferences prefs;

    Store(Context context) { prefs = context.getSharedPreferences("veri", Context.MODE_PRIVATE); }

    List<Item> list(String key) {
        List<Item> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs.getString(key, "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                out.add(new Item(o.optString("t"), o.optString("u")));
            }
        } catch (JSONException ignored) { }
        return out;
    }

    void add(String key, String title, String url) {
        List<Item> items = list(key);
        items.removeIf(i -> i.url.equals(url));
        items.add(0, new Item(title, url));
        if (items.size() > 500) items = items.subList(0, 500);
        save(key, items);
    }

    void remove(String key, String url) {
        List<Item> items = list(key);
        items.removeIf(i -> i.url.equals(url));
        save(key, items);
    }

    void clear(String key) { prefs.edit().remove(key).apply(); }

    private void save(String key, List<Item> items) {
        JSONArray a = new JSONArray();
        for (Item i : items) {
            try { a.put(new JSONObject().put("t", i.title).put("u", i.url)); }
            catch (JSONException ignored) { }
        }
        prefs.edit().putString(key, a.toString()).apply();
    }
}
