import java.net.CookieManager;
import java.net.HttpCookie;
import java.net.URI;
import java.util.Map;
import com.macapk.loader.AppClassLoader;
import java.nio.file.Path;
import java.io.File;

/** No network or real credentials: exercise Android domain boundaries and the
 *  unchanged Xiaomi cookie builder against the production java.base patch. */
public final class AndroidCookieDomainCompatibilityCheck {
    static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
    public static void main(String[] args) throws Exception {
        check(HttpCookie.domainMatches(".example.com","a.b.example.com"),"Android nested subdomain rule");
        check(HttpCookie.domainMatches(".example.com","example.com"),"Domain apex");
        check(HttpCookie.domainMatches(".EXAMPLE.COM","A.B.example.com"),"Case-insensitive domain");
        check(!HttpCookie.domainMatches("example.com","a.b.example.com"),"Version-1 explicit leading dot remains required");
        check(!HttpCookie.domainMatches(".example.com","badexample.com"),"Suffix lookalike isolation");
        check(!HttpCookie.domainMatches(".example.com","example.com.attacker.invalid"),"Unrelated-domain isolation");
        check(!HttpCookie.domainMatches(".com","example.com"),"Bare top-level domain rejected");
        check(!HttpCookie.domainMatches(".example.","a.example."),"Domain without a complete second label rejected");
        check(!HttpCookie.domainMatches(null,"example.com"),"Null domain");
        check(HttpCookie.domainMatches(".local","a.b.local"),"Android local-domain rule");
        try(var loader=new AppClassLoader(new java.net.URL[]{Path.of(args[0]).toUri().toURL()},
            AndroidCookieDomainCompatibilityCheck.class.getClassLoader(),"com.xiaomi.smarthome",
            new File("test-runs/checks"),new File("test-runs/checks"),args[1])) {
            var make=loader.loadClass("_m_j.cz5").getMethod("OooO0OO",String.class,String.class,String.class,String.class);
            HttpCookie cookie=(HttpCookie)make.invoke(null,"serviceToken","fixture-only",".io.mi.com","/app");
            check(cookie.getVersion()==1,"Actual app's default cookie version stays unchanged");
            cookie.setSecure(true);
            var manager=new CookieManager();
            manager.getCookieStore().add(null,cookie);
            for(String host:new String[]{"i2.api.io.mi.com","i2.core.api.io.mi.com"}) {
                var headers=manager.get(URI.create("https://"+host+"/app/v2/home/device_list_page"),Map.of());
                check(headers.get("Cookie").stream().anyMatch(value->value.contains("serviceToken=")),
                    "Xiaomi's actual cookie reaches its API subdomain");
            }
            check(manager.get(URI.create("https://unrelated.invalid/app"),Map.of()).get("Cookie").isEmpty(),"No unrelated destination receives the cookie");
            check(manager.get(URI.create("http://i2.api.io.mi.com/app"),Map.of()).get("Cookie").isEmpty(),"Secure cookie never sent over HTTP");
            check(manager.get(URI.create("https://i2.api.io.mi.com/other"),Map.of()).get("Cookie").isEmpty(),"Cookie path boundary preserved");
            cookie.setMaxAge(0);
            check(manager.getCookieStore().get(URI.create("https://i2.api.io.mi.com/app")).isEmpty(),"Expired cookie excluded");
        }
        System.out.println("PASS: Android cookie matching, actual Xiaomi builder, secure/path/expiry rules and unrelated-domain isolation");
    }
}
