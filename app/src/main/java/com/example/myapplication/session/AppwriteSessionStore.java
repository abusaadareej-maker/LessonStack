package com.example.myapplication.session;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * <p>تخزين بسيط لجلسة المستخدم بعد تسجيل الدخول: سلسلة الكوكي التي يتوقعها Appwrite في رؤوس الطلبات،
 * مع {@code userId} و{@code email} للعرض والفلترة المحلية.</p>
 * <p>لا يُخزَّن كلمة المرور. {@link #clear} تُستدعى عند تسجيل الخروج أو عند فشل التحقق من الجلسة.</p>
 */
public final class AppwriteSessionStore {

    private static final String PREFS = "appwrite_auth_prefs";
    private static final String K_COOKIE = "session_cookie";
    private static final String K_USER = "user_id";
    private static final String K_EMAIL = "email";

    private AppwriteSessionStore() {}

    public static void save(Context ctx, String cookie, String userId, String email) {
        prefs(ctx).edit()
                .putString(K_COOKIE, cookie != null ? cookie : "")
                .putString(K_USER, userId != null ? userId : "")
                .putString(K_EMAIL, email != null ? email : "")
                .apply();
    }

    public static void clear(Context ctx) {
        prefs(ctx).edit().clear().apply();
    }

    public static boolean hasSession(Context ctx) {
        return !prefs(ctx).getString(K_COOKIE, "").isEmpty();
    }

    public static String getCookie(Context ctx) {
        return prefs(ctx).getString(K_COOKIE, "");
    }

    public static String getUserId(Context ctx) {
        return prefs(ctx).getString(K_USER, "");
    }

    public static String getEmail(Context ctx) {
        return prefs(ctx).getString(K_EMAIL, "");
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
