/**
 * <h2>نماذج البيانات (Domain)</h2>
 * <p>
 * كائنات POJO بسيطة تمثّل مستندات Appwrite كما تُعرَض في الواجهة أو تُمرَّر إلى {@link com.example.myapplication.data.AppWriteLink}.
 * لا تحتوي على منطق شبكة؛ الحقول عامة ({@code public}) لتسهيل التعبئة من JSON دون getters منفصلة.
 * </p>
 * <ul>
 *   <li>{@link com.example.myapplication.model.LessonSubject} — موضوع درس (مجموعة {@code lesson_subjects}).</li>
 *   <li>{@link com.example.myapplication.model.SubjectActivityEntry} — حدث ضمن موضوع (مجموعة {@code subject_activities}).</li>
 *   <li>{@link com.example.myapplication.model.UserProfile} — بروفايل المستخدم (مجموعة البروفايل في Appwrite).</li>
 * </ul>
 */
package com.example.myapplication.model;
