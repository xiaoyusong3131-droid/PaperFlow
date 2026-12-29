package com.paperflow.editor;

import android.annotation.TargetApi;
import android.app.Activity;
import android.graphics.Color;
import android.os.Build;
import android.view.View;
import android.view.Window;

/** Keeps Android 11+ framework references out of the startup path on API 26-29. */
final class SystemBarCompat {
    private SystemBarCompat() {}

    static void configure(Activity activity, View root, Runnable onInsets) {
        Window window = activity.getWindow();
        window.setStatusBarColor(0xfff5f7fb);
        window.setNavigationBarColor(Color.WHITE);
        if (Build.VERSION.SDK_INT >= 30) {
            Api30.configure(window, root, onInsets);
        } else {
            int flags = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (Build.VERSION.SDK_INT >= 26) {
                flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            }
            window.getDecorView().setSystemUiVisibility(flags);
        }
    }

    @TargetApi(30)
    private static final class Api30 {
        private Api30() {}

        static void configure(Window window, View root, Runnable onInsets) {
            window.setDecorFitsSystemWindows(false);
            root.setOnApplyWindowInsetsListener((view, insets) -> {
                android.graphics.Insets systemInsets = insets.getInsets(
                    android.view.WindowInsets.Type.systemBars()
                        | android.view.WindowInsets.Type.displayCutout());
                view.setPadding(systemInsets.left, systemInsets.top,
                    systemInsets.right, systemInsets.bottom);
                view.post(onInsets);
                return insets;
            });
            android.view.WindowInsetsController controller = window.getInsetsController();
            if (controller != null) {
                int appearance = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                    | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                controller.setSystemBarsAppearance(appearance, appearance);
            } else {
                window.getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                        | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
            }
        }
    }
}
