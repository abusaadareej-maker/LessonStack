package com.example.myapplication.ui;

import android.app.Activity;

import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsControllerCompat;

/**
 * <p>ضبط نوافذ الأنشطة التي تستخدم {@code EdgeToEdge}: المحتوى يمتد تحت شريط الحالة،
 * مع أيقونات حالة فاتحة (بيضاء) لأن الهيدر غامق في تدفق الدروس.</p>
 * <p>شريط التنقل يُضبط بمظهر فاتح ليتناسب مع الخلفية السفلية الفاتحة للشاشات.</p>
 */
public final class SystemUiHelper {

    private SystemUiHelper() {}

    public static void applyLessonStackSystemBars(Activity activity) {
        WindowCompat.setDecorFitsSystemWindows(activity.getWindow(), false);
        WindowInsetsControllerCompat controller =
                WindowCompat.getInsetsController(activity.getWindow(), activity.getWindow().getDecorView());
        controller.setAppearanceLightStatusBars(false);
        controller.setAppearanceLightNavigationBars(true);
    }
}
