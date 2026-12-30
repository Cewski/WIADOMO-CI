package pl.piotr.wiadomosci;

import java.net.InetAddress;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Czysta logika linków i metadanych podglądu (bez zależności od Androida,
 * testowalna na JVM): wykrywanie URL-i, parsowanie Open Graph / Twitter Card
 * z HTML oraz rozpoznawanie adresów prywatnych (ochrona SSRF).
 */
public final class LinkMeta {
    private LinkMeta() {}

    public static final class Meta {
        public String url = "";
        public String domain = "";
        public String title = "";
        public String description = "";
        public String imageUrl = "";
        public boolean hasContent() {
            return !title.isEmpty() || !description.isEmpty() || !imageUrl.isEmpty();
        }
    }

    public static final class Found {
        public final int start;
        public final int end;
        public final String text;
        public final String href;
        Found(int s, int e, String t, String h) { start = s; end = e; text = t; href = h; }
    }

    // http(s)://... albo www.... ; znaki końcowe interpunkcji odcinamy osobno.
    private static final Pattern URL_PATTERN = Pattern.compile(
            "(?i)\\b(?:https?://|www\\.)[^\\s<>\"'\\[\\]{}|\\\\^`]+");
    // Goła domena bez schematu i bez www, np. allegro.pl/oferta/123
    // albo m.bank.pl — częsta forma linku wklejonego w treść SMS-a.
    // Wymagamy znanego TLD, żeby nie łapać zwykłych zdań z kropką.
    private static final Pattern DOMAIN_PATTERN = Pattern.compile(
            "(?i)(?<![\\w@.\\-/])(?:[a-z0-9](?:[a-z0-9-]*[a-z0-9])?\\.)+"
            + "(?:pl|com|net|org|eu|io|co|me|tv|info|biz|gov|edu|dev|app|"
            + "online|shop|store|site|xyz|de|uk|cz|sk|ua|lt|lv|ee|fr|it|es|nl)"
            + "(?![\\w-])(?:/[^\\s<>\"'\\[\\]{}|\\\\^`]*)?");
    private static final Pattern EMAIL_PATTERN = Pattern.compile(
            "(?i)\\b[A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,}\\b");
    // Numer telefonu: opcjonalny + i kierunkowy, co najmniej 9 cyfr łącznie.
    private static final Pattern PHONE_PATTERN = Pattern.compile(
            "(?<![\\w+])\\+?\\d[\\d \\-]{7,}\\d(?![\\w])");

    /** Wszystkie klikalne elementy w tekście: URL-e, e-maile, numery telefonu. */
    public static List<Found> findLinks(String text) {
        List<Found> out = new ArrayList<>();
        if (text == null || text.isEmpty()) return out;
        Matcher m = URL_PATTERN.matcher(text);
        while (m.find()) {
            int start = m.start();
            int end = trimUrlEnd(text, m.start(), m.end());
            if (end <= start) continue;
            String shown = text.substring(start, end);
            String href = shown.toLowerCase(Locale.ROOT).startsWith("www.")
                    ? "https://" + shown : shown;
            out.add(new Found(start, end, shown, href));
        }
        Matcher d = DOMAIN_PATTERN.matcher(text);
        while (d.find()) {
            if (overlaps(out, d.start(), d.end())) continue;
            int end = trimUrlEnd(text, d.start(), d.end());
            if (end <= d.start()) continue;
            String shown = text.substring(d.start(), end);
            out.add(new Found(d.start(), end, shown, "https://" + shown));
        }
        Matcher e = EMAIL_PATTERN.matcher(text);
        while (e.find()) {
            if (overlaps(out, e.start(), e.end())) continue;
            out.add(new Found(e.start(), e.end(), e.group(), "mailto:" + e.group()));
        }
        Matcher p = PHONE_PATTERN.matcher(text);
        while (p.find()) {
            if (overlaps(out, p.start(), p.end())) continue;
            String digits = p.group().replaceAll("[^0-9+]", "");
            int digitCount = digits.replace("+", "").length();
            if (digitCount < 9 || digitCount > 15) continue;
            out.add(new Found(p.start(), p.end(), p.group(), "tel:" + digits));
        }
        out.sort((a, b) -> Integer.compare(a.start, b.start));
        return out;
    }

