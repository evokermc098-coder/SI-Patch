package com.kryscope.sipatcher;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.Locale;

public class MainActivity extends Activity {

    private static final int REQ_PICK_APK = 1001;
    private static final String PKG_MAIN = "com.sec.android.app.sbrowser";
    private static final String PKG_BETA = "com.sec.android.app.sbrowser.beta";
    private static final String PKG_WEBTRANS = "com.samsung.android.six.webtrans";

    private TextView statusView;
    private TextView logView;
    private Button btnPatchInstalled;
    private Button btnPatchBeta;
    private Button btnPickApk;
    private Button btnInstallPatched;
    private Button btnUninstallMain;
    private Button btnOpenSbrowser;
    private volatile boolean busy = false;

    private String lastPatchedTargetPkg = PKG_MAIN;
    private String lastPatchedInfo = "";

    private static String tr(String vi, String en) {
        return "vi".equalsIgnoreCase(Locale.getDefault().getLanguage()) ? vi : en;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildUi();
        refreshStatus();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!busy) {
            refreshStatus();
        }
    }

    private void buildUi() {
        float dp = getResources().getDisplayMetrics().density;
        int p = (int) (16 * dp);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(0xFF101318);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(p, (int) (40 * dp), p, p);
        scroll.addView(root, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView title = new TextView(this);
        title.setText("Samsung Internet SIX Patcher");
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(20f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);

        TextView sub = new TextView(this);
        sub.setText(tr(
                "Vá Samsung Internet (SIX, Chrome Web Store, cài .crx/.zip như PC) & ký lại bằng khóa cố định.",
                "Patch Samsung Internet (SIX, Chrome Web Store, local .crx/.zip sideloading) & re-sign with a persistent key."));
        sub.setTextColor(0xFFA0AABB);
        sub.setTextSize(13f);
        sub.setPadding(0, (int) (4 * dp), 0, (int) (14 * dp));
        root.addView(sub);

        statusView = new TextView(this);
        statusView.setTextColor(0xFFE6EDF3);
        statusView.setTextSize(13f);
        statusView.setPadding((int) (12 * dp), (int) (12 * dp), (int) (12 * dp), (int) (12 * dp));
        statusView.setBackground(makeBox(0xFF1B2028, 0xFF2D3542, (int) (10 * dp)));
        root.addView(statusView);

        btnPatchInstalled = addButton(root, tr("1. Vá bản đang cài (sbrowser)", "1. Patch installed (sbrowser)"), 0xFF2563EB, dp);
        btnPatchInstalled.setOnClickListener(v -> startPatchInstalled(PKG_MAIN));

        btnPatchBeta = addButton(root, tr("Vá bản Beta đang cài (sbrowser.beta)", "Patch installed Beta (sbrowser.beta)"), 0xFF1D4ED8, dp);
        btnPatchBeta.setOnClickListener(v -> startPatchInstalled(PKG_BETA));

        btnPickApk = addButton(root, tr("2. Chọn file .apk từ bộ nhớ (bản update mới)", "2. Pick .apk from storage (new update)"), 0xFF334155, dp);
        btnPickApk.setOnClickListener(v -> {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("*/*");
            startActivityForResult(intent, REQ_PICK_APK);
        });

        btnInstallPatched = addButton(root, tr("3. Cài đặt APK đã vá", "3. Install patched APK"), 0xFF059669, dp);
        btnInstallPatched.setOnClickListener(v -> onInstallClicked());

        btnUninstallMain = addButton(root, tr("Gỡ bản gốc (nếu khác chữ ký trước khi cài)", "Uninstall original (if signature differs)"), 0xFFB91C1C, dp);
        btnUninstallMain.setOnClickListener(v -> promptUninstall(lastPatchedTargetPkg));

        btnOpenSbrowser = addButton(root, tr("Mở Samsung Internet", "Open Samsung Internet"), 0xFF475569, dp);
        btnOpenSbrowser.setOnClickListener(v -> {
            Intent launch = getPackageManager().getLaunchIntentForPackage(lastPatchedTargetPkg);
            if (launch == null) launch = getPackageManager().getLaunchIntentForPackage(PKG_MAIN);
            if (launch != null) {
                startActivity(launch);
            } else {
                Toast.makeText(this, tr("Chưa cài Samsung Internet", "Samsung Internet is not installed"), Toast.LENGTH_SHORT).show();
            }
        });

        TextView logHeader = new TextView(this);
        logHeader.setText(tr("Nhật ký xử lý:", "Processing log:"));
        logHeader.setTextColor(0xFFA0AABB);
        logHeader.setTextSize(12f);
        logHeader.setPadding(0, (int) (14 * dp), 0, (int) (6 * dp));
        root.addView(logHeader);

        logView = new TextView(this);
        logView.setTextColor(0xFF9CDCFE);
        logView.setTextSize(11.5f);
        logView.setTypeface(Typeface.MONOSPACE);
        logView.setPadding((int) (10 * dp), (int) (10 * dp), (int) (10 * dp), (int) (10 * dp));
        logView.setBackground(makeBox(0xFF0B0D11, 0xFF232933, (int) (8 * dp)));
        logView.setText(tr("Sẵn sàng.", "Ready."));
        root.addView(logView);

        setContentView(scroll);
    }

    private Button addButton(LinearLayout root, String text, int color, float dp) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextColor(0xFFFFFFFF);
        b.setAllCaps(false);
        b.setBackground(makeBox(color, 0x00000000, (int) (10 * dp)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = (int) (10 * dp);
        root.addView(b, lp);
        return b;
    }

    private GradientDrawable makeBox(int fill, int stroke, int radius) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(fill);
        gd.setCornerRadius(radius);
        if (stroke != 0) gd.setStroke(2, stroke);
        return gd;
    }

    private void appendLog(final String msg) {
        runOnUiThread(() -> {
            String cur = logView.getText().toString();
            logView.setText((cur.equals("Sẵn sàng.") || cur.equals("Ready.")) ? msg : (cur + "\n" + msg));
        });
    }

    private void setBusy(final boolean b) {
        busy = b;
        runOnUiThread(() -> {
            btnPatchInstalled.setEnabled(!b);
            btnPatchBeta.setEnabled(!b);
            btnPickApk.setEnabled(!b);
            btnInstallPatched.setEnabled(!b && getPatchedApkFile().exists());
        });
    }

    private File getKeystoreFile() {
        return new File(getFilesDir(), "signing.p12");
    }

    private File getPatchedApkFile() {
        return new File(new File(getFilesDir(), "patched"), "sbrowser_patched.apk");
    }

    private void refreshStatus() {
        StringBuilder sb = new StringBuilder();
        String myCertSha = getPatcherCertSha256();
        sb.append(tr("Khóa ký của Patcher: ", "Patcher signing key: "))
                .append(myCertSha != null ? myCertSha.substring(0, 16) + "..." : tr("(sẽ tạo khi vá)", "(created on patch)")).append("\n\n");

        PackageInfo mainPi = getPkgInfo(PKG_MAIN);
        btnPatchInstalled.setEnabled(!busy && mainPi != null);
        if (mainPi != null) {
            String sig = getPackageCertSha256(mainPi);
            boolean sameKey = myCertSha != null && myCertSha.equalsIgnoreCase(sig);
            sb.append(tr("• Bản chính (", "• Main (")).append(PKG_MAIN).append(")\n");
            sb.append("  Ver: ").append(mainPi.versionName).append(" (").append(getVerCode(mainPi)).append(")\n");
            sb.append(tr("  Chữ ký: ", "  Signature: "))
                    .append(sameKey
                            ? tr("ĐÃ KÝ BẰNG PATCHER (update đè được)", "SIGNED BY PATCHER (in-place update ready)")
                            : tr("Chữ ký gốc/khác (", "Original/other key (") + shortHex(sig) + ")").append("\n\n");
        } else {
            sb.append(tr("• Bản chính: Chưa cài\n\n", "• Main: Not installed\n\n"));
        }

        PackageInfo betaPi = getPkgInfo(PKG_BETA);
        btnPatchBeta.setVisibility(betaPi != null ? android.view.View.VISIBLE : android.view.View.GONE);
        if (betaPi != null) {
            String sig = getPackageCertSha256(betaPi);
            boolean sameKey = myCertSha != null && myCertSha.equalsIgnoreCase(sig);
            sb.append("• Beta (").append(PKG_BETA).append(")\n");
            sb.append("  Ver: ").append(betaPi.versionName).append(" | ").append(sameKey ? tr("Khóa Patcher", "Patcher Key") : shortHex(sig)).append("\n\n");
        }

        PackageInfo wtPi = getPkgInfo(PKG_WEBTRANS);
        sb.append(tr("• Plugin dịch (six.webtrans): ", "• Translator plugin (six.webtrans): "))
                .append(wtPi != null ? (tr("Đã cài v", "Installed v") + wtPi.versionName) : tr("CHƯA CÀI", "NOT INSTALLED")).append("\n");

        File out = getPatchedApkFile();
        btnInstallPatched.setEnabled(!busy && out.exists());
        if (out.exists()) {
            sb.append(tr("\n• APK đã vá sẵn: ", "\n• Patched APK ready: ")).append(out.length() / (1024 * 1024)).append(" MB");
            if (!lastPatchedInfo.isEmpty()) sb.append(" (").append(lastPatchedInfo).append(")");
        }
        statusView.setText(sb.toString());
    }

    private void startPatchInstalled(String pkg) {
        PackageInfo pi = getPkgInfo(pkg);
        if (pi == null || pi.applicationInfo == null) {
            Toast.makeText(this, tr("Không tìm thấy ", "Not found: ") + pkg, Toast.LENGTH_SHORT).show();
            return;
        }
        File srcApk = new File(pi.applicationInfo.publicSourceDir);
        lastPatchedTargetPkg = pkg;
        lastPatchedInfo = pkg + " v" + pi.versionName;
        runPatchAsync(srcApk, false);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PICK_APK && resultCode == RESULT_OK && data != null && data.getData() != null) {
            Uri uri = data.getData();
            setBusy(true);
            logView.setText(tr("Đang sao chép file APK...", "Copying APK file..."));
            new Thread(() -> {
                try {
                    File tmpIn = new File(getCacheDir(), "picked_input.apk");
                    try (InputStream is = getContentResolver().openInputStream(uri);
                         BufferedOutputStream bos = new BufferedOutputStream(new FileOutputStream(tmpIn), 65536)) {
                        byte[] buf = new byte[65536];
                        int r;
                        while ((r = is.read(buf)) != -1) bos.write(buf, 0, r);
                    }
                    PackageInfo archive = getPackageManager().getPackageArchiveInfo(tmpIn.getAbsolutePath(), 0);
                    if (archive != null) {
                        lastPatchedTargetPkg = archive.packageName;
                        lastPatchedInfo = archive.packageName + " v" + archive.versionName;
                        appendLog("[INPUT] " + lastPatchedInfo);
                    } else {
                        lastPatchedTargetPkg = PKG_MAIN;
                        lastPatchedInfo = tr("APK từ bộ nhớ", "APK from storage");
                    }
                    runPatchSync(tmpIn, true);
                } catch (Exception e) {
                    appendLog("[ERROR] " + e.getMessage());
                } finally {
                    setBusy(false);
                    runOnUiThread(this::refreshStatus);
                }
            }).start();
        }
    }

    private void runPatchAsync(File inputApk, boolean deleteInputAfter) {
        setBusy(true);
        logView.setText(tr("Bắt đầu vá: ", "Patching: ") + inputApk.getName());
        new Thread(() -> {
            try {
                runPatchSync(inputApk, deleteInputAfter);
            } finally {
                setBusy(false);
                runOnUiThread(this::refreshStatus);
            }
        }).start();
    }

    private void runPatchSync(File inputApk, boolean deleteInputAfter) {
        try {
            File out = getPatchedApkFile();
            if (!out.getParentFile().exists()) out.getParentFile().mkdirs();
            long t0 = System.currentTimeMillis();
            byte[] helperDex = loadAssetBytes("ext_helper.dex");
            ApkPatcherEngine.patchAndSign(inputApk, out, getKeystoreFile(), helperDex, this::appendLog);
            long sec = (System.currentTimeMillis() - t0) / 1000;
            appendLog(tr("Hoàn tất trong ", "Done in ") + sec + tr("s. Nhấn nút 3 để cài đặt.", "s. Tap button 3 to install."));
        } catch (Exception e) {
            appendLog("[ERROR] " + e.getClass().getSimpleName() + ": " + e.getMessage());
        } finally {
            if (deleteInputAfter && inputApk.exists()) inputApk.delete();
        }
    }

    private byte[] loadAssetBytes(String assetName) throws Exception {
        try (InputStream is = getAssets().open(assetName);
             java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int r;
            while ((r = is.read(buf)) != -1) bos.write(buf, 0, r);
            return bos.toByteArray();
        }
    }

    private void onInstallClicked() {
        File out = getPatchedApkFile();
        if (!out.exists()) {
            Toast.makeText(this, tr("Chưa có APK đã vá", "No patched APK yet"), Toast.LENGTH_SHORT).show();
            return;
        }
        if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
            new AlertDialog.Builder(this)
                    .setTitle(tr("Cần quyền cài đặt ứng dụng", "Install permission required"))
                    .setMessage(tr(
                            "Hãy bật \"Cho phép từ nguồn này\" cho SI SIX Patcher rồi bấm Cài đặt lại.",
                            "Enable \"Allow from this source\" for SI SIX Patcher, then tap Install again."))
                    .setPositiveButton(tr("Mở Cài đặt", "Open Settings"), (d, w) -> {
                        Intent i = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                Uri.parse("package:" + getPackageName()));
                        startActivity(i);
                    })
                    .setNegativeButton(tr("Hủy", "Cancel"), null)
                    .show();
            return;
        }

        // Check signature conflict before launching installer
        PackageInfo installed = getPkgInfo(lastPatchedTargetPkg);
        String myCert = getPatcherCertSha256();
        if (installed != null && myCert != null) {
            String curSig = getPackageCertSha256(installed);
            if (curSig != null && !myCert.equalsIgnoreCase(curSig)) {
                new AlertDialog.Builder(this)
                        .setTitle(tr("Khác chữ ký với bản đang cài", "Signature mismatch"))
                        .setMessage(tr(
                                "Bản " + lastPatchedTargetPkg + " đang cài dùng chữ ký gốc (" + shortHex(curSig)
                                + "). Android sẽ không cho cài đè trực tiếp.\n\n"
                                + "Bạn cần gỡ bản đang cài trước (lưu ý: sẽ xóa dữ liệu tab/bookmark cục bộ nếu chưa đồng bộ), rồi bấm nút 3 để cài bản đã vá. Từ các lần update sau dùng chung khóa này sẽ cài đè giữ nguyên dữ liệu.",
                                "Installed " + lastPatchedTargetPkg + " uses the original signature (" + shortHex(curSig)
                                + "). Android will block an in-place overwrite.\n\n"
                                + "Uninstall the existing app first (note: local unsynced tabs/bookmarks will be cleared), then tap button 3 to install the patched APK. Future updates signed with this key will install in-place."))
                        .setPositiveButton(tr("Gỡ bản đang cài", "Uninstall existing"), (d, w) -> promptUninstall(lastPatchedTargetPkg))
                        .setNeutralButton(tr("Vẫn thử cài", "Try anyway"), (d, w) -> launchInstaller(out))
                        .setNegativeButton(tr("Đóng", "Close"), null)
                        .show();
                return;
            }
        }
        launchInstaller(out);
    }

    private void promptUninstall(String pkg) {
        Intent del = new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + pkg));
        startActivity(del);
    }

    private void launchInstaller(File out) {
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(PatcherProvider.getPatchedApkUri(), "application/vnd.android.package-archive");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(intent);
    }

    private PackageInfo getPkgInfo(String pkg) {
        try {
            int flags = Build.VERSION.SDK_INT >= 28 ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES;
            return getPackageManager().getPackageInfo(pkg, flags);
        } catch (Throwable t) {
            return null;
        }
    }

    private static long getVerCode(PackageInfo pi) {
        if (Build.VERSION.SDK_INT >= 28) return pi.getLongVersionCode();
        return pi.versionCode;
    }

    private String getPatcherCertSha256() {
        try {
            File ks = getKeystoreFile();
            if (!ks.exists()) return null;
            SelfSignedCert.SigningIdentity id = SelfSignedCert.loadOrCreate(ks);
            return sha256Hex(id.certificate.getEncoded());
        } catch (Throwable t) {
            return null;
        }
    }

    private static String getPackageCertSha256(PackageInfo pi) {
        try {
            Signature[] sigs = null;
            if (Build.VERSION.SDK_INT >= 28 && pi.signingInfo != null) {
                sigs = pi.signingInfo.getApkContentsSigners();
                if (sigs == null || sigs.length == 0) sigs = pi.signingInfo.getSigningCertificateHistory();
            } else {
                sigs = pi.signatures;
            }
            if (sigs != null && sigs.length > 0) {
                return sha256Hex(sigs[0].toByteArray());
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static String sha256Hex(byte[] data) throws Exception {
        byte[] d = MessageDigest.getInstance("SHA-256").digest(data);
        StringBuilder sb = new StringBuilder(d.length * 2);
        for (byte b : d) sb.append(String.format(Locale.US, "%02x", b & 0xff));
        return sb.toString();
    }

    private static String shortHex(String s) {
        if (s == null) return "?";
        return s.length() > 10 ? s.substring(0, 10) + "..." : s;
    }
}
