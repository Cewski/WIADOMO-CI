import pl.piotr.wiadomosci.LinkMeta;
import java.util.List;
public class LinkMetaTest {
    static int passed=0, failed=0;
    static void check(String name, boolean cond){ if(cond){passed++; System.out.println("OK  "+name);} else {failed++; System.out.println("FAIL "+name);} }
    public static void main(String[] a){
        String shot="Zobacz https://www.brw.pl/szafka,123?media_type=image&utm_source=facebook.com&fbclid=ABC123 koniec.";
        List<LinkMeta.Found> links=LinkMeta.findLinks(shot);
        check("url wykryty", links.size()==1 && links.get(0).href.startsWith("https://www.brw.pl/"));
        check("kropka na koncu odcieta", !links.get(0).href.endsWith("."));
        check("www -> https", "https://www.empik.com/x".equals(LinkMeta.firstWebUrl("wejdz www.empik.com/x, prosze")));
        check("nawias zbilansowany", LinkMeta.firstWebUrl("(https://example.com/a(b))").equals("https://example.com/a(b)"));
        check("email", LinkMeta.findLinks("pisz jan.kowalski@example.pl!").stream().anyMatch(f->f.href.equals("mailto:jan.kowalski@example.pl")));
        check("telefon", LinkMeta.findLinks("dzwon +48 600 100 200 jutro").stream().anyMatch(f->f.href.equals("tel:+48600100200")));
        check("krotka liczba nie telefon", LinkMeta.findLinks("kod 123456").isEmpty());
        check("domena", LinkMeta.domainOf("https://www.empik.com/zegar?x=1").equals("empik.com"));
        String og="<html><head><title>Tytul strony</title>"
          +"<meta property=\"og:title\" content=\"Zegar &amp; budzik\">"
          +"<meta property=\"og:description\" content=\"Opis &#322;adny\">"
          +"<meta property=\"og:image\" content=\"/img/zegar.jpg\">"
          +"</head><body>tresc</body></html>";
        LinkMeta.Meta m=LinkMeta.parseHtml(og,"https://www.empik.com/zegar");
        check("og title", m.title.equals("Zegar & budzik"));
        check("og desc encje", m.description.contains("ładny"));
        check("og image wzgledny", m.imageUrl.equals("https://www.empik.com/img/zegar.jpg"));
        String tw="<html><head><meta name=\"twitter:title\" content=\"Tw tytul\">"
          +"<meta name=\"twitter:image\" content=\"https://cdn.example.com/a.png\"></head></html>";
        m=LinkMeta.parseHtml(tw,"https://example.com/");
        check("twitter fallback", m.title.equals("Tw tytul") && m.imageUrl.endsWith("a.png"));
        m=LinkMeta.parseHtml("<html><head><title>Zwykly &quot;tytul&quot;</title><meta name=\"description\" content=\"Zwykly opis\"></head></html>","https://example.com/x");
        check("title+description fallback", m.title.contains("Zwykly") && m.description.equals("Zwykly opis"));
        m=LinkMeta.parseHtml("<html><body>nic</body></html>","https://example.com/");
        check("brak metadanych", !m.hasContent());
        check("ssrf localhost", LinkMeta.isBlockedHost("localhost"));
        check("ssrf 127.0.0.1", LinkMeta.isBlockedHost("127.0.0.1"));
        check("ssrf 192.168", LinkMeta.isBlockedHost("192.168.1.1"));
        check("ssrf 10.x", LinkMeta.isBlockedHost("10.0.0.5"));
        check("ssrf .local", LinkMeta.isBlockedHost("router.local"));
        check("publiczny IP dozwolony", !LinkMeta.isBlockedHost("8.8.8.8"));
        check("ssrf NAT64 64:ff9b::a9fe:a9fe", LinkMeta.isBlockedHost("64:ff9b::a9fe:a9fe"));
        check("ssrf NAT64 lokalny 64:ff9b:1::1", LinkMeta.isBlockedHost("64:ff9b:1::1"));
        check("ssrf dokumentacja 2001:db8::1", LinkMeta.isBlockedHost("2001:db8::1"));
        check("ssrf 6to4 z 127.0.0.1", LinkMeta.isBlockedHost("2002:7f00:1::1"));
        check("ssrf 6to4 z 192.168.1.1", LinkMeta.isBlockedHost("2002:c0a8:101::1"));
        check("6to4 z publicznym IPv4 dozwolony", !LinkMeta.isBlockedHost("2002:808:808::1"));
        check("ssrf ::1", LinkMeta.isBlockedHost("::1"));
        check("ssrf fe80::1", LinkMeta.isBlockedHost("fe80::1"));
        check("ssrf fd00::1", LinkMeta.isBlockedHost("fd00::1"));
        check("publiczny IPv6 dozwolony", !LinkMeta.isBlockedHost("2606:4700:4700::1111"));
        // HTTPS-only podglądu (network_security_config, cleartext zabroniony):
        check("http bez podgladu", LinkMeta.firstWebUrl("wejdz http://example.com/x prosze")==null);
        check("http nadal klikalny", LinkMeta.findLinks("wejdz http://example.com/x").stream().anyMatch(f->f.href.equals("http://example.com/x")));
        check("https po http wybrany", "https://example.com/b".equals(LinkMeta.firstWebUrl("a http://example.com/a b https://example.com/b")));
        String ogHttp="<html><head><title>T</title><meta property=\"og:image\" content=\"http://cdn.example.com/a.png\"></head></html>";
        check("og:image http odrzucony", LinkMeta.parseHtml(ogHttp,"https://example.com/").imageUrl.isEmpty());
        // Gołe domeny wklejone w treść SMS-a (v0.25.0):
        check("gola domena z sciezka", LinkMeta.findLinks("Zobacz allegro.pl/oferta/123 to jest to").stream().anyMatch(f->f.href.equals("https://allegro.pl/oferta/123")));
        check("gola domena kropka na koncu", LinkMeta.findLinks("wejdz na empik.com.").stream().anyMatch(f->f.href.equals("https://empik.com")));
        check("subdomena", LinkMeta.findLinks("m.bank.pl/logowanie").stream().anyMatch(f->f.href.equals("https://m.bank.pl/logowanie")));
        check("tekst+link+tekst", LinkMeta.findLinks("Hej, tu masz link: example.pl/x?y=1 daj znac").size()==1);
        check("zdanie z kropka nie link", LinkMeta.findLinks("Spotkanie o 18.30 w domu. Do zobaczenia").isEmpty());
        check("email nie domena", LinkMeta.findLinks("pisz jan@example.pl").size()==1);
        check("podglad golego linku", "https://allegro.pl/oferta/1".equals(LinkMeta.firstWebUrl("zobacz allegro.pl/oferta/1")));
        System.out.println("Wynik: "+passed+" OK, "+failed+" FAIL");
        if(failed>0) System.exit(1);
    }
}
