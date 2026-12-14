package com.kryscope.sbrowser;

import android.app.Activity;
import android.app.Fragment;
import android.app.FragmentManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;
import com.sec.terrace.browser.extensions.TerraceExtensionsLoader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/** Headless framework Fragment to pick and install local .crx or .zip extensions. */
public final class CrxPickerFragment extends Fragment {
    private static final String TAG = "CrxPickerFragment";
    private static final String FRAG_TAG = "kryscope_crx_picker";
    private static final int REQ_PICK = 0x4352;
    private boolean mLaunched;

    public static void start(Activity activity) {
        FragmentManager fm = activity.getFragmentManager();
        Fragment old = fm.findFragmentByTag(FRAG_TAG);
        if (old != null) {
            fm.beginTransaction().remove(old).commitAllowingStateLoss();
        }
        CrxPickerFragment frag = new CrxPickerFragment();
        fm.beginTransaction().add(frag, FRAG_TAG).commitAllowingStateLoss();
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setRetainInstance(true);
        if (!mLaunched) {
            mLaunched = true;
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("*/*");
            startActivityForResult(intent, REQ_PICK);
        }
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        final Activity act = getActivity();
        detachSelf();
        if (act == null || requestCode != REQ_PICK || resultCode != Activity.RESULT_OK || data == null || data.getData() == null) {
            return;
        }
        final Uri uri = data.getData();
        Toast.makeText(act, "Đang xử lý gói tiện ích...", Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() {
            @Override
            public void run() {
                installFromUri(act, uri);
            }
        }).start();
    }

    private void detachSelf() {
        try {
            FragmentManager fm = getFragmentManager();
            if (fm != null) {
                fm.beginTransaction().remove(this).commitAllowingStateLoss();
            }
        } catch (Throwable ignored) {}
    }

    private static void installFromUri(final Activity act, Uri uri) {
        try {
            byte[] raw = readAll(act.getContentResolver().openInputStream(uri));
            if (raw.length < 16) {
                throw new IllegalArgumentException("File quá nhỏ");
            }
            final String extId;
            final byte[] crxBytes;
            if (raw[0] == 'C' && raw[1] == 'r' && raw[2] == '2' && raw[3] == '4') {
                extId = extractIdFromCrx(raw);
                crxBytes = raw;
            } else if (raw[0] == 'P' && raw[1] == 'K' && raw[2] == 3 && raw[3] == 4) {
                byte[] normalizedZip = normalizeExtensionZip(raw);
                PackedCrx packed = packZipToCrx3(normalizedZip);
                extId = packed.extId;
                crxBytes = packed.bytes;
            } else {
                throw new IllegalArgumentException("Chỉ hỗ trợ file .crx hoặc .zip chứa manifest.json");
            }

            final File outFile = new File(act.getCacheDir(), "manual_" + extId + ".crx");
            try (FileOutputStream fos = new FileOutputStream(outFile)) {
                fos.write(crxBytes);
            }

            new Handler(Looper.getMainLooper()).post(new Runnable() {
                @Override
                public void run() {
                    try {
                        boolean ok = TerraceExtensionsLoader.getInstance().launchInstallCrx(extId, outFile.getAbsolutePath());
                        Toast.makeText(
                            act,
                            ok ? ("Đang cài tiện ích: " + extId) : "Terrace từ chối khởi chạy cài đặt",
                            Toast.LENGTH_LONG
                        ).show();
                    } catch (Throwable t) {
                        Log.e(TAG, "launchInstallCrx error", t);
                        Toast.makeText(act, "Lỗi cài đặt: " + t.getMessage(), Toast.LENGTH_LONG).show();
                    }
                }
            });
        } catch (final Throwable t) {
            Log.e(TAG, "installFromUri failed", t);
            new Handler(Looper.getMainLooper()).post(new Runnable() {
                @Override
                public void run() {
                    Toast.makeText(act, "Lỗi đọc gói: " + t.getMessage(), Toast.LENGTH_LONG).show();
                }
            });
        }
    }

