package br.app.wifilivresp;

import android.net.Network;
import android.content.Context;
import android.os.SystemClock;
import org.json.JSONObject;
import org.json.JSONException;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Captura Aruba/HPE convertida em cliente HTTP. Sem cookies ou senhas persistentes. */
final class PortalClient {
    private static final String PORTAL_HOST = "naw2.cloudguest.central.arubanetworks.com";
    private static final String HPE_HOST = "securelogin.hpe.com";
    private static final String BASE = "https://" + PORTAL_HOST;
    private static final String SCOPE = "/portal/scope.cust-55f705926c7711ef8a0a9eece76bbb6f/GUEST_ACCESS";
    private static final String REG = BASE + SCOPE + "/register";
    private static final String NETWORK_LOGIN = SCOPE + "/network-login";
    private static final String AFTER = SCOPE + "/after-network-login";
    private volatile boolean cancelled;
    private volatile HttpURLConnection activeConnection;
    private long retryAfterMs;
    private String portalLocation = "";
    private String genericOrigin = "";
    private java.net.CookieManager genericCookies;
    long retryAfterMs() { return retryAfterMs; }
    private final Network wifi;
    private final Map<String,String> cookies = new LinkedHashMap<>();
    private final String phone;
    private final Context diagnosticContext;

    enum Access { ONLINE, BLOCKED, UNKNOWN }
    static final class LoginResult {
        final boolean verified;
        final String summary;
        LoginResult(boolean yes, String message) { verified = yes; summary = message; }
    }
    static final class PortalException extends Exception {
        final int httpCode;
        PortalException(String msg) { super(msg); httpCode = -1; }
        PortalException(String msg, int httpCode) { super(msg); this.httpCode = httpCode; }
    }

    PortalClient(Network wifi, String phone, Context context) {
        this.wifi = wifi;
        this.phone = phone;
        this.diagnosticContext = context.getApplicationContext();
    }

    private void recordEvent(String code, String details) {
        DiagnosticLog.event(diagnosticContext, code, details);
    }

    /** Abort in-flight network I/O when the user presses Parar. */
    void cancel() {
        cancelled = true;
        HttpURLConnection c = activeConnection;
        if (c != null) c.disconnect();
    }

    Access checkAccess() {
        portalLocation = "";
        genericCookies = null;
        genericOrigin = "";
        boolean blocked = false;
        boolean clearHttp = false;
        // Always use the Wi-Fi Network, never the phone's cellular default route.
        String[] httpProbes = {
                "http://connectivitycheck.gstatic.com/generate_204",
                "http://www.google.com/generate_204"
        };
        for (int i = 0; i < httpProbes.length; i++) {
            String address = httpProbes[i];
            String source = i == 0 ? "gstatic" : "google_http";
            HttpURLConnection c = null;
            try {
                c = open(address, "GET", null, null);
                int code = c.getResponseCode();
                if (portalLocation.isEmpty() && code >= 300 && code < 400) {
                    try {
                        String location = resolve(address, c.getHeaderField("Location"));
                        PortalRecipe.https(location);
                        portalLocation = location;
                    } catch (Exception ignored) { /* HTTP-only portals require manual login. */ }
                }
                recordEvent("HTTP_PROBE", "source=" + source + " result=" + code
                        + " redirect=" + redirectionType(c.getHeaderField("Location")));
                if (code == 204) {
                    clearHttp = true;
                    break;
                }
                if ((code >= 200 && code < 400) || code == 511) blocked = true;
            } catch (IOException ignored) {
                recordEvent("HTTP_PROBE", "source=" + source + " error=" + ignored.getClass().getSimpleName());
                // DNS and outages alone are not proof that registration is required.
            } finally {
                if (c != null) {
                    c.disconnect();
                    if (activeConnection == c) activeConnection = null;
                }
            }
        }
        // HTTP 204 can be whitelisted by a hotspot even when other sites are blocked.
        // Require a real HTTPS response to mark internet access as confirmed.
        if (clearHttp || !blocked) {
            HttpURLConnection secure = null;
            try {
                secure = open("https://www.google.com/generate_204", "GET", null, null);
                int code = secure.getResponseCode();
                recordEvent("HTTPS_PROBE", "source=google_https result=" + code);
                if (code == 204) return Access.ONLINE;
                if ((code >= 200 && code < 400) || code == 511) blocked = true;
            } catch (IOException ignored) {
                recordEvent("HTTPS_PROBE", "source=google_https error=" + ignored.getClass().getSimpleName());
                // Could be restricted HTTPS, captive redirection, or a normal outage.
            } finally {
                if (secure != null) secure.disconnect();
                if (activeConnection == secure) activeConnection = null;
            }
        }
        recordEvent("ACCESS_RESULT", "result=" + (blocked ? "BLOCKED" : "UNKNOWN"));
        return blocked ? Access.BLOCKED : Access.UNKNOWN;
    }