    /**
     * Pierwszy adres HTTPS w tekście (do karty podglądu) albo null.
     * Podgląd pobieramy wyłącznie po HTTPS (network_security_config:
     * cleartext zabroniony); link http:// nadal jest wykrywany przez
     * findLinks i klikalny, ale nie dostaje karty podglądu.
     */
    public static String firstWebUrl(String text) {
        for (Found f : findLinks(text)) {
            if (f.href.startsWith("https://")) return f.href;
        }
        return null;
    }

    private static boolean overlaps(List<Found> list, int s, int e) {
        for (Found f : list) if (s < f.end && e > f.start) return true;
        return false;
    }

    /** Odcina interpunkcję na końcu URL-a, zachowując zbilansowane nawiasy. */
    static int trimUrlEnd(String text, int start, int end) {
        while (end > start) {
            char c = text.charAt(end - 1);
            if (".,;:!?…\"'»”’".indexOf(c) >= 0) { end--; continue; }
            if (c == ')' || c == ']' || c == '}') {
                char open = c == ')' ? '(' : c == ']' ? '[' : '{';
                int opens = 0, closes = 0;
                for (int i = start; i < end; i++) {
                    if (text.charAt(i) == open) opens++;
                    else if (text.charAt(i) == c) closes++;
                }
                if (closes > opens) { end--; continue; }
            }
            break;
        }
        return end;
    }

