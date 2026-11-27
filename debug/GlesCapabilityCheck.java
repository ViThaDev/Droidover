import android.app.ActivityManager;
import android.content.pm.ConfigurationInfo;
import android.content.pm.FeatureInfo;
import android.content.res.Configuration;
import android.content.res.Resources;
import com.macapk.gms.CheckinClient;
import com.macapk.gms.Protobuf;
import com.macapk.loader.MacApkPackageManager;

public final class GlesCapabilityCheck {
    public static void main(String[] args) throws Exception {
        ConfigurationInfo info = new ActivityManager().getDeviceConfigurationInfo();
        Configuration config = Resources.getSystem().getConfiguration();
        if (info.reqTouchScreen != Configuration.TOUCHSCREEN_FINGER
                || info.reqKeyboardType != config.keyboard
                || info.reqNavigation != config.navigation) {
            throw new AssertionError("ActivityManager does not report the runtime's input configuration");
        }

        int reported = info.reqGlEsVersion;
        if (reported != 0x00030000) {
            throw new AssertionError("The default ANGLE backend provides GLES 3.0");
        }

        int featureVersion = 0;
        for (FeatureInfo feature : new MacApkPackageManager("com.android.vending").getSystemAvailableFeatures()) {
            if (feature.name == null) {
                featureVersion = feature.reqGlEsVersion;
                break;
            }
        }
        if (featureVersion != reported) {
            throw new AssertionError("PackageManager and ActivityManager disagree on GLES support");
        }

        var deviceConfig = CheckinClient.class.getDeclaredMethod("deviceConfig");
        deviceConfig.setAccessible(true);
        var report = (Protobuf.Writer) deviceConfig.invoke(null);
        var fields = new Protobuf.Reader(report.toByteArray());
        int tag;
        while ((tag = fields.readTag()) != -1) {
            if (Protobuf.Reader.fieldOf(tag) == 8) {
                if (Protobuf.Reader.wireOf(tag) != Protobuf.WIRE_VARINT || fields.varint() != reported) {
                    throw new AssertionError("Google check-in and ActivityManager disagree on GLES support");
                }
                System.out.println("PASS: input capabilities match the runtime and all three reports agree on GLES 3.0");
                return;
            }
            fields.skip(Protobuf.Reader.wireOf(tag));
        }
        throw new AssertionError("The check-in report omitted the GLES version");
    }
}
