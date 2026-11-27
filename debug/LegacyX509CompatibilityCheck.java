import java.io.*;
import java.security.*;
import java.security.cert.CertificateFactory;
import java.util.*;
import java.util.zip.ZipFile;
import javax.security.cert.*;

/** Real Xiaomi trust-anchor parsing and negative cryptographic/validity cases. */
@SuppressWarnings("removal")
public final class LegacyX509CompatibilityCheck {
    interface Checked { void run() throws Exception; }
    static void check(boolean ok, String why) { if (!ok) throw new AssertionError(why); }
    static void rejects(Class<? extends Exception> kind, Checked action) throws Exception {
        try { action.run(); } catch (Exception e) { if (kind.isInstance(e)) return; throw e; }
        throw new AssertionError("Expected " + kind.getName());
    }
    public static void main(String[] args) throws Exception {
        byte[] der;
        try (var zip = new ZipFile(args[0]); var input = zip.getInputStream(zip.getEntry("assets/MijiaRootCert.der"))) {
            der = input.readAllBytes();
        }
        var legacy = X509Certificate.getInstance(der);
        var streamed = X509Certificate.getInstance(new ByteArrayInputStream(der));
        var modern = (java.security.cert.X509Certificate)CertificateFactory.getInstance("X.509")
                .generateCertificate(new ByteArrayInputStream(der));
        check(Arrays.equals(legacy.getEncoded(),modern.getEncoded()) && legacy.equals(streamed),"DER and stream parsing");
        check(legacy.getVersion()==modern.getVersion()-1,"Legacy zero-based certificate version");
        check(legacy.getSubjectDN().equals(modern.getSubjectDN()) && legacy.getIssuerDN().equals(modern.getIssuerDN()),"Certificate identity");
        check(legacy.getSerialNumber().equals(modern.getSerialNumber())
                && legacy.getSigAlgOID().equals(modern.getSigAlgOID()),"Certificate metadata");
        legacy.verify(legacy.getPublicKey());
        var signature = Signature.getInstance(modern.getSigAlgName());
        legacy.verify(legacy.getPublicKey(), signature.getProvider().getName());
        legacy.checkValidity(new Date(legacy.getNotBefore().getTime()+1000));
        rejects(CertificateNotYetValidException.class,()->legacy.checkValidity(new Date(legacy.getNotBefore().getTime()-1000)));
        rejects(CertificateExpiredException.class,()->legacy.checkValidity(new Date(legacy.getNotAfter().getTime()+1000)));
        rejects(CertificateException.class,()->X509Certificate.getInstance(new byte[]{1,2,3}));
        byte[] corrupt = der.clone(); corrupt[corrupt.length-1] ^= 1;
        var tampered = X509Certificate.getInstance(corrupt);
        rejects(SignatureException.class,()->tampered.verify(legacy.getPublicKey()));
        var generator = KeyPairGenerator.getInstance(legacy.getPublicKey().getAlgorithm());
        if (legacy.getPublicKey().getAlgorithm().equals("EC")) generator.initialize(new java.security.spec.ECGenParameterSpec("secp256r1"));
        else generator.initialize(2048);
        var wrong = generator.generateKeyPair().getPublic();
        rejects(SignatureException.class,()->legacy.verify(wrong));
        rejects(NoSuchProviderException.class,()->legacy.verify(legacy.getPublicKey(),"fixture-no-provider"));
        if (args.length > 1) {
            try (var loader = new com.macapk.loader.AppClassLoader(
                    new java.net.URL[]{java.nio.file.Path.of(args[1]).toUri().toURL()},
                    LegacyX509CompatibilityCheck.class.getClassLoader(),"com.xiaomi.smarthome",
                    new File("test-runs/checks"),new File("test-runs/checks"),args[0])) {
                var verify = loader.loadClass("_m_j.kck").getMethod("OooOoOO",X509Certificate.class,X509Certificate.class);
                check(Boolean.TRUE.equals(verify.invoke(null,legacy,legacy)),"Unchanged Xiaomi verifier accepts the valid signature");
                check(Boolean.FALSE.equals(verify.invoke(null,legacy,tampered)),"Unchanged Xiaomi verifier rejects tampering");
            }
        }
        System.out.println("PASS: Xiaomi certificate parsing, identity, validity, signature verification and negative cases");
    }
}
