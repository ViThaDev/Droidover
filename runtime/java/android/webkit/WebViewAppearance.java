package android.webkit;

import android.content.Context;
import android.util.TypedValue;

/** Android WebView's author theme selection follows the view Context's
 * isLightTheme attribute. An absent attribute means light, per WebSettings. */
final class WebViewAppearance {
    static boolean isDark(Context context) {
        if (context == null) return false;
        TypedValue value = new TypedValue();
        return context.getTheme() != null
            && context.getTheme().resolveAttribute(android.R.attr.isLightTheme, value, true)
            && value.data == 0;
    }
}
