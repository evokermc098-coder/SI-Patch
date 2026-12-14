package com.kryscope.sipatcher;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Generates and persists a PKCS#12 RSA-2048 signing identity in pure Java (no BouncyCastle needed),
 * so future patched Samsung Internet updates keep the exact same signing key.
 */
public final class SelfSignedCert {

    private static final String ALIAS = "sipatcher";
    private static final char[] PASS = "sipatcher123".toCharArray();

    public static final class SigningIdentity {
        public final PrivateKey privateKey;
        public final X509Certificate certificate;
        public SigningIdentity(PrivateKey privateKey, X509Certificate certificate) {
            this.privateKey = privateKey;
            this.certificate = certificate;
        }
    }

    private SelfSignedCert() {}

    public static SigningIdentity loadOrCreate(File p12File) throws Exception {
        KeyStore ks = KeyStore.getInstance("PKCS12");
        if (p12File.exists()) {
            try (FileInputStream fis = new FileInputStream(p12File)) {
                ks.load(fis, PASS);
            }
            PrivateKey key = (PrivateKey) ks.getKey(ALIAS, PASS);
            X509Certificate cert = (X509Certificate) ks.getCertificate(ALIAS);
            if (key != null && cert != null) {
                return new SigningIdentity(key, cert);
            }
        }

        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(2048);
        KeyPair kp = kpg.generateKeyPair();

        Date notBefore = new Date(System.currentTimeMillis() - 86400_000L);
        Date notAfter = new Date(System.currentTimeMillis() + 365L * 30 * 86400_000L);
        X509Certificate cert = buildSelfSignedX509(kp, "CN=SI SIX Patcher", notBefore, notAfter);

        ks.load(null, null);
        ks.setKeyEntry(ALIAS, kp.getPrivate(), PASS, new Certificate[]{cert});
        File parent = p12File.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        try (FileOutputStream fos = new FileOutputStream(p12File)) {
            ks.store(fos, PASS);
        }
        return new SigningIdentity(kp.getPrivate(), cert);
    }

    private static X509Certificate buildSelfSignedX509(KeyPair kp, String cn, Date from, Date to) throws Exception {
        // TBS Certificate (v3)
        byte[] version = derTag(0xA0, derInteger(BigInteger.valueOf(2)));
        byte[] serial = derInteger(BigInteger.valueOf(Math.abs(System.currentTimeMillis()) | 1L));
        byte[] sha256WithRsaAlgId = derSeq(
                derOid(new int[]{1, 2, 840, 113549, 1, 1, 11}), // sha256WithRSAEncryption
                new byte[]{0x05, 0x00} // NULL
        );
        String nameVal = cn.startsWith("CN=") ? cn.substring(3) : cn;
        byte[] name = derSeq(derSet(derSeq(
                derOid(new int[]{2, 5, 4, 3}), // commonName
                derUtf8(nameVal)
        )));
        byte[] validity = derSeq(derGeneralizedTime(from), derGeneralizedTime(to));
        byte[] spki = kp.getPublic().getEncoded(); // already SubjectPublicKeyInfo DER

        byte[] tbs = derSeq(version, serial, sha256WithRsaAlgId, name, validity, name, spki);

        Signature sig = Signature.getInstance("SHA256withRSA");
        sig.initSign(kp.getPrivate());
        sig.update(tbs);
        byte[] sigBytes = sig.sign();

        byte[] bitString = new byte[sigBytes.length + 1];
        bitString[0] = 0x00;
        System.arraycopy(sigBytes, 0, bitString, 1, sigBytes.length);

        byte[] fullCert = derSeq(tbs, sha256WithRsaAlgId, derTag(0x03, bitString));
        CertificateFactory cf = CertificateFactory.getInstance("X.509");
        return (X509Certificate) cf.generateCertificate(new ByteArrayInputStream(fullCert));
    }

    private static byte[] derSeq(byte[]... items) throws Exception { return derConcat(0x30, items); }
    private static byte[] derSet(byte[]... items) throws Exception { return derConcat(0x31, items); }

    private static byte[] derConcat(int tag, byte[]... items) throws Exception {
        ByteArrayOutputStream inner = new ByteArrayOutputStream();
        for (byte[] it : items) inner.write(it);
        return derTag(tag, inner.toByteArray());
    }

    private static byte[] derInteger(BigInteger v) {
        return derTag(0x02, v.toByteArray());
    }

    private static byte[] derUtf8(String s) {
        return derTag(0x0C, s.getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] derGeneralizedTime(Date d) {
        SimpleDateFormat fmt = new SimpleDateFormat("yyyyMMddHHmmss'Z'", Locale.US);
        fmt.setTimeZone(TimeZone.getTimeZone("UTC"));
        return derTag(0x18, fmt.format(d).getBytes(StandardCharsets.US_ASCII));
    }

    private static byte[] derOid(int[] oid) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(oid[0] * 40 + oid[1]);
        for (int i = 2; i < oid.length; i++) {
            int val = oid[i];
            if (val < 0x80) {
                out.write(val);
            } else {
                byte[] tmp = new byte[5];
                int k = 0;
                while (val > 0) {
                    boolean last = (k == 0);
                    tmp[k++] = (byte) ((val & 0x7f) | (last ? 0 : 0x80));
                    val >>>= 7;
                }
                for (int j = k - 1; j >= 0; j--) out.write(tmp[j]);
            }
        }
        return derTag(0x06, out.toByteArray());
    }

    private static byte[] derTag(int tag, byte[] content) {
        int len = content.length;
        byte[] lenBytes;
        if (len < 0x80) {
            lenBytes = new byte[]{(byte) len};
        } else if (len <= 0xff) {
            lenBytes = new byte[]{(byte) 0x81, (byte) len};
        } else if (len <= 0xffff) {
            lenBytes = new byte[]{(byte) 0x82, (byte) (len >> 8), (byte) len};
        } else {
            lenBytes = new byte[]{(byte) 0x83, (byte) (len >> 16), (byte) (len >> 8), (byte) len};
        }
        byte[] res = new byte[1 + lenBytes.length + len];
        res[0] = (byte) tag;
        System.arraycopy(lenBytes, 0, res, 1, lenBytes.length);
        System.arraycopy(content, 0, res, 1 + lenBytes.length, len);
        return res;
    }
}
