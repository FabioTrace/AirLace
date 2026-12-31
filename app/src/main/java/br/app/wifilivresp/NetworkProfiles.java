package br.app.wifilivresp;

import android.content.Context;
import android.content.SharedPreferences;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.Set;
import java.util.TreeSet;
import org.json.JSONObject;

/** Explicit local authorization; never learns or uploads profiles in the background. */
final class NetworkProfiles {
    static final String BUILTIN = "WiFiLivreSP";
    private static final int MAX_NETWORKS = 24;
    private static volatile String learning = "";
    private NetworkProfiles() {}
    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences("network_profiles", Context.MODE_PRIVATE);
    }
    static boolean validSsid(String value) {
        if (value == null || value.isEmpty() || value.equalsIgnoreCase("<unknown ssid>")
                || value.equalsIgnoreCase("DIRECT-LK") || value.getBytes(StandardCharsets.UTF_8).length > 32) return false;
        for (int i=0; i<value.length(); i++) if (Character.isISOControl(value.charAt(i))) return false;
        return true;
    }
    static String normalize(String value) {
        if (value == null) return "";
        if (value.length() >= 2 && value.charAt(0) == '"' && value.charAt(value.length()-1) == '"')
            value = value.substring(1, value.length()-1);
        return validSsid(value) ? value : "";
    }
    static Set<String> all(Context c) {
        Set<String> defaults = new HashSet<>();
        defaults.add(BUILTIN);
        return new TreeSet<>(prefs(c).getStringSet("allowed", defaults));
    }
    static boolean allowed(Context c, String ssid) {
        return validSsid(ssid) && all(c).contains(ssid);
    }
    static synchronized boolean allow(Context c, String ssid) {
        if (!validSsid(ssid)) return false;
        Set<String> set = all(c);
        if (set.contains(ssid)) return true;
        if (set.size() >= MAX_NETWORKS) return false;
        set.add(ssid);
        return prefs(c).edit().putStringSet("allowed", set).commit();
    }
    static synchronized boolean remove(Context c, String ssid) {
        Set<String> set = all(c);
        set.remove(ssid);
        String name = key(ssid);
        boolean ok = prefs(c).edit().putStringSet("allowed", set).remove(name).remove(name+"_paused").commit();
        if (ok) SecureStore.forget("portals", name);
        return ok;
    }
    static boolean builtin(String ssid) { return BUILTIN.equals(ssid); }
    static boolean learning(String ssid) { return !ssid.isEmpty() && ssid.equals(learning); }
    static void beginLearning(String ssid) { learning = ssid; }
    static void endLearning(String ssid) { if (ssid.equals(learning)) learning = ""; }
    static boolean hasRecipe(Context c, String ssid) { return prefs(c).contains(key(ssid)); }
    static boolean paused(Context c,String ssid) {return prefs(c).getBoolean(key(ssid)+"_paused",false);}
    static boolean pause(Context c,String ssid){return prefs(c).edit().putBoolean(key(ssid)+"_paused",true).commit();}
    static JSONObject recipe(Context c, String ssid) {
        if (!allowed(c, ssid) || builtin(ssid) || paused(c,ssid)) return null;
        try {
            String raw = SecureStore.read(prefs(c), "portals", key(ssid), "");
            return raw.isEmpty() ? null : new JSONObject(raw);
        } catch (Exception bad) { return null; }
    }
    static synchronized boolean saveRecipe(Context c, String ssid, JSONObject recipe) {
        return allowed(c, ssid) && !builtin(ssid) && SecureStore.put(prefs(c), "portals", key(ssid), recipe.toString());
    }
    static synchronized boolean forgetRecipe(Context c, String ssid) {
        String name = key(ssid);
        boolean ok = prefs(c).edit().remove(name).remove(name+"_paused").commit();
        if (ok) SecureStore.forget("portals", name);
        return ok;
    }
    private static String key(String ssid) {
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256").digest(ssid.getBytes(StandardCharsets.UTF_8));
            return "recipe_" + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        } catch (Exception impossible) { throw new IllegalStateException(impossible); }
    }
}
