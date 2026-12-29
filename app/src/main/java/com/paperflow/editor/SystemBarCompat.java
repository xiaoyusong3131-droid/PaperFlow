package com.paperflow.editor;

import android.annotation.TargetApi;
import android.app.Activity;
import android.graphics.Color;
import android.os.Build;
import android.view.View;
import android.view.Window;

/** Configures system bars only after the Activity content has created its DecorView. */
final class SystemBarCompat {
    private SystemBarCompat() {}

    static void configure(Activity activity, View root, Runnable onInsets) {
        Window window = activity.getWindow();
        window.setStatusBarColor(0xfff5f7fb);
        window.setNavigationBarColor(Color.WHITE);
        // setContentView(root) must run before this method. Getting the decor here also
        // guarantees that the Window owns a DecorView before any API 30 inset work begins.
        View decor = window.getDecorView();
        if (Build.VERSION.SDK_INT >= 30) {
            Api30.configure(window, decor, root, onInsets);
        } else {
            int flags = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (Build.VERSION.SDK_INT >= 26) {
                flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            }
            decor.setSystemUiVisibility(flags);
        }
    }

    @TargetApi(30)
    private static final class Api30 {
        private Api30() {}

        static void configure(Window window, View decor, View root, Runnable onInsets) {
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
            // Use the long-supported appearance flags instead of Window.getInsetsController().
            // On some vendor ROMs that Window API dereferences a missing internal DecorView
            // during early Activity startup and throws before the first frame is displayed.
            decor.setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                    | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        }
    }
}
