package com.kryscope.sipatcher;

import com.android.apksig.ApkSigner;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Enumeration;
import java.util.Locale;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

public final class ApkPatcherEngine {

    public interface LogListener {
        void onLog(String line);
    }

    private static final class CountingOutputStream extends FilterOutputStream {
        long count = 0;
        CountingOutputStream(OutputStream out) { super(out); }
        @Override public void write(int b) throws IOException { out.write(b); count++; }
        @Override public void write(byte[] b, int off, int len) throws IOException {
            out.write(b, off, len);
            count += len;
        }
    }

    private ApkPatcherEngine() {}

    public static boolean patchAndSign(File inputApk, File outputSignedApk, File keystoreFile, LogListener log) throws Exception {
        return patchAndSign(inputApk, outputSignedApk, keystoreFile, null, log);
    }

    public static boolean patchAndSign(File inputApk, File outputSignedApk, File keystoreFile, byte[] helperDex, LogListener log) throws Exception {
        File unsignedTmp = new File(outputSignedApk.getParentFile(), outputSignedApk.getName() + ".unsigned.tmp");
        if (unsignedTmp.exists()) unsignedTmp.delete();

        int dexPatched = 0;
        int dexAlready = 0;
        int maxDexIndex = 1;
        boolean hasExtHelper = false;

        try (ZipFile zip = new ZipFile(inputApk);
             CountingOutputStream cos = new CountingOutputStream(new BufferedOutputStream(new FileOutputStream(unsignedTmp), 65536));
             ZipOutputStream zos = new ZipOutputStream(cos)) {
            zos.setLevel(1);

            byte[] ioBuf = new byte[65536];
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry inEntry = entries.nextElement();
                String name = inEntry.getName();

                // Skip old APK signature metadata
                String upper = name.toUpperCase(Locale.US);
                if (upper.startsWith("META-INF/") && (
                        upper.equals("META-INF/MANIFEST.MF")
                        || upper.endsWith(".SF")
                        || upper.endsWith(".RSA")
                        || upper.endsWith(".DSA")
                        || upper.endsWith(".EC"))) {
                    continue;
                }
                if (inEntry.isDirectory()) {
                    continue;
                }

                boolean isRootDex = name.startsWith("classes") && name.endsWith(".dex") && !name.contains("/");
                if (isRootDex) {
                    int idx = parseDexIndex(name);
                    if (idx > maxDexIndex) maxDexIndex = idx;
                    byte[] dexBytes = readAll(zip.getInputStream(inEntry), ioBuf);
                    if (DexPatcher.hasExtHelper(dexBytes)) {
                        hasExtHelper = true;
                        if (helperDex != null) {
                            dexBytes = helperDex;
                            log.onLog("[PATCH] " + name + ": Updated ExtHelper DEX");
                        }
                        writeEntry(zos, cos, name, dexBytes, inEntry.getMethod(), ioBuf);
                        continue;
                    }
                    DexPatcher.Result res = DexPatcher.patch(dexBytes);
                    if (res.status == DexPatcher.Status.PATCHED) {
                        dexPatched++;
                        dexBytes = res.data;
                        log.onLog("[PATCH] " + name + ": " + res.message);
                    } else if (res.status == DexPatcher.Status.ALREADY_PATCHED) {
                        dexAlready++;
                        log.onLog("[INFO] " + name + ": " + res.message);
                    }
                    writeEntry(zos, cos, name, dexBytes, inEntry.getMethod(), ioBuf);
                } else if (inEntry.getMethod() == ZipEntry.STORED) {
                    // Preserve STORED with exact Android alignment (16KB for .so, 4B otherwise)
                    long crc = inEntry.getCrc();
                    long size = inEntry.getSize();
                    if (crc < 0 || size < 0) {
                        byte[] data = readAll(zip.getInputStream(inEntry), ioBuf);
                        writeEntry(zos, cos, name, data, ZipEntry.STORED, ioBuf);
                    } else {
                        zos.flush();
                        int align = name.endsWith(".so") ? 16384 : 4;
                        int nameLen = name.getBytes(StandardCharsets.UTF_8).length;
                        long dataOff = cos.count + 30L + nameLen;
                        int pad = (int) ((align - (dataOff % align)) % align);

                        ZipEntry outEntry = new ZipEntry(name);
                        outEntry.setMethod(ZipEntry.STORED);
                        outEntry.setSize(size);
                        outEntry.setCompressedSize(size);
                        outEntry.setCrc(crc);
                        if (pad > 0) outEntry.setExtra(new byte[pad]);

                        zos.putNextEntry(outEntry);
                        try (InputStream is = new BufferedInputStream(zip.getInputStream(inEntry), 65536)) {
                            int r;
                            while ((r = is.read(ioBuf)) != -1) {
                                zos.write(ioBuf, 0, r);
                            }
                        }
                        zos.closeEntry();
                    }
                } else {
                    ZipEntry outEntry = new ZipEntry(name);
                    outEntry.setMethod(ZipEntry.DEFLATED);
                    zos.putNextEntry(outEntry);
                    try (InputStream is = new BufferedInputStream(zip.getInputStream(inEntry), 65536)) {
                        int r;
                        while ((r = is.read(ioBuf)) != -1) {
                            zos.write(ioBuf, 0, r);
                        }
                    }
                    zos.closeEntry();
                }
            }
            if (!hasExtHelper && helperDex != null) {
                String nextDex = "classes" + (maxDexIndex + 1) + ".dex";
                writeEntry(zos, cos, nextDex, helperDex, ZipEntry.STORED, ioBuf);
                log.onLog("[PATCH] " + nextDex + ": Injected ExtHelper DEX (" + helperDex.length + " B)");
            }
            zos.finish();
        }

