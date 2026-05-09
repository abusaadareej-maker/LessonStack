package com.example.myapplication.model;

/**
 * موضوع دراسي في مجموعة Appwrite {@code lesson_subjects}.
 * <p>{@code sortOrder} يحدد ترتيب العرض في القائمة بعد السحب. {@code details} يظهر تحت عنوان الموضوع في شاشة الأحداث.</p>
 */
public class LessonSubject {
    public String id = "";
    public String userId = "";
    public String name = "";
    /** وصف أو تفاصيل إضافية تظهر أعلى صفحة أحداث الموضوع */
    public String details = "";
    /** لون العرض، مثل #C9A227 */
    public String colorHex = "#FFFFFF";
    public int sortOrder = 0;
}