    private static byte[] readAll(InputStream in) throws Exception {
        if (in == null) throw new IllegalStateException("Không thể mở file");
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int r;
            while ((r = in.read(buf)) != -1) {
                bos.write(buf, 0, r);
            }
            return bos.toByteArray();
        } finally {
            in.close();
        }
    }

    private static String extractIdFromCrx(byte[] crx) throws Exception {
        int ver = le32(crx, 4);
        if (ver == 2 && crx.length >= 16) {
            int pkLen = le32(crx, 8);
            if (pkLen > 0 && 16 + pkLen <= crx.length) {
                byte[] pk = new byte[pkLen];
                System.arraycopy(crx, 16, pk, 0, pkLen);
                return sha256ToCrxId(pk);
            }
        } else if (ver == 3 && crx.length >= 12) {
            int hdrLen = le32(crx, 8);
            if (hdrLen > 0 && 12 + hdrLen <= crx.length) {
                byte[] signedHeader = findProtoBytes(crx, 12, 12 + hdrLen, 10000);
                if (signedHeader != null) {
                    byte[] crxId = findProtoBytes(signedHeader, 0, signedHeader.length, 1);
                    if (crxId != null && crxId.length == 16) {
                        return bytes16ToId(crxId);
                    }
                }
                byte[] proof = findProtoBytes(crx, 12, 12 + hdrLen, 2);
                if (proof != null) {
                    byte[] pk = findProtoBytes(proof, 0, proof.length, 1);
                    if (pk != null) return sha256ToCrxId(pk);
                }
            }
        }
        return "";
    }

    private static byte[] findProtoBytes(byte[] buf, int start, int end, int targetField) {
        int pos = start;
        while (pos < end) {
            long tag = 0;
            int shift = 0;
            while (pos < end) {
                int b = buf[pos++] & 0xff;
                tag |= (long) (b & 0x7f) << shift;
                if ((b & 0x80) == 0) break;
                shift += 7;
            }
            int field = (int) (tag >>> 3);
            int wire = (int) (tag & 7);
            if (wire == 0) {
                while (pos < end && (buf[pos++] & 0x80) != 0) {}
            } else if (wire == 2) {
                int len = 0;
                shift = 0;
                while (pos < end) {
                    int b = buf[pos++] & 0xff;
                    len |= (b & 0x7f) << shift;
                    if ((b & 0x80) == 0) break;
                    shift += 7;
                }
                if (len < 0 || pos + len > end) return null;
                if (field == targetField) {
                    byte[] out = new byte[len];
                    System.arraycopy(buf, pos, out, 0, len);
                    return out;
                }
                pos += len;
            } else if (wire == 1) {
                pos += 8;
            } else if (wire == 5) {
                pos += 4;
            } else {
                return null;
            }
        }
        return null;
    }

    private static byte[] normalizeExtensionZip(byte[] zipRaw) throws Exception {
        boolean hasRootManifest = false;
        String prefix = null;
        boolean singleSubdirManifest = true;
        List<String> names = new ArrayList<>();
        List<byte[]> payloads = new ArrayList<>();

        try (ZipInputStream zin = new ZipInputStream(new ByteArrayInputStream(zipRaw))) {
            ZipEntry e;
            while ((e = zin.getNextEntry()) != null) {
                if (e.isDirectory()) continue;
                String name = e.getName().replace('\\', '/');
                while (name.startsWith("/")) name = name.substring(1);
                if (name.equals("manifest.json")) hasRootManifest = true;
                int slash = name.indexOf('/');
                if (slash <= 0) {
                    singleSubdirManifest = false;
                } else {
                    String top = name.substring(0, slash + 1);
                    if (prefix == null) prefix = top;
                    else if (!prefix.equals(top)) singleSubdirManifest = false;
                }
                names.add(name);
                payloads.add(readZipEntry(zin));
            }
        }
        if (hasRootManifest) return zipRaw;
        if (singleSubdirManifest && prefix != null) {
            boolean found = false;
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            try (ZipOutputStream zout = new ZipOutputStream(bos)) {
                for (int i = 0; i < names.size(); i++) {
                    String stripped = names.get(i).substring(prefix.length());
                    if (stripped.isEmpty()) continue;
                    if (stripped.equals("manifest.json")) found = true;
                    zout.putNextEntry(new ZipEntry(stripped));
                    zout.write(payloads.get(i));
                    zout.closeEntry();
                }
            }
            if (found) return bos.toByteArray();
        }
        throw new IllegalArgumentException("File .zip không chứa manifest.json");
    }

    private static byte[] readZipEntry(ZipInputStream zin) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int r;
        while ((r = zin.read(buf)) != -1) bos.write(buf, 0, r);
        return bos.toByteArray();
    }

    private static final class PackedCrx {
        final String extId;
        final byte[] bytes;
        PackedCrx(String extId, byte[] bytes) { this.extId = extId; this.bytes = bytes; }
    }

    private static PackedCrx packZipToCrx3(byte[] zipBytes) throws Exception {
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("EC");
        kpg.initialize(new ECGenParameterSpec("secp256r1"));
        KeyPair kp = kpg.generateKeyPair();
        byte[] pubKey = kp.getPublic().getEncoded();
        byte[] fullHash = MessageDigest.getInstance("SHA-256").digest(pubKey);
        byte[] crxId = new byte[16];
        System.arraycopy(fullHash, 0, crxId, 0, 16);

        ByteArrayOutputStream signedDataOut = new ByteArrayOutputStream();
        writeProtoBytes(signedDataOut, 1, crxId);
        byte[] signedData = signedDataOut.toByteArray();

        Signature sig = Signature.getInstance("SHA256withECDSA");
        sig.initSign(kp.getPrivate());
        sig.update("CRX3 SignedData\0".getBytes("US-ASCII"));
        sig.update(toLe32(signedData.length));
        sig.update(signedData);
        sig.update(zipBytes);
        byte[] sigBytes = sig.sign();

        ByteArrayOutputStream proofOut = new ByteArrayOutputStream();
        writeProtoBytes(proofOut, 1, pubKey);
        writeProtoBytes(proofOut, 2, sigBytes);
        byte[] proof = proofOut.toByteArray();

        ByteArrayOutputStream headerOut = new ByteArrayOutputStream();
        writeProtoBytes(headerOut, 2, proof);
        writeProtoBytes(headerOut, 10000, signedData);
        byte[] header = headerOut.toByteArray();

        ByteArrayOutputStream crxOut = new ByteArrayOutputStream(12 + header.length + zipBytes.length);
        crxOut.write("Cr24".getBytes("US-ASCII"));
        crxOut.write(toLe32(3));
        crxOut.write(toLe32(header.length));
        crxOut.write(header);
        crxOut.write(zipBytes);
        return new PackedCrx(bytes16ToId(crxId), crxOut.toByteArray());
    }

    private static void writeProtoBytes(ByteArrayOutputStream out, int field, byte[] val) throws Exception {
        writeVarint(out, (field << 3) | 2);
        writeVarint(out, val.length);
        out.write(val);
    }

    private static void writeVarint(ByteArrayOutputStream out, int v) {
        long val = v & 0xffffffffL;
        while (val >= 0x80) {
            out.write((int) ((val & 0x7f) | 0x80));
            val >>>= 7;
        }
        out.write((int) val);
    }

    private static byte[] toLe32(int v) {
        return new byte[] {
            (byte) (v & 0xff), (byte) ((v >>> 8) & 0xff),
            (byte) ((v >>> 16) & 0xff), (byte) ((v >>> 24) & 0xff)
        };
    }

    private static int le32(byte[] b, int off) {
        return (b[off] & 0xff) | ((b[off + 1] & 0xff) << 8)
            | ((b[off + 2] & 0xff) << 16) | ((b[off + 3] & 0xff) << 24);
    }

    private static String sha256ToCrxId(byte[] pubKey) throws Exception {
        byte[] d = MessageDigest.getInstance("SHA-256").digest(pubKey);
        byte[] first16 = new byte[16];
        System.arraycopy(d, 0, first16, 0, 16);
        return bytes16ToId(first16);
    }

    private static String bytes16ToId(byte[] b) {
        StringBuilder sb = new StringBuilder(32);
        for (int i = 0; i < 16; i++) {
            int v = b[i] & 0xff;
            sb.append((char) ('a' + ((v >>> 4) & 0xf)));
            sb.append((char) ('a' + (v & 0xf)));
        }
        return sb.toString();
    }
}
