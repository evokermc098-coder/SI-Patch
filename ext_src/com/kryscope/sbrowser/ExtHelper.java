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

/** Entry points injected into Samsung Internet Add-ons UI. */
public final class ExtHelper {
    public static final String CWS_URL = "https://chromewebstore.google.com/";

    private ExtHelper() {}

    public static void onMoreAddOnsClick(View view) {
        final Activity activity = findActivity(view != null ? view.getContext() : null);
        if (activity == null) {
            return;
        }
        final CharSequence[] options = new CharSequence[] {
            "Chrome Web Store (PC)",
            "Cài file .crx / .zip từ máy"
        };
        new AlertDialog.Builder(activity)
            .setTitle("Tiện ích mở rộng PC")
            .setItems(options, new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface dialog, int which) {
                    if (which == 0) {
                        openWebStore(activity);
                    } else if (which == 1) {
                        CrxPickerFragment.start(activity);
                    }
                }
            })
            .setNegativeButton("Đóng", null)
            .show();
    }

    public static void openWebStore(Activity activity) {
        try {
            String pkg = activity.getPackageName();
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(CWS_URL));
            intent.setPackage(pkg);
            intent.putExtra("com.android.browser.application_id", pkg);
            activity.startActivity(intent);
        } catch (Throwable t) {
            Toast.makeText(activity, "Lỗi mở Web Store: " + t.getMessage(), Toast.LENGTH_LONG).show();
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
