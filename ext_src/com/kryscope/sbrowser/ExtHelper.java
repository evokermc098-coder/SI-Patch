package com.kryscope.sbrowser;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.view.View;
import android.widget.Toast;
import java.util.Locale;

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