    public static String domainOf(String url) {
        try {
            String host = new URI(url).getHost();
            if (host == null) return "";
            host = host.toLowerCase(Locale.ROOT);
            if (host.startsWith("www.")) host = host.substring(4);
            return host;
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * Czy host jest lokalny/prywatny — takich adresów nie pobieramy (SSRF).
     * Sprawdza nazwę oraz wszystkie adresy IP, na które się rozwiązuje.
     */
    public static boolean isBlockedHost(String host) {
        if (host == null || host.isEmpty()) return true;
        String h = host.toLowerCase(Locale.ROOT);
        if (h.equals("localhost") || h.endsWith(".localhost") || h.endsWith(".local")
                || h.endsWith(".internal") || h.endsWith(".home") || h.endsWith(".lan")) {
            return true;
        }
        try {
            InetAddress[] addrs = InetAddress.getAllByName(host);
            if (addrs.length == 0) return true;
            for (InetAddress a : addrs) {
                if (a.isLoopbackAddress() || a.isSiteLocalAddress()
                        || a.isLinkLocalAddress() || a.isMulticastAddress()
                        || a.isAnyLocalAddress()) {
                    return true;
                }
                // Zakresy prywatne/niepubliczne, których isSiteLocalAddress
                // nie łapie (CGNAT, dokumentacja, NAT64, 6to4 z prywatnym
                // IPv4 itd. — audyt S7).
                if (isBlockedAddressBytes(a.getAddress())) return true;
            }
        } catch (Exception e) {
            return true; // nie rozwiązuje się — nie pobieramy
        }
        return false;
    }


    /**
     * Czy adres IP (bajty z InetAddress.getAddress) jest w zakresie
     * niepublicznym. Wydzielone do testów JVM.
     */
    static boolean isBlockedAddressBytes(byte[] b) {
        if (b == null) return true;
        if (b.length == 4) {
            return isBlockedIpv4(b[0] & 0xff, b[1] & 0xff,
                    b[2] & 0xff, b[3] & 0xff);
        }
        if (b.length != 16) return true;
        int b0 = b[0] & 0xff, b1 = b[1] & 0xff, b2 = b[2] & 0xff, b3 = b[3] & 0xff;
        // ::/128 (nieokreślony) i ::1/128 (loopback) łapią też
        // isAnyLocalAddress/isLoopbackAddress, ale sprawdzamy wprost.
        boolean allZero = true;
        for (int i = 0; i < 15; i++) if (b[i] != 0) { allZero = false; break; }
        if (allZero && (b[15] == 0 || b[15] == 1)) return true;
        // ::ffff:a.b.c.d — IPv4 osadzony w IPv6 (mapowany).
        boolean mapped = true;
        for (int i = 0; i < 10; i++) if (b[i] != 0) { mapped = false; break; }
        if (mapped && (b[10] & 0xff) == 0xff && (b[11] & 0xff) == 0xff) {
            return isBlockedIpv4(b[12] & 0xff, b[13] & 0xff,
                    b[14] & 0xff, b[15] & 0xff);
        }
        // fc00::/7 unique local, fe80::/10 link local,
        // fec0::/10 site local (wycofany, nadal spotykany w LAN).
        if ((b0 & 0xfe) == 0xfc) return true;
        if (b0 == 0xfe && (b1 & 0xc0) == 0x80) return true;
        if (b0 == 0xfe && (b1 & 0xc0) == 0xc0) return true;
        // ff00::/8 multicast.
        if (b0 == 0xff) return true;
        // 64:ff9b::/96 NAT64 (osadza IPv4, np. 64:ff9b::a9fe:a9fe
        // to 169.254.169.254) oraz 64:ff9b:1::/48 lokalny NAT64.
        if (b0 == 0x00 && b1 == 0x64 && b2 == 0xff && b3 == 0x9b) return true;
        // 100::/64 discard-only.
        if (b0 == 0x01 && b1 == 0x00 && b2 == 0x00 && b3 == 0x00
                && b[4] == 0 && b[5] == 0 && b[6] == 0 && b[7] == 0) return true;
        // 2001:db8::/32 dokumentacja, 2001:2::/48 benchmarking.
        if (b0 == 0x20 && b1 == 0x01 && b2 == 0x0d && b3 == 0xb8) return true;
        if (b0 == 0x20 && b1 == 0x01 && b2 == 0x00 && b3 == 0x02
                && b[4] == 0 && b[5] == 0) return true;
        // 2002::/16 6to4: bajty 2-5 to osadzony adres IPv4 routera;
        // blokujemy, gdy ten IPv4 jest niepubliczny.
        if (b0 == 0x20 && b1 == 0x02) {
            return isBlockedIpv4(b2, b3, b[4] & 0xff, b[5] & 0xff);
        }
        return false;
    }

    /** Zakresy IPv4 niepubliczne (prywatne, CGNAT, dokumentacja itd.). */
    static boolean isBlockedIpv4(int o1, int o2, int o3, int o4) {
        return o1 == 0 || o1 == 10 || o1 == 127
                || (o1 == 100 && o2 >= 64 && o2 <= 127)      // CGNAT
                || (o1 == 169 && o2 == 254)                  // link local
                || (o1 == 172 && o2 >= 16 && o2 <= 31)       // prywatne
                || (o1 == 192 && o2 == 168)                  // prywatne
                || (o1 == 192 && o2 == 0)                    // IETF special
                || (o1 == 198 && (o2 == 18 || o2 == 19))     // benchmarking
                || (o1 == 198 && o2 == 51)                   // dokumentacja
                || (o1 == 203 && o2 == 0)                    // dokumentacja
                || o1 >= 224;                                // multicast/reszta
    }

    // ---------- parsowanie metadanych z HTML ----------

    private static final Pattern META_TAG = Pattern.compile(
            "(?is)<meta\\s+[^>]*>");
    private static final Pattern ATTR = Pattern.compile(
            "(?is)([a-zA-Z:_-]+)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')");
    private static final Pattern TITLE_TAG = Pattern.compile(
            "(?is)<title[^>]*>(.*?)</title>");

    /**
     * Wyciąga tytuł/opis/obraz z Open Graph, Twitter Card albo zwykłych
     * znaczników title/description. baseUrl służy do rozwiązywania
     * względnych adresów obrazów.
     */
    public static Meta parseHtml(String html, String pageUrl) {
        Meta meta = new Meta();
        meta.url = pageUrl == null ? "" : pageUrl;
        meta.domain = domainOf(meta.url);
        if (html == null || html.isEmpty()) return meta;
        // Metadane są w <head>; ograniczamy skanowanie, by nie mielić całej strony.
        String head = html;
        int headEnd = indexOfIgnoreCase(html, "</head>");
        if (headEnd > 0) head = html.substring(0, Math.min(headEnd + 7, html.length()));
        if (head.length() > 200_000) head = head.substring(0, 200_000);

        String ogTitle = "", ogDesc = "", ogImage = "";
        String twTitle = "", twDesc = "", twImage = "";
        String plainDesc = "";
        Matcher tags = META_TAG.matcher(head);
        while (tags.find()) {
            String tag = tags.group();
            String key = null, content = null;
            Matcher attrs = ATTR.matcher(tag);
            while (attrs.find()) {
                String name = attrs.group(1).toLowerCase(Locale.ROOT);
                String value = attrs.group(2) != null ? attrs.group(2) : attrs.group(3);
                if (value == null) value = "";
                if (name.equals("property") || name.equals("name")) key = value.toLowerCase(Locale.ROOT);
                else if (name.equals("content")) content = value;
            }
            if (key == null || content == null) continue;
            content = clean(content);
            switch (key) {
                case "og:title": if (ogTitle.isEmpty()) ogTitle = content; break;
                case "og:description": if (ogDesc.isEmpty()) ogDesc = content; break;
                case "og:image": case "og:image:url": case "og:image:secure_url":
                    if (ogImage.isEmpty()) ogImage = content; break;
                case "twitter:title": if (twTitle.isEmpty()) twTitle = content; break;
                case "twitter:description": if (twDesc.isEmpty()) twDesc = content; break;
                case "twitter:image": case "twitter:image:src":
                    if (twImage.isEmpty()) twImage = content; break;
                case "description": if (plainDesc.isEmpty()) plainDesc = content; break;
                default: break;
            }
        }
        meta.title = firstNonEmpty(ogTitle, twTitle);
        if (meta.title.isEmpty()) {
            Matcher t = TITLE_TAG.matcher(head);
            if (t.find()) meta.title = clean(stripTags(t.group(1)));
        }
        meta.description = firstNonEmpty(ogDesc, twDesc, plainDesc);
        String image = firstNonEmpty(ogImage, twImage);
        meta.imageUrl = resolveUrl(pageUrl, image);
        meta.title = truncate(meta.title, 160);
        meta.description = truncate(meta.description, 240);
        return meta;
    }

    /**
     * Rozwiązuje adres względny (przekierowanie, og:image) względem bazy.
     * Wynik tylko HTTPS: przekierowanie albo obraz po http:// odrzucamy
     * (pusty wynik), zgodnie z zakazem cleartext.
     */
    static String resolveUrl(String base, String ref) {
        if (ref == null || ref.trim().isEmpty()) return "";
        String r = ref.trim();
        try {
            URI resolved = new URI(base).resolve(r);
            if (!"https".equalsIgnoreCase(resolved.getScheme())) {
                return "";
            }
            return resolved.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private static String firstNonEmpty(String... values) {
        for (String v : values) if (v != null && !v.trim().isEmpty()) return v.trim();
        return "";
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max - 1).trim() + "…";
    }

    private static String stripTags(String s) {
        return s == null ? "" : s.replaceAll("(?s)<[^>]+>", " ");
    }

    /** Dekodowanie encji HTML i normalizacja białych znaków. */
    static String clean(String s) {
        if (s == null) return "";
        String out = s
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&apos;", "'")
                .replace("&nbsp;", " ");
        // Encje numeryczne &#123; oraz &#x1F600;
        Matcher m = Pattern.compile("&#(x[0-9a-fA-F]+|\\d+);").matcher(out);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            try {
                String g = m.group(1);
                int code = g.startsWith("x")
                        ? Integer.parseInt(g.substring(1), 16)
                        : Integer.parseInt(g);
                m.appendReplacement(sb, Matcher.quoteReplacement(
                        new String(Character.toChars(code))));
            } catch (Exception e) {
                m.appendReplacement(sb, " ");
            }
        }
        m.appendTail(sb);
        return sb.toString().replaceAll("\\s+", " ").trim();
    }

    private static int indexOfIgnoreCase(String haystack, String needle) {
        return haystack.toLowerCase(Locale.ROOT).indexOf(needle.toLowerCase(Locale.ROOT));
    }
}