    LoginResult authenticate() throws IOException, JSONException, PortalException {
        if (!phone.matches("[0-9]{11}")) throw new PortalException("Telefone precisa ter 11 digitos.");
        recordEvent("PORTAL_FLOW", "stage=begin");
        // Sessao sempre nova. Nunca recupera tokens de HAR, cache ou outra execucao.
        cookies.clear();
        HttpResult regPage = getRegisterPage();
        JSONObject cfg = config(regPage.body);
        JSONObject page = cfg.optJSONObject("page");
        if (page == null) throw new PortalException("Configuracao de cadastro ausente.");
        String csrf = page.optString("csrf_token", "");
        if (csrf.isEmpty()) throw new PortalException("CSRF nao encontrado no cadastro.");
        String registerUrl = resolve(regPage.url, page.optString("register_url", REG));
        if (!isUrl(registerUrl, PORTAL_HOST, SCOPE + "/register")) {
            throw new PortalException("Endereco do cadastro nao confere.");
        }
        LinkedHashMap<String,String> form = new LinkedHashMap<>();
        form.put("csrf_token", csrf);
        form.put("username_type", "phone");
        form.put("username", "+55" + phone);
        HttpResult registered = request(registerUrl, "POST", encode(form), regPage.url, BASE);
        if (registered.code != 302 && registered.code != 303) {
            throw new PortalException("Cadastro falhou.", registered.code);
        }
        String next = resolve(registerUrl, registered.location);
        if (!isUrl(next, PORTAL_HOST, NETWORK_LOGIN)) {
            throw new PortalException("Redirecionamento do cadastro inesperado.");
        }
        HttpResult loginPage = request(next, "GET", null, regPage.url, null);
        if (loginPage.code != 200) throw new PortalException("Pagina de login recusada.", loginPage.code);
        JSONObject net = config(loginPage.body).optJSONObject("network_login");
        if (net == null) throw new PortalException("Credenciais HPE nao geradas pelo portal.");
        String hpeUrl = net.optString("action", "");
        if (!isUrl(hpeUrl, HPE_HOST, "/cgi-bin/login") || !"POST".equalsIgnoreCase(net.optString("method"))) {
            throw new PortalException("Destino/metodo HPE inesperado.");
        }
        String finalUrl = net.optString("continue_url", "");
        if (!isUrl(finalUrl, PORTAL_HOST, AFTER)) {
            throw new PortalException("URL final de autenticacao inesperada.");
        }
        JSONObject fields = net.optJSONObject("form_fields");
        if (fields == null || fields.length() != 5) throw new PortalException("Formulario HPE alterado.");
        LinkedHashMap<String,String> hpeForm = new LinkedHashMap<>();
        for (String key : new String[]{"user", "password", "cmd", "Login", "url"}) {
            Object v = fields.opt(key);
            if (!(v instanceof String)) throw new PortalException("Campo HPE invalido: " + key);
            hpeForm.put(key, (String) v);
        }
        if (!finalUrl.equals(hpeForm.get("url"))) throw new PortalException("Retorno HPE divergente.");
        HttpResult hpe = request(hpeUrl, "POST", encode(hpeForm), BASE + "/", BASE);
        if (hpe.code != 200 && hpe.code != 302 && hpe.code != 303) {
            throw new PortalException("Login HPE falhou.", hpe.code);
        }
        HttpResult finalPage = request(finalUrl, "GET", null, next, null);
        if (finalPage.code != 200 && finalPage.code != 302 && finalPage.code != 303) {
            throw new PortalException("Finalizacao recusada.", finalPage.code);
        }
        // Sem seguir o redirecionamento para site externo da prefeitura.
        Access access = checkAccess();
        if (access == Access.ONLINE) {
            recordEvent("PORTAL_FLOW", "stage=verified");
            return new LoginResult(true, "Login confirmado (HTTP 204).");
        }
        recordEvent("PORTAL_FLOW", "stage=finished_without_external_access access=" + access.name());
        return new LoginResult(false, "Portal enviado; internet ainda nao confirmada (" + access + ").");
    }

