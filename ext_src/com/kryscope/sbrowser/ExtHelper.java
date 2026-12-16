package com.kryscope.sbrowser;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.net.Uri;
import android.util.Log;
import android.view.View;
import android.widget.Toast;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.Enumeration;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Entry points injected into Samsung Internet Add-ons UI. */
public final class ExtHelper {
    public static final String CWS_URL = "https://chromewebstore.google.com/";
    public static final int REQ_PICK_CRX = 0x4352;

    private ExtHelper() {}

    private static String tr(String vi, String en) {
        return "vi".equalsIgnoreCase(Locale.getDefault().getLanguage()) ? vi : en;
    }

    public static void onMoreAddOnsClick(View view) {
        final Activity activity = findActivity(view != null ? view.getContext() : null);
        if (activity == null) {
            return;
        }
        final CharSequence[] options = new CharSequence[] {
            "Chrome Web Store (PC)",
            tr("Cài file .crx / .zip từ máy", "Install .crx / .zip from device")
        };
        new AlertDialog.Builder(activity)
            .setTitle(tr("Tiện ích mở rộng PC", "PC Extensions"))
            .setItems(options, new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface dialog, int which) {
                    if (which == 0) {
                        openWebStore(activity);
                    } else if (which == 1) {
                        startCrxPicker(activity);
                    }
                }
            })
            .setNegativeButton(tr("Đóng", "Close"), null)
            .show();
    }

    public static void startCrxPicker(Activity activity) {
        try {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("*/*");
            activity.startActivityForResult(intent, REQ_PICK_CRX);
        } catch (Throwable t) {
            Toast.makeText(activity, tr("Không mở được trình chọn file: ", "Cannot open file picker: ") + t.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    public static boolean handleActivityResult(final Activity activity, int requestCode, int resultCode, Intent data) {
        if (requestCode != REQ_PICK_CRX) {
            return false;
        }
        if (resultCode != Activity.RESULT_OK || data == null || data.getData() == null) {
            return true;
        }
        final Uri uri = data.getData();
        Toast.makeText(activity, tr("Đang xử lý gói tiện ích...", "Processing extension package..."), Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() {
            @Override
            public void run() {
                CrxPickerFragment.installFromUri(activity, uri);
            }
        }).start();
        return true;
    }

    public static void openWebStore(Activity activity) {
        try {
            String pkg = activity.getPackageName();
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(CWS_URL));
            intent.setPackage(pkg);
            intent.putExtra("com.android.browser.application_id", pkg);
            activity.startActivity(intent);
        } catch (Throwable t) {
            Toast.makeText(activity, tr("Lỗi mở Web Store: ", "Failed to open Web Store: ") + t.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    public static int resolveUaOverride(int opt, String url) {
        if (opt == 0 && url != null) {
            if (url.startsWith("https://chromewebstore.google.com")
                    || url.startsWith("https://chrome.google.com/webstore")) {
                return 2; // UA_OVERRIDE_TRUE
            }
        }
        return opt;
    }

    /**
     * Routes Samsung Account OAuth Custom Tab through an official Play-allowlisted browser
     * (Chrome/Brave/Firefox/Edge) when installed so Passkey & Google Sign-In work seamlessly.
     */
    public static String resolveSaSdkBrowser(Context ctx) {
        try {
            if (ctx != null && ctx.getPackageManager() != null) {
                String[] candidates = {
                    "com.android.chrome",
                    "com.brave.browser",
                    "org.mozilla.firefox",
                    "com.microsoft.emmx"
                };
                for (String pkg : candidates) {
                    try {
                        ApplicationInfo ai = ctx.getPackageManager().getApplicationInfo(pkg, 0);
                        if (ai != null) {
                            return pkg;
                        }
                    } catch (Throwable ignored) {}
                }
            }
        } catch (Throwable ignored) {}
        return ctx != null ? ctx.getPackageName() : "com.sec.android.app.sbrowser";
    }

    /**
     * Reads the .crx directly from the installed SIX package's APK assets/
     * so ColorOS/MIUI background ContentProvider restrictions cannot block installation.
     */
    public static String copyCrxFromSixPackageDirect(String pkgName, Context ctx) {
        if (ctx == null || pkgName == null || pkgName.isEmpty()) {
            return null;
        }
        int dot = pkgName.lastIndexOf('.');
        String lastSeg = (dot >= 0 && dot + 1 < pkgName.length()) ? pkgName.substring(dot + 1) : pkgName;
        File outDir = new File(ctx.getFilesDir(), "ext_tmp/" + pkgName);
        if (!outDir.exists() && !outDir.mkdirs()) {
            Log.e("SixPkgUpdater", "Direct copy: mkdirs failed for " + outDir);
            return null;
        }
        File outFile = new File(outDir, lastSeg + ".crx");

        // 1. Try reading directly from installed APK sourceDir (bypasses ColorOS OplusAppStartupManager)
        try {
            ApplicationInfo ai = ctx.getPackageManager().getApplicationInfo(pkgName, 0);
            if (ai != null && ai.sourceDir != null) {
                try (ZipFile zf = new ZipFile(ai.sourceDir)) {
                    ZipEntry entry = zf.getEntry("assets/" + lastSeg + ".crx");
                    if (entry == null) entry = zf.getEntry("assets/dist.crx");
                    if (entry == null) {
                        Enumeration<? extends ZipEntry> en = zf.entries();
                        while (en.hasMoreElements()) {
                            ZipEntry e = en.nextElement();
                            String n = e.getName();
                            if (n.startsWith("assets/") && n.endsWith(".crx")) {
                                entry = e;
                                break;
                            }
                        }
                    }
                    if (entry != null) {
                        try (InputStream in = zf.getInputStream(entry);
                             FileOutputStream out = new FileOutputStream(outFile)) {
                            byte[] buf = new byte[32768];
                            int r;
                            long total = 0;
                            while ((r = in.read(buf)) > 0) {
                                out.write(buf, 0, r);
                                total += r;
                            }
                            if (total > 0) {
                                Log.d("SixPkgUpdater", "Direct APK copy ok: " + entry.getName() + " (" + total + " B)");
                                return outFile.getAbsolutePath();
                            }
                        }
                    }
                }
            }
        } catch (Throwable t) {
            Log.w("SixPkgUpdater", "Direct APK copy fallback triggered: " + t.getMessage());
        }

        // 2. Fallback to original ContentProvider URI
        try (InputStream in = ctx.getContentResolver().openInputStream(Uri.parse("content://" + pkgName + ".contentprovider"))) {
            if (in != null) {
                try (FileOutputStream out = new FileOutputStream(outFile)) {
                    byte[] buf = new byte[32768];
                    int r;
                    long total = 0;
                    while ((r = in.read(buf)) > 0) {
                        out.write(buf, 0, r);
                        total += r;
                    }
                    if (total > 0) {
                        return outFile.getAbsolutePath();
                    }
                }
            }
        } catch (Throwable t) {
            Log.e("SixPkgUpdater", "copyCrxFromSixPackageDirect failed: " + t.getMessage());
        }
        return null;
    }

    private static Activity findActivity(Context ctx) {
        while (ctx instanceof ContextWrapper) {
            if (ctx instanceof Activity) {
                return (Activity) ctx;
            }
            ctx = ((ContextWrapper) ctx).getBaseContext();
        }
        return null;
    }
}
