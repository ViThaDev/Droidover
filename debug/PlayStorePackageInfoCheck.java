import android.content.Intent;
import android.content.pm.PackageManager;
import com.macapk.loader.MacApkPackageManager;
import com.macapk.loader.Manifest;
import com.macapk.loader.PlayServices;
import java.nio.file.Path;

// Run with the installed Play Store base.apk (with its split APKs alongside it).
public final class PlayStorePackageInfoCheck {
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    public static void main(String[] args) throws Exception {
        String store = "com.android.vending";
        Path apk = Path.of(args[0]).toAbsolutePath();
        Manifest manifest = Manifest.parse(apk.toFile(), apk.toString());
        check(store.equals(manifest.packageName), "Expected a Play Store APK");
        check(PlayServices.vendingPresent(), "Run with Play licensing enabled");

        var pm = new MacApkPackageManager(store, apk.toString(), null, null);
        pm.macapkSetVersionInfo(manifest.minSdk, manifest.targetSdk,
                manifest.versionNameRaw, manifest.versionCode);
        var appInfo = pm.getApplicationInfo(store, 0);
        check(apk.toString().equals(appInfo.sourceDir), "Store ApplicationInfo must point at its APK");
        check(appInfo.splitSourceDirs != null && appInfo.splitSourceDirs.length > 0,
                "Store ApplicationInfo must include the installed splits");
        var pkg = pm.getPackageInfo(store, PackageManager.GET_SIGNING_CERTIFICATES);
        check(pkg.getLongVersionCode() == manifest.versionCode, "Store must see its real version");
        check(apk.toString().equals(pkg.applicationInfo.sourceDir), "Store PackageInfo must point at its APK");

        var other = new MacApkPackageManager("com.example.licensingclient");
        var licensing = new Intent("com.android.vending.licensing.ILicensingService").setPackage(store);
        var resolved = other.resolveService(licensing, 0);
        check(resolved != null && "com.macapk.vending.LicensingService".equals(resolved.serviceInfo.name),
                "Other apps must still resolve the built-in licensing service");
        check(store.equals(other.getPackageInfo(store, 0).packageName),
                "Other apps must still see the built-in licensing package");
        System.out.println("PASS: Play Store reports its own APK and other apps resolve licensing");
    }
}
