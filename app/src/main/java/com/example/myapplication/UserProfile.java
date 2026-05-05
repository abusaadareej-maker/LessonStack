package com.example.myapplication;

import java.util.HashMap;
import java.util.Map;

/**
 * صف يطابق حقول مستند جدول Appwrite {@code user_profiles}.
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

    public Map<String, Object> toDataMap() {
        Map<String, Object> m = new HashMap<>();
        m.put("firstName", nz(firstName));
        m.put("lastName", nz(lastName));
        m.put("birthDate", nz(birthDate));
        m.put("email", nz(email));
        m.put("phone", nz(phone));
        m.put("avatarFileId", nz(avatarFileId));
        return m;
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }
}