        if (dexPatched == 0 && dexAlready == 0) {
            unsignedTmp.delete();
            throw new IllegalStateException("Khong tim thay SixStatus.isEnabled trong cac file DEX. Phien ban nay khong tuong thich!");
        }

        log.onLog("[SIGN] Loading/creating persistent signing key...");
        SelfSignedCert.SigningIdentity id = SelfSignedCert.loadOrCreate(keystoreFile);

        ApkSigner.SignerConfig signerConfig = new ApkSigner.SignerConfig.Builder(
                "SIPATCHER", id.privateKey, Collections.singletonList(id.certificate)
        ).build();

        if (outputSignedApk.exists()) outputSignedApk.delete();
        log.onLog("[SIGN] Signing v1 + v2 + v3 with apksig...");
        ApkSigner signer = new ApkSigner.Builder(Collections.singletonList(signerConfig))
                .setInputApk(unsignedTmp)
                .setOutputApk(outputSignedApk)
                .setMinSdkVersion(24)
                .setV1SigningEnabled(true)
                .setV2SigningEnabled(true)
                .setV3SigningEnabled(true)
                .build();
        signer.sign();
        unsignedTmp.delete();
        log.onLog("[DONE] Output: " + outputSignedApk.getAbsolutePath() + " (" + (outputSignedApk.length() / (1024 * 1024)) + " MB)");
        return dexPatched > 0 || dexAlready > 0;
    }

    private static void writeEntry(ZipOutputStream zos, CountingOutputStream cos, String name, byte[] data, int method, byte[] ioBuf) throws IOException {
        ZipEntry outEntry = new ZipEntry(name);
        if (method == ZipEntry.STORED) {
            zos.flush();
            int align = name.endsWith(".so") ? 16384 : 4;
            int nameLen = name.getBytes(StandardCharsets.UTF_8).length;
            long dataOff = cos.count + 30L + nameLen;
            int pad = (int) ((align - (dataOff % align)) % align);

            CRC32 crc32 = new CRC32();
            crc32.update(data);
            outEntry.setMethod(ZipEntry.STORED);
            outEntry.setSize(data.length);
            outEntry.setCompressedSize(data.length);
            outEntry.setCrc(crc32.getValue());
            if (pad > 0) outEntry.setExtra(new byte[pad]);
        } else {
            outEntry.setMethod(ZipEntry.DEFLATED);
        }
        zos.putNextEntry(outEntry);
        zos.write(data);
        zos.closeEntry();
    }

    private static int parseDexIndex(String name) {
        if ("classes.dex".equals(name)) return 1;
        String num = name.substring("classes".length(), name.length() - ".dex".length());
        try {
            return Integer.parseInt(num);
        } catch (NumberFormatException e) {
            return 1;
        }
    }

    private static byte[] readAll(InputStream is, byte[] buf) throws IOException {
        try (InputStream in = is) {
            ByteArrayOutputStream baos = new ByteArrayOutputStream(Math.max(4096, in.available()));
            int r;
            while ((r = in.read(buf)) != -1) {
                baos.write(buf, 0, r);
            }
            return baos.toByteArray();
        }
    }
}
