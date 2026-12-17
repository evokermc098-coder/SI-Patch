package com.kryscope.sbrowser;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Service;
import android.content.ComponentName;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.ApplicationInfo;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.util.Log;
import android.view.View;
import android.widget.Toast;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.json.JSONArray;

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

    /**
     * Binds to an extension's ExClientService, falling back to in-process loading via
     * createPackageContext if OEM background startup restrictions (e.g. ColorOS OplusAppStartupManager)
     * block cross-app bindService.
     */
    public static boolean bindExClientService(
            final Context ctx, final Intent intent, final ServiceConnection conn, int flags) {
        final ComponentName cn = intent != null ? intent.getComponent() : null;
        if (cn != null && "com.samsung.android.six.webtrans".equals(cn.getPackageName()) && conn != null) {
            final IBinder bridgeBinder = WebTransBridge.getBinder();
            if (bridgeBinder != null) {
                Log.d("SixClientService", "Using in-process WebTransBridge for six.webtrans");
                new Handler(Looper.getMainLooper()).post(new Runnable() {
                    @Override
                    public void run() {
                        conn.onServiceConnected(cn, bridgeBinder);
                    }
                });
                return true;
            }
        }
        boolean ok = false;
        try {
            ok = ctx.bindService(intent, conn, flags);
        } catch (Throwable t) {
            Log.w("SixClientService", "bindService threw: " + t.getMessage());
        }
        if (!ok) {
            Log.w("SixClientService", "bindService returned false; loading ExClientService in-process");
            return loadExClientServiceInProcess(ctx, intent, conn);
        }
        new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
            @Override
            public void run() {
                if (!isSixClientBound(conn)) {
                    Log.w("SixClientService", "bindService timed out (OEM blocked?); loading ExClientService in-process");
                    try {
                        ctx.unbindService(conn);
                    } catch (Throwable ignored) {
                    }
                    loadExClientServiceInProcess(ctx, intent, conn);
                }
            }
        }, 500L);
        return true;
    }

    private static boolean isSixClientBound(ServiceConnection conn) {
        if (conn == null) return false;
        try {
            Field fOuter = conn.getClass().getDeclaredField("this$0");
            fOuter.setAccessible(true);
            Object outer = fOuter.get(conn);
            if (outer != null) {
                Field fBound = outer.getClass().getDeclaredField("mBound");
                fBound.setAccessible(true);
                return fBound.getBoolean(outer);
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static boolean loadExClientServiceInProcess(
            Context ctx, Intent intent, final ServiceConnection conn) {
        try {
            final ComponentName cn = intent != null ? intent.getComponent() : null;
            if (cn == null || conn == null) return false;
            String pkgName = cn.getPackageName();
            String clsName = cn.getClassName();
            Context pkgCtx = ctx.createPackageContext(
                    pkgName, Context.CONTEXT_INCLUDE_CODE | Context.CONTEXT_IGNORE_SECURITY);
            Context serviceBaseCtx = (pkgCtx.getApplicationContext() != null)
                    ? pkgCtx
                    : new ContextWrapper(pkgCtx) {
                        @Override
                        public Context getApplicationContext() {
                            return this;
                        }
                    };
            Class<?> svcCls = pkgCtx.getClassLoader().loadClass(clsName);
            Service svc = (Service) svcCls.getDeclaredConstructor().newInstance();
            Method attachBase = ContextWrapper.class.getDeclaredMethod("attachBaseContext", Context.class);
            attachBase.setAccessible(true);
            attachBase.invoke(svc, serviceBaseCtx);
            svc.onCreate();
            final IBinder binder = svc.onBind(intent);
            if (binder == null) {
                Log.e("SixClientService", "In-process ExClientService.onBind returned null for " + pkgName);
                return false;
            }
            Log.d("SixClientService", "In-process ExClientService ready for " + pkgName);
            new Handler(Looper.getMainLooper()).post(new Runnable() {
                @Override
                public void run() {
                    conn.onServiceConnected(cn, binder);
                }
            });
            return true;
        } catch (Throwable t) {
            Log.e("SixClientService", "loadExClientServiceInProcess failed: " + t, t);
            return false;
        }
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

    /** In-process Messenger bridge for com.samsung.android.six.webtrans using online translation. */
    private static final class WebTransBridge {
        private static final int MSG_ADD = 0x640;
        private static final int MSG_UNBIND = 0x641;
        private static final int MSG_ADD_OBJ = 0x642;
        private static final int MSG_RUN = 0x643;
        private static final int MSG_CLEAR = 0x645;

        private static final ExecutorService EXECUTOR = Executors.newFixedThreadPool(4);
        private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());
        private static final ConcurrentHashMap<String, Messenger> REPLIES = new ConcurrentHashMap<>();
        private static final ConcurrentHashMap<String, Bundle> BUNDLES = new ConcurrentHashMap<>();
        private static Messenger sMessenger;

        private static volatile String sSrcLang = "en";
        private static volatile String sTgtLang = "vi";

        static synchronized IBinder getBinder() {
            if (sMessenger == null) {
                sMessenger = new Messenger(new Handler(Looper.getMainLooper()) {
                    @Override
                    public void handleMessage(Message msg) {
                        handleBridgeMessage(msg);
                    }
                });
            }
            return sMessenger.getBinder();
        }

        private static void handleBridgeMessage(Message msg) {
            if (msg == null) return;
            if (msg.what == MSG_UNBIND) {
                REPLIES.clear();
                BUNDLES.clear();
                return;
            }
            if (!(msg.obj instanceof Bundle)) return;
            Bundle b = (Bundle) msg.obj;
            String id = b.getString("id");
            if (id == null) return;

            if (msg.what == MSG_ADD) {
                if (msg.replyTo != null) REPLIES.put(id, msg.replyTo);
                BUNDLES.put(id, b);
                return;
            }

            if (msg.what == MSG_ADD_OBJ || msg.what == MSG_CLEAR) {
                Messenger replyTo = REPLIES.remove(id);
                BUNDLES.remove(id);
                if (replyTo != null) {
                    try {
                        replyTo.send(Message.obtain(null, msg.what, msg.arg1, 0, b));
                    } catch (Throwable ignored) {
                    }
                }
                return;
            }

            if (msg.what == MSG_RUN) {
                final String method = b.getString("methoadName");
                final ArrayList<String> params = b.getStringArrayList("paramList");
                final int arg1 = msg.arg1;
                dispatchMethod(id, arg1, method, params);
            }
        }

        private static void dispatchMethod(
                final String id, final int arg1, String method, ArrayList<String> params) {
            if (method == null) {
                sendResult(id, arg1, listOf("Run-Fail", "null method"));
                return;
            }
            if ("translate".equals(method) || "translateTag".equals(method)) {
                final String src = (params != null && params.size() >= 3)
                        ? paramAt(params, 0, sSrcLang) : sSrcLang;
                final String tgt = (params != null && params.size() >= 3)
                        ? paramAt(params, 1, sTgtLang) : sTgtLang;
                final String text = (params != null && params.size() >= 3)
                        ? paramAt(params, 2, "")
                        : paramAt(params, 0, "");
                EXECUTOR.execute(new Runnable() {
                    @Override
                    public void run() {
                        sendResult(id, arg1, translateOnline(src, tgt, text));
                    }
                });
                return;
            }
            ArrayList<String> res = new ArrayList<>();
            if ("refreshTranslator".equals(method)
                    || "clearTranslator".equals(method)
                    || "setTag".equals(method)
                    || "setPivot".equals(method)
                    || "setImgTrans".equals(method)
                    || "downloadLanguage".equals(method)
                    || "deleteLanguageList".equals(method)
                    || "deleteAllLanguageList".equals(method)) {
                res.add("Success");
            } else if ("setSourceLanguage".equals(method)) {
                if (params != null && !params.isEmpty()) sSrcLang = params.get(0);
                res.add("Success");
            } else if ("setTargetLanguage".equals(method)) {
                if (params != null && !params.isEmpty()) sTgtLang = params.get(0);
                res.add("Success");
            } else if ("getSourceLanguageList".equals(method)
                    || "getTargetLanguageList".equals(method)
                    || "getAvailableLanguageList".equals(method)
                    || "getAvailableLangListWithLocale".equals(method)
                    || "getAvailableLangpackListWithLocale".equals(method)
                    || "getSupportAllLanguageList".equals(method)) {
                res.addAll(supportedLanguages());
            } else if ("isLanguageAvailable".equals(method)) {
                res.add("True");
            } else if ("isPivot".equals(method) || "isTag".equals(method) || "isImgTrans".equals(method)) {
                res.add("0");
            } else if ("identifyLanguage".equals(method)) {
                res.add(guessLang(paramAt(params, 0, "")));
                res.add("0");
                res.add("0");
                res.add("1");
            } else {
                res.add("Success");
            }
            sendResult(id, arg1, res);
        }

        private static String paramAt(ArrayList<String> params, int idx, String defVal) {
            return (params != null && idx < params.size() && params.get(idx) != null)
                    ? params.get(idx)
                    : defVal;
        }

        private static ArrayList<String> listOf(String... items) {
            return new ArrayList<>(Arrays.asList(items));
        }

        private static ArrayList<String> supportedLanguages() {
            return listOf(
                    "en", "vi", "zh", "ja", "ko", "fr", "de", "es", "ru", "th", "id",
                    "pt", "it", "ar", "hi", "pl", "tr", "nl", "cs", "bg", "hr", "hu",
                    "ro", "sr", "da", "no", "fi", "sv", "bn", "gu", "mr", "ta", "te");
        }

        private static String guessLang(String text) {
            if (text == null || text.isEmpty()) return "en";
            for (int i = 0; i < text.length(); i++) {
                char c = text.charAt(i);
                if (c >= 0x4E00 && c <= 0x9FFF) return "zh";
                if (c >= 0x3040 && c <= 0x30FF) return "ja";
                if (c >= 0xAC00 && c <= 0xD7AF) return "ko";
                if (c >= 0x0400 && c <= 0x04FF) return "ru";
                if (c >= 0x0600 && c <= 0x06FF) return "ar";
                if (c >= 0x0E00 && c <= 0x0E7F) return "th";
            }
            return "en";
        }

        private static String mapLang(String lang) {
            if (lang == null || lang.isEmpty() || "und".equals(lang)) return "auto";
            if ("zhcn".equals(lang) || "zh-CN".equalsIgnoreCase(lang)) return "zh-CN";
            if ("zhtw".equals(lang) || "zh-TW".equalsIgnoreCase(lang)) return "zh-TW";
            if ("ptbr".equals(lang)) return "pt";
            if ("frca".equals(lang)) return "fr";
            if ("esmx".equals(lang) || "esus".equals(lang)) return "es";
            return lang;
        }

        private static ArrayList<String> translateOnline(String src, String tgt, String text) {
            ArrayList<String> out = new ArrayList<>();
            if (text == null || text.isEmpty()) {
                out.add("");
                return out;
            }
            HttpURLConnection conn = null;
            try {
                String urlStr = "https://translate.googleapis.com/translate_a/single?client=gtx&sl="
                        + URLEncoder.encode(mapLang(src), "UTF-8")
                        + "&tl=" + URLEncoder.encode(mapLang(tgt), "UTF-8")
                        + "&dt=t&q=" + URLEncoder.encode(text, "UTF-8");
                conn = (HttpURLConnection) new URL(urlStr).openConnection();
                conn.setConnectTimeout(8000);
                conn.setReadTimeout(8000);
                conn.setRequestProperty("User-Agent", "Mozilla/5.0");
                StringBuilder sb = new StringBuilder();
                try (BufferedReader br = new BufferedReader(
                        new InputStreamReader(conn.getInputStream(), "UTF-8"))) {
                    String line;
                    while ((line = br.readLine()) != null) sb.append(line);
                }
                JSONArray root = new JSONArray(sb.toString());
                JSONArray sentences = root.getJSONArray(0);
                StringBuilder translated = new StringBuilder();
                for (int i = 0; i < sentences.length(); i++) {
                    JSONArray seg = sentences.optJSONArray(i);
                    if (seg != null) {
                        String part = seg.optString(0);
                        if (part != null) translated.append(part);
                    }
                }
                String res = translated.toString();
                out.add(res.isEmpty() ? text : res);
            } catch (Throwable t) {
                Log.e("WebTransBridge", "translate failed: " + t);
                out.add("Run-Fail");
                out.add(String.valueOf(t));
            } finally {
                if (conn != null) conn.disconnect();
            }
            return out;
        }

        private static void sendResult(final String id, final int arg1, final ArrayList<String> list) {
            MAIN_HANDLER.post(new Runnable() {
                @Override
                public void run() {
                    Messenger replyTo = REPLIES.remove(id);
                    Bundle b = BUNDLES.remove(id);
                    if (replyTo != null && b != null) {
                        b.putStringArrayList("returnList", list);
                        try {
                            replyTo.send(Message.obtain(null, MSG_RUN, arg1, 0, b));
                        } catch (Throwable t) {
                            Log.e("WebTransBridge", "reply send failed: " + t);
                        }
                    }
                }
            });
        }
    }
}
