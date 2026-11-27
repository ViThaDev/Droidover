package com.sun.security.cert.internal.x509;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.math.BigInteger;
import java.security.*;
import java.security.cert.CertificateFactory;
import java.util.Date;
import javax.security.cert.*;

/** Android's legacy JSSE certificate provider, backed by the JDK X.509 parser.
 * The legacy API names this provider but recent JDKs no longer supply it.
 * Parsing, validity and signature checks remain delegated to the real provider.
 */
@SuppressWarnings({"removal", "deprecation"})
public final class X509V1CertImpl extends X509Certificate {
    private final java.security.cert.X509Certificate certificate;

    public X509V1CertImpl(byte[] encoded) throws CertificateException {
        this(new ByteArrayInputStream(encoded));
    }
    public X509V1CertImpl(InputStream input) throws CertificateException {
        try {
            certificate = (java.security.cert.X509Certificate)
                    CertificateFactory.getInstance("X.509").generateCertificate(input);
        } catch (java.security.cert.CertificateException e) {
            throw legacy(e);
        }
    }
    private static CertificateException legacy(java.security.cert.CertificateException e) {
        CertificateException converted = new CertificateException(e.getMessage());
        converted.initCause(e);
        return converted;
    }
    @Override public void checkValidity() throws CertificateExpiredException, CertificateNotYetValidException {
        checkValidity(new Date());
    }
    @Override public void checkValidity(Date date) throws CertificateExpiredException, CertificateNotYetValidException {
        try { certificate.checkValidity(date); }
        catch (java.security.cert.CertificateExpiredException e) {
            CertificateExpiredException converted = new CertificateExpiredException(e.getMessage());
            converted.initCause(e); throw converted;
        } catch (java.security.cert.CertificateNotYetValidException e) {
            CertificateNotYetValidException converted = new CertificateNotYetValidException(e.getMessage());
            converted.initCause(e); throw converted;
        }
    }
    // JSSE's legacy API uses ASN.1's zero-based version, unlike the modern API.
    @Override public int getVersion() { return certificate.getVersion() - 1; }
    @Override public BigInteger getSerialNumber() { return certificate.getSerialNumber(); }
    @Override public Principal getIssuerDN() { return certificate.getIssuerDN(); }
    @Override public Principal getSubjectDN() { return certificate.getSubjectDN(); }
    @Override public Date getNotBefore() { return certificate.getNotBefore(); }
    @Override public Date getNotAfter() { return certificate.getNotAfter(); }
    @Override public String getSigAlgName() { return certificate.getSigAlgName(); }
    @Override public String getSigAlgOID() { return certificate.getSigAlgOID(); }
    @Override public byte[] getSigAlgParams() { return certificate.getSigAlgParams(); }
    @Override public PublicKey getPublicKey() { return certificate.getPublicKey(); }
    @Override public byte[] getEncoded() throws CertificateEncodingException {
        try { return certificate.getEncoded(); }
        catch (java.security.cert.CertificateEncodingException e) {
            CertificateEncodingException converted = new CertificateEncodingException(e.getMessage());
            converted.initCause(e); throw converted;
        }
    }
    @Override public void verify(PublicKey key) throws CertificateException,
            NoSuchAlgorithmException, InvalidKeyException, NoSuchProviderException, SignatureException {
        try { certificate.verify(key); }
        catch (java.security.cert.CertificateException e) { throw legacy(e); }
    }
    @Override public void verify(PublicKey key, String provider) throws CertificateException,
            NoSuchAlgorithmException, InvalidKeyException, NoSuchProviderException, SignatureException {
        try { certificate.verify(key, provider); }
        catch (java.security.cert.CertificateException e) { throw legacy(e); }
    }
    @Override public String toString() { return certificate.toString(); }
}
