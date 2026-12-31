package br.app.wifilivresp;

import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

/** Deliberately limited, fail-closed, single-page HTML forms. No script execution. */
final class PortalRecipe {
    static final int MAX_HTML = 256 * 1024;
    static final int MAX_FIELDS = 16;
    static final int MAX_VALUE = 512;
    static final class Field {
        final String name, type, label;
        Field(String name, String type, String label) { this.name=name; this.type=type; this.label=label; }
    }
    final String origin, pagePath, actionPath, fingerprint, description, button;
    final List<Field> fields;
    private final Map<String,String> automatic;
    private PortalRecipe(String origin,String pagePath,String actionPath,String fingerprint,String description,String button,
                         List<Field> fields,Map<String,String> automatic) {
        this.origin=origin; this.pagePath=pagePath; this.actionPath=actionPath; this.fingerprint=fingerprint;
        this.description=description; this.button=button;
        this.fields=Collections.unmodifiableList(fields); this.automatic=Collections.unmodifiableMap(automatic);
    }
    static URI https(String value) throws Exception {
        URI uri = new URI(value).normalize();
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost()==null || uri.getUserInfo()!=null
                || uri.getFragment()!=null || (uri.getPort()!=-1 && uri.getPort()!=443)
                || uri.getHost().endsWith(".") || uri.getHost().matches("[0-9.]+") || uri.getHost().contains(":")
                || uri.getHost().indexOf('.')<1 || value.length()>4096)
            throw new IllegalArgumentException("HTTPS portal required");
        return uri;
    }
    static String origin(URI uri) { return "https://" + uri.getHost().toLowerCase(Locale.ROOT); }
    static String path(URI uri) { return uri.getRawPath()==null||uri.getRawPath().isEmpty()?"/":uri.getRawPath(); }
    static boolean sameOrigin(URI a, URI b) { return origin(a).equals(origin(b)); }
    private static boolean risky(String value) {
        return value.toLowerCase(Locale.ROOT).matches("(?s).*(captcha|recaptcha|hcaptcha|turnstile|payment|pagamento|credit.?card|cart[aã]o|one.?time|\\botp\\b|\\bsms\\b|verification.?code|c[oó]digo de verifica[cç][aã]o|mfa|2fa|subscribe|assinatura paga).*");
    }
    private static String limited(String value, int max) {
        if (value.length()>max) throw new IllegalArgumentException("Field too large");
        return value;
    }
    static PortalRecipe parse(String address, String html) throws Exception {
        URI page=https(address);
        if (html.length()>MAX_HTML) throw new IllegalArgumentException("Page too large");
        Document doc=Jsoup.parse(html, address);
        if (doc.select("base, script, iframe, frame, object, embed, meta[http-equiv=refresh], input[form], button[form], textarea[form], select[form]").size()>0
                || risky(doc.text())
                || doc.select("[data-sitekey], input[autocomplete=one-time-code]").size()>0
                || doc.select("form").size()!=1) throw new IllegalArgumentException("Interactive portal");
        Element form=doc.selectFirst("form");
        if (form==null || !"post".equalsIgnoreCase(form.attr("method")) || form.hasAttr("onsubmit")
                || form.hasAttr("target") || form.hasAttr("novalidate") || form.hasAttr("onchange"))
            throw new IllegalArgumentException("Unsupported form");
        String enctype=form.attr("enctype");
        if (!enctype.isEmpty() && !"application/x-www-form-urlencoded".equalsIgnoreCase(enctype)) throw new IllegalArgumentException("Unsupported encoding");
        String action=form.attr("action");
        URI destination=https(new URL(new URL(address), action.isEmpty()?address:action).toExternalForm());
        if (!sameOrigin(page,destination) || destination.getRawQuery()!=null) throw new IllegalArgumentException("Unsafe form destination");
        if (!form.select("select, textarea, fieldset[disabled], input[disabled], button[disabled], [onclick], [onchange], [oninput], [formaction], [formmethod], [formenctype], [formtarget], [formnovalidate]").isEmpty())
            throw new IllegalArgumentException("Interactive controls");
        Map<String,String> automatic=new LinkedHashMap<>();
        List<Field> fields=new ArrayList<>();
        java.util.Set<String> names=new java.util.HashSet<>();
        StringBuilder schema=new StringBuilder(origin(page)).append('\n').append(path(page)).append('\n').append(path(destination))
                .append('\n').append(limited(form.text(),8192)).append('\n');
        String label="", button="";
        int submits=0, count=0;
        for (Element element:form.select("input, button")) {
            if (++count>MAX_FIELDS) throw new IllegalArgumentException("Too many fields");
            String tag=element.tagName(), type=element.attr("type").toLowerCase(Locale.ROOT), name=element.attr("name");
            if (type.isEmpty()) type="button".equals(tag)?"submit":"text";
            if ("submit".equals(type)) {
                if (++submits!=1) throw new IllegalArgumentException("Multiple submit choices");
                button=limited("button".equals(tag)?element.text():element.attr("value"),128);
                if (button.isEmpty()) button="Continuar";
                if (!name.isEmpty()) {
                    if (!name.matches("[A-Za-z0-9_.-]{1,64}") || !names.add(name) || risky(name)) throw new IllegalArgumentException("Ambiguous field");
                    automatic.put(name, limited(element.attr("value"),MAX_VALUE));
                }
                schema.append("submit:").append(name).append(':').append(element.attr("value")).append(':').append(button).append('\n');
                continue;
            }
            if (!"input".equals(tag) || !name.matches("[A-Za-z0-9_.-]{1,64}") || !names.add(name) || risky(name))
                throw new IllegalArgumentException("Unsupported field");
            if ("hidden".equals(type)) {
                // Hidden values (CSRF/session IDs) are fresh each time, never saved in the recipe.
                automatic.put(name, limited(element.attr("value"),4096));
                schema.append("hidden:").append(name).append('\n');
                continue;
            }
            if (!("text".equals(type)||"email".equals(type)||"tel".equals(type)||"password".equals(type)))
                throw new IllegalArgumentException("Interactive field");
            label="";
            String id=element.id();
            if (!id.isEmpty()) for (Element candidate:form.select("label[for]")) if (id.equals(candidate.attr("for"))) label=candidate.text();
            if (label.isEmpty() && element.parent()!=null && "label".equals(element.parent().tagName())) label=element.parent().text();
            if (label.isEmpty()) label=element.attr("placeholder");
            if (label.isEmpty()) label=name;
            label=limited(label,128);
            if (risky(label) || fields.size()>=5) throw new IllegalArgumentException("Interactive field");
            fields.add(new Field(name,type,label));
            schema.append(type).append(':').append(name).append(':').append(label).append('\n');
        }
        if (submits!=1 || risky(button)) throw new IllegalArgumentException("Manual confirmation required");
        // Include visible document text as a conservative change detector, not hidden tokens.
        String visible=limited(doc.text(),16384);
        schema.append(visible);
        for(Element link:doc.select("a[href]")) schema.append('\n').append(limited(link.attr("href"),2048));
        byte[] digest=MessageDigest.getInstance("SHA-256").digest(schema.toString().getBytes(StandardCharsets.UTF_8));
        String fingerprint=java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        return new PortalRecipe(origin(page),path(page),path(destination),fingerprint,visible,button,fields,automatic);
    }
    boolean matches(String expectedOrigin,String expectedPage,String expectedAction,String expectedFingerprint) {
        return origin.equals(expectedOrigin)&&pagePath.equals(expectedPage)&&actionPath.equals(expectedAction)&&fingerprint.equals(expectedFingerprint);
    }
    Map<String,String> submission(Map<String,String> entered) {
        if (entered.size()!=fields.size()) throw new IllegalArgumentException("Missing field");
        Map<String,String> form=new LinkedHashMap<>(automatic);
        for (Field field:fields) {
            String value=entered.get(field.name);
            if (value==null || value.length()>MAX_VALUE || value.indexOf('\r')>=0 || value.indexOf('\n')>=0)
                throw new IllegalArgumentException("Invalid field value");
            form.put(field.name,value);
        }
        return form;
    }
}
