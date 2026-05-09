package com.example.myapplication.model;

import java.util.HashMap;
import java.util.Map;

/**
 * صف يطابق حقول مستند جدول Appwrite {@code user_profiles}.
 * <p>{@link #toDataMap()} يُجهّز خريطة للإرسال في PATCH/POST مع قيم فارغة آمنة عبر {@code nz}.</p>
 */
public class UserProfile {
    public String firstName = "";
    public String lastName = "";
    /** تاريخ الميلاد بصيغة yyyy-MM-dd */
    public String birthDate = "";
    public String email = "";
    public String phone = "";
    /** معرف ملف التخزين للصورة الشخصية */
    public String avatarFileId = "";
    /** عمر المستخدم؛ بعض مجموعات Appwrite تجعله مطلوباً (مثل مجموعة std). */
    public int age = 0;
    /** رابط صورة إن فرضه المخطط (مثل std مع imageUrl مطلوب). */
    public String imageUrl = "";

    public Map<String, Object> toDataMap() {
        Map<String, Object> m = new HashMap<>();
        m.put("firstName", nz(firstName));
        m.put("lastName", nz(lastName));
        m.put("birthDate", nz(birthDate));
        m.put("email", nz(email));
        m.put("phone", nz(phone));
        m.put("avatarFileId", nz(avatarFileId));
        m.put("age", age);
        m.put("imageUrl", nz(imageUrl));
        return m;
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }
}
