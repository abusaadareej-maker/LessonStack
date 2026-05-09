package com.example.myapplication.model;

/**
 * حدث مرتبط بموضوع في مجموعة Appwrite {@code subject_activities}.
 * <p>الحقل {@code type}: {@link #TYPE_TEXT}، {@link #TYPE_IMAGE}، {@link #TYPE_NOTE}، {@link #TYPE_AUDIO}.</p>
 * <p>للوسائط: {@code fileId} يشير لملف مرفوع في دلو التخزين؛ النصوص في {@code textContent} أو {@code title} حسب نوع الواجهة.</p>
 * <p>{@code createdAtMs} يُستخرج من الطابع الزمني للمستند لفرز المحادثة.</p>
 */
public class SubjectActivityEntry {
    public static final String TYPE_TEXT = "text";
    public static final String TYPE_IMAGE = "image";
    public static final String TYPE_NOTE = "note";
    public static final String TYPE_AUDIO = "audio";

    public String id = "";
    public String userId = "";
    public String subjectId = "";
    public String type = TYPE_NOTE;
    public String title = "";
    public String textContent = "";
    /** معرف ملف في التخزين للصورة أو الصوت */
    public String fileId = "";
    /** من {@code $createdAt} في Appwrite؛ 0 إن لم يُعرف. */
    public long createdAtMs;
}