    boolean canLearn() { return !portalLocation.isEmpty(); }

    private PortalRecipe genericPage(String approvedOrigin, String approvedPath) throws Exception {
        if (!canLearn()) throw new PortalException("Portal HTTPS não identificado.");
        java.net.URI initial = PortalRecipe.https(portalLocation);
        String origin = PortalRecipe.origin(initial);
        if (approvedOrigin != null && !origin.equals(approvedOrigin))
            throw new PortalException("O domínio do portal mudou.", -2);
        genericOrigin = origin;
        genericCookies = new java.net.CookieManager(null, java.net.CookiePolicy.ACCEPT_ORIGINAL_SERVER);
        String current = initial.toString();
        for (int i=0; i<4; i++) {
            java.net.URI address = PortalRecipe.https(current);
            if (!origin.equals(PortalRecipe.origin(address))) throw new PortalException("Redirecionamento não autorizado.", -2);
            HttpResult r = request(current, "GET", null, null, null);
            if (r.code == 200) {
                PortalRecipe recipe;
                try { recipe=PortalRecipe.parse(current,r.body); }
                catch (Exception unsupported) { throw new PortalException("O portal não é compatível ou mudou.",-2); }
                if (approvedPath != null && !recipe.pagePath.equals(approvedPath)) throw new PortalException("O caminho do portal mudou.",-2);
                return recipe;
            }
            if (r.code != 301 && r.code != 302 && r.code != 303) throw new PortalException("Página indisponível.", r.code);
            current = resolve(current, r.location);
        }
        throw new PortalException("Redirecionamentos excessivos.");
    }

    PortalRecipe learn() throws Exception {
        if (checkAccess() != Access.BLOCKED) throw new PortalException("Não há bloqueio de portal confirmado.");
        return genericPage(null, null);
    }

    LoginResult authenticateGeneric(JSONObject saved) throws Exception {
        if (saved.optInt("version",0) != 1) throw new PortalException("Perfil incompatível.");
        JSONObject stored = saved.getJSONObject("fields");
        Map<String,String> values = new LinkedHashMap<>();
        java.util.Iterator<String> keys = stored.keys();
        while (keys.hasNext()) {
            String name = keys.next();
            values.put(name, stored.getString(name));
        }
        return submitGeneric(saved.getString("origin"), saved.getString("page"), saved.getString("action"),
                saved.getString("fingerprint"), values);
    }

    LoginResult submitGeneric(String origin, String page, String action, String fingerprint,
                              Map<String,String> entered) throws Exception {
        // Refetch the page and cookies: never replay a saved session or hidden token.
        PortalRecipe current = genericPage(origin, page);
        if (!current.matches(origin, page, action, fingerprint))
            throw new PortalException("O formulário mudou; configure novamente.",-2);
        String destination = origin + action;
        java.net.URI uri = PortalRecipe.https(destination);
        if (!origin.equals(PortalRecipe.origin(uri))) throw new PortalException("Destino inválido.");
        HttpResult r = request(destination, "POST", encode(current.submission(entered)), origin + page, origin);
        if (r.code != 200 && r.code != 204 && r.code != 301 && r.code != 302 && r.code != 303)
            throw new PortalException("Portal recusou o acesso.", r.code);
        // No credential repost on 307/308, no request to a different origin after submission.
        String location = r.location;
        for (int i=0; i<3 && (r.code==301 || r.code==302 || r.code==303) && !location.isEmpty(); i++) {
            String next = resolve(r.url, location);
            java.net.URI nextUri;
            try { nextUri=PortalRecipe.https(next); } catch (Exception bad) { break; }
            if (!origin.equals(PortalRecipe.origin(nextUri))) break;
            r = request(next, "GET", null, null, null);
            if (r.code >= 400) throw new PortalException("Portal recusou o acesso.", r.code);
            location = r.location;
        }
        genericCookies = null;
        genericOrigin = "";
        boolean verified = checkAccess() == Access.ONLINE;
        return new LoginResult(verified, verified ? "Acesso confirmado." : "Acesso não confirmado.");
    }

    private HttpResult getRegisterPage() throws IOException, PortalException {
        String current = REG;
        for (int i = 0; i < 4; i++) {
            if (!isPortalUrl(current)) throw new PortalException("Redirect de cadastro saiu do portal.");
            HttpResult r = request(current, "GET", null, BASE + "/", null);
            if (r.code == 200) return r;
            if (r.code != 301 && r.code != 302 && r.code != 303) {
                throw new PortalException("Pagina de cadastro recusada.", r.code);
            }
            current = resolve(current, r.location);
        }
        throw new PortalException("Redirecionamentos excessivos no cadastro.");
    }

    private JSONObject config(String html) throws PortalException {
        String json=PortalJson.extract(html);
        if(json==null)throw new PortalException("Configuracao HTML do Aruba nao encontrada.");
        try { return new JSONObject(json); }
        catch (JSONException e) { throw new PortalException("Configuracao HTML do Aruba invalida."); }
    }

    private HttpResult request(String url, String method, String body, String referer, String origin) throws IOException {
        long began = SystemClock.elapsedRealtime();
        HttpURLConnection c = open(url, method, body, referer);
        try {
            if (origin != null) c.setRequestProperty("Origin", origin);
            if (body != null) {
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8");
                c.setFixedLengthStreamingMode(bytes.length);
                try (OutputStream out = c.getOutputStream()) { out.write(bytes); }
            }
            int code = c.getResponseCode();
            if (code >= 400) {
                retryAfterMs = RecoveryPolicy.serverDelay(c.getHeaderField("Retry-After"),
                        System.currentTimeMillis());
            }
            if (genericCookies != null && "https".equalsIgnoreCase(new URL(url).getProtocol()) && genericOrigin.equals("https://" + new URL(url).getHost().toLowerCase(java.util.Locale.ROOT))) {
                try { genericCookies.put(java.net.URI.create(url), c.getHeaderFields()); }
                catch (IllegalArgumentException bad) { throw new IOException("Invalid portal cookies", bad); }
            } else if (genericCookies == null) saveCookies(c, new URL(url).getHost());
            String location = c.getHeaderField("Location");
            recordEvent("PORTAL_HTTP", "stage=" + stageOf(url, method) + " code=" + code
                    + " ms=" + (SystemClock.elapsedRealtime() - began)
                    + " redirect=" + redirectionType(location));
            // Do not let an error while reading an error body hide a 403 or 429.
            if (code >= 400) return new HttpResult(url, code, "", "");
            InputStream in = c.getInputStream();
            String response = readLimited(in);
            return new HttpResult(url, code, location == null ? "" : location, response);
        } finally {
            c.disconnect();
            if (activeConnection == c) activeConnection = null;
        }
    }

    private HttpURLConnection open(String url, String method, String body, String referer) throws IOException {
        if (cancelled || Thread.currentThread().isInterrupted())
            throw new java.io.InterruptedIOException("AirLace stopped");
        HttpURLConnection c = (HttpURLConnection) wifi.openConnection(new URL(url));
        activeConnection = c;
        if (cancelled) {
            c.disconnect();
            throw new java.io.InterruptedIOException("AirLace stopped");
        }
        c.setRequestMethod(method);
        if (url.endsWith("/generate_204")) {
            c.setConnectTimeout(4000);
            c.setReadTimeout(4500);
        } else {
            c.setConnectTimeout(9000);
            c.setReadTimeout(12000);
        }
        c.setInstanceFollowRedirects(false);
        c.setUseCaches(false);
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 Chrome/121.0.0.0 Mobile Safari/537.36");
        c.setRequestProperty("Accept", "text/html,application/xhtml+xml,application/json,*/*;q=0.8");
        c.setRequestProperty("Accept-Language", "pt-BR,pt;q=0.9,en;q=0.7");
        if (referer != null) c.setRequestProperty("Referer", referer);
        if (genericCookies != null && "https".equalsIgnoreCase(new URL(url).getProtocol()) && genericOrigin.equals("https://" + new URL(url).getHost().toLowerCase(java.util.Locale.ROOT))) {
            Map<String,List<String>> headers = genericCookies.get(java.net.URI.create(url), java.util.Collections.emptyMap());
            for (Map.Entry<String,List<String>> header : headers.entrySet()) {
                if ("Cookie".equalsIgnoreCase(header.getKey()) && !header.getValue().isEmpty())
                    c.setRequestProperty("Cookie", android.text.TextUtils.join("; ", header.getValue()));
            }
        } else if (genericCookies == null && new URL(url).getHost().equals(PORTAL_HOST) && !cookies.isEmpty()) {
            StringBuilder value = new StringBuilder();
            for (Map.Entry<String,String> e : cookies.entrySet()) {
                if (value.length() > 0) value.append("; ");
                value.append(e.getKey()).append('=').append(e.getValue());
            }
            c.setRequestProperty("Cookie", value.toString());
        }
        return c;
    }

    private void saveCookies(HttpURLConnection c, String host) {
        if (!PORTAL_HOST.equals(host)) return;
        for (Map.Entry<String, List<String>> header : c.getHeaderFields().entrySet()) {
            if (header.getKey() == null || !header.getKey().equalsIgnoreCase("Set-Cookie")) continue;
            for (String cookie : header.getValue()) {
                String pair = cookie.split(";", 2)[0].trim();
                int eq = pair.indexOf('=');
                if (eq <= 0) continue;
                String name = pair.substring(0, eq).trim();
                String value = pair.substring(eq + 1);
                if (name.matches("[A-Za-z0-9_-]{1,60}")) cookies.put(name, value);
            }
        }
    }

    private static String stageOf(String url, String method) {
        try {
            URL parsed = new URL(url);
            String host = parsed.getHost();
            String path = parsed.getPath();
            if ("securelogin.hpe.com".equalsIgnoreCase(host)) return "hpe_post";
            if (!PORTAL_HOST.equalsIgnoreCase(host)) return "other";
            if (path.endsWith("/register")) return "POST".equals(method) ? "register_post" : "register_get";
            if (path.endsWith("/network-login")) return "network_login_get";
            if (path.endsWith("/after-network-login")) return "after_login_get";
            if (path.endsWith("/capture")) return "capture_get";
            return "aruba_other";
        } catch (Exception ignored) { return "unknown"; }
    }
    private static String redirectionType(String location) {
        if (location == null || location.isEmpty()) return "none";
        try {
            String lower = location.toLowerCase(java.util.Locale.ROOT);
            if (lower.contains("/capture")) return "aruba_capture";
            if (lower.contains("/network-login")) return "aruba_network_login";
            if (lower.contains("/register")) return "aruba_register";
            URL u = new URL(location);
            if (PORTAL_HOST.equalsIgnoreCase(u.getHost())) return "aruba_other";
            if (HPE_HOST.equalsIgnoreCase(u.getHost())) return "hpe";
            return "other_host";
        } catch (Exception ignored) { return "relative_or_unknown"; }
    }

    private static String readLimited(InputStream in) throws IOException {
        if (in == null) return "";
        try (InputStream stream = in; ByteArrayOutputStream b = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = stream.read(buf)) != -1) {
                if (b.size() + n > 1024 * 1024) throw new IOException("HTTP response too large");
                b.write(buf, 0, n);
            }
            return b.toString("UTF-8");
        }
    }
    private static String encode(Map<String,String> data) throws IOException {
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String,String> item : data.entrySet()) {
            if (b.length() > 0) b.append('&');
            b.append(URLEncoder.encode(item.getKey(), "UTF-8"));
            b.append('=');
            b.append(URLEncoder.encode(item.getValue(), "UTF-8"));
        }
        return b.toString();
    }
    private static String resolve(String base, String rel) throws IOException {
        if (rel == null || rel.isEmpty()) return "";
        return new URL(new URL(base), rel).toExternalForm();
    }
    private static boolean isPortalUrl(String url) {
        try { URL u = new URL(url); return "https".equals(u.getProtocol()) && u.getUserInfo()==null && (u.getPort()==-1||u.getPort()==443) && PORTAL_HOST.equalsIgnoreCase(u.getHost()) && u.getPath().startsWith(SCOPE+"/"); }
        catch (Exception e) { return false; }
    }
    private static boolean isUrl(String url, String host, String path) {
        try { URL u = new URL(url); return "https".equals(u.getProtocol()) && u.getUserInfo()==null && host.equalsIgnoreCase(u.getHost()) && path.equals(u.getPath()) && (u.getPort() == -1 || u.getPort() == 443); }
        catch (Exception e) { return false; }
    }
    private static final class HttpResult {
        final String url, location, body;
        final int code;
        HttpResult(String url, int code, String location, String body) {
            this.url = url; this.code = code; this.location = location; this.body = body;
        }
    }
}
