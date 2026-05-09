package com.example.myapplication.data;


import com.example.myapplication.R;
import com.example.myapplication.model.LessonSubject;
import com.example.myapplication.model.SubjectActivityEntry;
import com.example.myapplication.model.UserProfile;
import android.content.Context;
import android.util.Log;

import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonArray;
import com.google.gson.reflect.TypeToken;
import java.lang.reflect.Type;

/**
 * <h2>طبقة الوصول إلى Appwrite (REST)</h2>
 * <p>
 * هذا الكلاس يجمع كل استدعاءات HTTP إلى واجهة Appwrite v1: قواعد البيانات، التخزين، إنشاء الجلسات، والحساب.
 * لا يستخدم SDK رسميًا؛ يعتمد على {@link java.net.HttpURLConnection} مع رؤوس {@code X-Appwrite-Project}
 * و{@code X-Appwrite-Key} للعمليات التي تسمح بمفتاح الخادم، وعلى {@code Cookie} لجلسة المستخدم بعد تسجيل الدخول.
 * </p>
 *
 * <h3>نمط النتائج</h3>
 * <p>
 * معظم العمليات تعيد {@link OperationResult} حيث {@code success} يبيّن النجاح، و{@code data} الحمولة،
 * و{@code message} نص الخطأ أو التوضيح عند الفشل — لتعرضه الواجهة أو تُسجَّل في السجل.
 * </p>
 *
 * <h3>«lessonstack» (الدروس)</h3>
 * <p>
 * مجموعتان: مواضيع ({@code lesson_subjects}) وأحداث لكل موضوع ({@code subject_activities})؛
 * تُنشآن تلقائيًا عند الحاجة عبر {@link #ensureLessonstackCollections()}. استعلامات القائمة تُمرَّر كمعاملات
 * {@code queries[]} بصيغة JSON (مثل {@code Query.equal}) كما تتوقع وثائق Appwrite.
 * </p>
 *
 * <h3>البروفايل</h3>
 * <p>
 * معرف مجموعة البروفايل يُقرأ من الموارد وقد يُحلّ أو يُكتشف تلقائيًا إن اختلف عن المخطط في الخادم.
 * </p>
 */
public class AppWriteLink {
    
    private static final String TAG = "DALAppWriteConnection";
    
    // === إعدادات الاتصال مع Appwrite ===
    private static final String BASE_URL = "https://fra.cloud.appwrite.io/v1";
    private static final String PROJECT_ID = "690c61980006f54d1eb4";
    private static final String API_KEY = "standard_919452627e0ecbd85ec6510c6ee912847798819efcfc961d9a8f1e7813cc53b4d0654ab42afbac80c27da00fe2dd3f31db3541bdcf888e6a68245a636d81706fa92059770b04f960e7a88a34ebb2fb6cd42044019d4b24968c7bc337d160233977d84356fd82bb715ca0eaea701bc36de74c631afcc12823acee82a9eaa7f0ba\n";
    private static final String MAIN_DATABASE_ID = "69107dac00069bc218a9"; //
    private static final String MAIN_STORAGE_BUCKET_ID = "69107dd8000e8b54f205"; //

    /** القيمة من {@code R.string.appwrite_user_profiles_collection_id} (قد لا تطابق $id الحقيقي في Appwrite). */
    private final String userProfilesCollectionIdConfigured;
    /** معرف المجموعة بعد التحقق أو الاكتشاف التلقائي؛ يُخزَّن لمرة واحدة لكل كائن {@link AppWriteLink}. */
    private volatile String userProfilesCollectionIdResolved;
    private final Object profilesCollectionLock = new Object();
    private volatile boolean attemptedAutoCreateProfileCollection = false;

    /** مفتاح في {@code GET /account} → {@code prefs} لحفظ رقم الهاتف المُدخل عند التسجيل (لأن إنشاء الحساب لا يضيف phone في Auth). */
    private static final String ACCOUNT_PREFS_CONTACT_PHONE = "app_contact_phone";

    
    // === متغيرات حالة الجلسة ===
    private String currentUserId = null;
    private String currentUserEmail = null;
    private String sessionId = null;
    /** ملفات تعريف الارتباط لجلسة المستخدم (لـ GET /account وغيرها من واجهات الحساب). */
    private String sessionCookie = "";
    private Context context;
    private Gson gson;

    /** آخر رسالة خطأ من إنشاء/تحديث مستند (للعرض في الواجهة أو Logcat). */
    private volatile String lastDatabaseWriteError = "";

    private static String getApiKey() {
        return API_KEY == null ? "" : API_KEY.trim();
    }
    
    /**
     * منشئ الكلاس الرئيسي
     * @param context تطبيق أندرويد للحصول على الأذونات والموارد
     */
    public AppWriteLink(Context context) {
        Context app = context.getApplicationContext();
        this.context = app;
        this.gson = new Gson();
        String cid = app.getString(R.string.appwrite_user_profiles_collection_id).trim();
        this.userProfilesCollectionIdConfigured = cid.isEmpty() ? "user_profiles" : cid;
        this.userProfilesCollectionIdResolved = null;
    }
    
    /**
     * اختبار الاتصال مع Appwrite
     * @return true إذا كان الاتصال ناجح، false إذا فشل
     */
    public boolean testConnection() {
        try {
            URL url = new URL(BASE_URL + "/health");
            HttpURLConnection connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(5000);
            connection.setReadTimeout(5000);
            
            int responseCode = connection.getResponseCode();
            connection.disconnect();
            
            return responseCode == HttpURLConnection.HTTP_OK || responseCode == 401;
            
        } catch (Exception e) {
            return false;
        }
    }
    
    // === نماذج البيانات الأساسية ===
    
    /**
     * نموذج بيانات المستخدم
     */
    public static class UserData {
        public String userId;
        public String email;
        public String firstName;
        public String lastName;
        public String phone;
        public String profileImageUrl;
        public java.util.Date createdAt;
        public java.util.Date lastLoginAt;
        public boolean isActive;
        
        public UserData() {}
        
        public UserData(String userId, String email, String firstName, String lastName) {
            this.userId = userId;
            this.email = email;
            this.firstName = firstName;
            this.lastName = lastName;
            this.createdAt = new java.util.Date();
            this.isActive = true;
        }
    }
    
    /**
     * نموذج نتيجة العملية
     */
    public static class OperationResult<T> {
        public boolean success;
        public String message;
        public T data;
        public String errorCode;
        
        public OperationResult() {}
        
        public OperationResult(boolean success, String message) {
            this.success = success;
            this.message = message;
        }
        
        public OperationResult(boolean success, String message, T data) {
            this.success = success;
            this.message = message;
            this.data = data;
        }
    }
    
    /**
     * نموذج الملف المرفوع
     */
    public static class FileInfo {
        public String fileId;
        public String fileName;
        public String fileUrl;
        public String mimeType;
        public long fileSize;
        public String uploadedBy;
        public java.util.Date uploadDate;
        public String bucketId;
        
        public FileInfo() {}
    }
    
    // === دوال إدارة المستخدمين ===
    
    /**
     * إنشاء مستخدم افتراضي جديد في النظام
     * @param email البريد الإلكتروني للمستخدم
     * @param password كلمة المرور
     * @param firstName الاسم الأول
     * @param lastName الاسم الأخير
     * @param phone رقم الهاتف (اختياري)
     * @return نتيجة العملية مع بيانات المستخدم
     * 
     * مثال على الاستخدام:
     * UserData user = new UserData();
     * user.email = "test@example.com";
     * user.firstName = "أحمد";
     * user.lastName = "محمد";
     * 
     * OperationResult<UserData> result = dal.createDefaultUser(user.email, "password123", 
     *                                                          user.firstName, user.lastName, "0123456789");
     * 
     * if (result.success) {
     *     Log.d("SUCCESS", "تم إنشاء المستخدم: " + result.data.userId);
     * } else {
     *     Log.e("ERROR", "فشل في إنشاء المستخدم: " + result.message);
     * }
     */
    public OperationResult<UserData> createDefaultUser(String email, String password, 
                                                      String firstName, String lastName, String phone) {
        try {
            // إنشاء معرف فريد للمستخدم
            String userId = UUID.randomUUID().toString();
            
            // إعداد بيانات المستخدم
            Map<String, Object> userData = new HashMap<>();
            userData.put("userId", userId);
            userData.put("email", email);
            userData.put("firstName", firstName);
            userData.put("lastName", lastName);
            userData.put("phone", phone != null ? phone : "");
            userData.put("createdAt", new Date().toString());
            userData.put("isActive", true);
            
            // إنشاء المستخدم في Appwrite
            URL url = new URL(BASE_URL + "/account");
            HttpURLConnection connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("POST");
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setRequestProperty("X-Appwrite-Project", PROJECT_ID);
            connection.setRequestProperty("X-Appwrite-Key", getApiKey());
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(10000);
            connection.setDoOutput(true);
            
            // إرسال بيانات المستخدم
            String jsonBody = String.format(
                "{\"userId\":\"%s\", \"email\":\"%s\", \"password\":\"%s\", \"name\":\"%s %s\"}",
                userId, email, password, firstName, lastName
            );
            
            try (OutputStream os = connection.getOutputStream()) {
                os.write(jsonBody.getBytes());
            }
            
            int responseCode = connection.getResponseCode();
            
            if (responseCode == 201 || responseCode == 200) {
                // إنشاء جدول خاص بالمستخدم
                createUserTable(userId);
                
                // إنشاء مستخدم في قاعدة البيانات المحلية
                UserData user = new UserData(userId, email, firstName, lastName);
                user.phone = phone;
                user.createdAt = new Date();
                
                
                return new OperationResult<>(true, "تم إنشاء المستخدم بنجاح", user);
            } else {
                String errorMessage = readErrorResponse(connection);
                return new OperationResult<>(false, "فشل في إنشاء المستخدم: " + errorMessage);
            }
            
        } catch (Exception e) {
            return new OperationResult<>(false, "خطأ في إنشاء المستخدم: " + e.getMessage());
        }
    }
    
    /**
     * تسجيل الدخول للمستخدم الموجود
     * @param email البريد الإلكتروني
     * @param password كلمة المرور
     * @return نتيجة العملية مع بيانات المستخدم
     * 
     * مثال على الاستخدام:
     * OperationResult<UserData> result = dal.loginUser("user@example.com", "password123");
     * 
     * if (result.success) {
     *     Log.d("SUCCESS", "تم تسجيل الدخول بنجاح");
     *     Log.d("USER", "معرف المستخدم: " + result.data.userId);
     *     Log.d("EMAIL", "البريد الإلكتروني: " + result.data.email);
     * } else {
     *     Log.e("ERROR", "فشل تسجيل الدخول: " + result.message);
     * }
     */
    public OperationResult<UserData> loginUser(String email, String password) {
        try {
            URL url = new URL(BASE_URL + "/account/sessions/email");
            HttpURLConnection connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("POST");
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setRequestProperty("X-Appwrite-Project", PROJECT_ID);
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(10000);
            connection.setDoOutput(true);
            
            JsonObject body = new JsonObject();
            body.addProperty("email", email);
            body.addProperty("password", password);
            byte[] jsonBytes = gson.toJson(body).getBytes(StandardCharsets.UTF_8);
            try (OutputStream os = connection.getOutputStream()) {
                os.write(jsonBytes);
            }
            
            int responseCode = connection.getResponseCode();
            
            if (responseCode == 200 || responseCode == 201) {
                String responseString = readAllStream(connection.getInputStream());
                collectSessionCookies(connection);
                JsonObject root = gson.fromJson(responseString, JsonObject.class);
                String userId = null;
                if (root != null && root.has("userId") && !root.get("userId").isJsonNull()) {
                    userId = root.get("userId").getAsString();
                }
                if (userId == null || userId.isEmpty()) {
                    userId = extractValue(responseString, "userId");
                }
                String sessionDocId = null;
                if (root != null && root.has("$id") && !root.get("$id").isJsonNull()) {
                    sessionDocId = root.get("$id").getAsString();
                }
                
                if (userId != null && !userId.isEmpty()) {
                    this.currentUserId = userId;
                    this.currentUserEmail = email;
                    this.sessionId = sessionDocId != null ? sessionDocId : userId;
                    
                    UserData user = new UserData(userId, email, "", "");
                    return new OperationResult<>(true, "تم تسجيل الدخول بنجاح", user);
                }
                return new OperationResult<>(false, "لم يتم العثور على بيانات المستخدم في الاستجابة");
            }
            String errorMessage = readErrorResponse(connection);
            return new OperationResult<>(false, "فشل تسجيل الدخول: " + errorMessage);
            
        } catch (Exception e) {
            return new OperationResult<>(false, "خطأ في تسجيل الدخول: " + e.getMessage());
        }
    }

    /**
     * تسجيل حساب جديد من التطبيق (يتطلب تفعيل التسجيل في إعدادات Auth في Appwrite).
     */
    public OperationResult<UserData> createAccountWithEmail(String email, String password, String displayName) {
        try {
            URL url = new URL(BASE_URL + "/account");
            HttpURLConnection connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("POST");
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setRequestProperty("X-Appwrite-Project", PROJECT_ID);
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(15000);
            connection.setDoOutput(true);
            JsonObject body = new JsonObject();
            body.addProperty("userId", "unique()");
            body.addProperty("email", email);
            body.addProperty("password", password);
            body.addProperty("name", displayName != null ? displayName : "");
            try (OutputStream os = connection.getOutputStream()) {
                os.write(gson.toJson(body).getBytes(StandardCharsets.UTF_8));
            }
            int code = connection.getResponseCode();
            if (code == 200 || code == 201) {
                return new OperationResult<>(true, "تم إنشاء الحساب", null);
            }
            return new OperationResult<>(false, readErrorResponse(connection));
        } catch (Exception e) {
            return new OperationResult<>(false, e.getMessage());
        }
    }

    private void collectSessionCookies(HttpURLConnection connection) {
        StringBuilder sb = new StringBuilder();
        int i = 0;
        while (true) {
            String fieldKey = connection.getHeaderFieldKey(i);
            String fieldVal = connection.getHeaderField(i);
            if (fieldKey == null && fieldVal == null) {
                break;
            }
            if (fieldKey != null && fieldKey.equalsIgnoreCase("Set-Cookie") && fieldVal != null) {
                if (fieldVal.contains("a_session_")) {
                    String part = fieldVal.split(";", 2)[0].trim();
                    if (sb.length() > 0) {
                        sb.append("; ");
                    }
                    sb.append(part);
                }
            }
            i++;
        }
        this.sessionCookie = sb.toString();
    }

    private static String readAllStream(InputStream is) throws IOException {
        if (is == null) {
            return "";
        }
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            StringBuilder response = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                response.append(line);
            }
            return response.toString();
        }
    }

    public String getSessionCookie() {
        return sessionCookie != null ? sessionCookie : "";
    }

    public void restoreSession(String cookie, String userId, String email) {
        this.sessionCookie = cookie != null ? cookie : "";
        this.currentUserId = userId;
        this.currentUserEmail = email;
        this.sessionId = userId;
    }

    public void clearLocalSession() {
        this.currentUserId = null;
        this.currentUserEmail = null;
        this.sessionId = null;
        this.sessionCookie = "";
    }

    /**
     * التحقق من أن ملف تعريف الارتباط المحفوظ لا يزال يعمل عبر /account.
     */
    public OperationResult<UserData> validateSession() {
        OperationResult<UserData> acc = getCurrentAccount();
        if (acc.success && acc.data != null) {
            return acc;
        }
        return new OperationResult<>(false, acc.message != null ? acc.message : "جلسة غير صالحة");
    }

    /**
     * جلب بيانات الحساب الحالي (بعد تسجيل الدخول).
     */
    public OperationResult<UserData> getCurrentAccount() {
        try {
            if (sessionCookie == null || sessionCookie.isEmpty()) {
                return new OperationResult<>(false, "لا توجد جلسة");
            }
            URL url = new URL(BASE_URL + "/account");
            HttpURLConnection connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("GET");
            connection.setRequestProperty("X-Appwrite-Project", PROJECT_ID);
            connection.setRequestProperty("Cookie", sessionCookie);
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(10000);
            int code = connection.getResponseCode();
            if (code != 200) {
                return new OperationResult<>(false, readErrorResponse(connection));
            }
            String json = readAllStream(connection.getInputStream());
            JsonObject root = gson.fromJson(json, JsonObject.class);
            UserData u = new UserData();
            if (root.has("$id") && !root.get("$id").isJsonNull()) {
                u.userId = root.get("$id").getAsString();
            }
            if (root.has("email") && !root.get("email").isJsonNull()) {
                u.email = root.get("email").getAsString();
            }
            if (root.has("name") && !root.get("name").isJsonNull()) {
                String name = root.get("name").getAsString();
                String[] parts = name.trim().split("\\s+", 2);
                u.firstName = parts.length > 0 ? parts[0] : "";
                u.lastName = parts.length > 1 ? parts[1] : "";
            }
            if (root.has("phone") && !root.get("phone").isJsonNull()) {
                JsonElement phEl = root.get("phone");
                if (phEl.isJsonPrimitive()) {
                    u.phone = phEl.getAsString().trim();
                }
            }
            if (isBlank(u.phone)) {
                u.phone = readAccountPrefsString(root, ACCOUNT_PREFS_CONTACT_PHONE);
            }
            currentUserId = u.userId;
            currentUserEmail = u.email;
            return new OperationResult<>(true, "ok", u);
        } catch (Exception e) {
            return new OperationResult<>(false, e.getMessage());
        }
    }

    private static String readAccountPrefsString(JsonObject accountRoot, String key) {
        if (accountRoot == null || key == null || !accountRoot.has("prefs")
                || !accountRoot.get("prefs").isJsonObject()) {
            return "";
        }
        return safeStringField(accountRoot.getAsJsonObject("prefs"), key);
    }

    /**
     * يدمج رقم الهاتف في تفضيلات الحساب بعد تسجيل الدخول، دون مسح بقية {@code prefs}.
     * يُستدعى بعد التسجيل/الدخول حتى يظهر الرقم في التعديل عبر {@link #getCurrentAccount()}.
     */
    public void mergeContactPhoneIntoAccountPrefs(String phone) {
        if (isBlank(phone) || isBlank(sessionCookie)) {
            return;
        }
        try {
            URL urlGet = new URL(BASE_URL + "/account");
            HttpURLConnection get = (HttpURLConnection) urlGet.openConnection();
            get.setRequestMethod("GET");
            get.setRequestProperty("X-Appwrite-Project", PROJECT_ID);
            get.setRequestProperty("Cookie", sessionCookie);
            get.setConnectTimeout(10000);
            get.setReadTimeout(10000);
            if (get.getResponseCode() != 200) {
                return;
            }
            String json = readAllStream(get.getInputStream());
            JsonObject root = gson.fromJson(json, JsonObject.class);
            JsonObject prefs = new JsonObject();
            if (root != null && root.has("prefs") && root.get("prefs").isJsonObject()) {
                JsonObject existing = root.getAsJsonObject("prefs");
                for (Map.Entry<String, JsonElement> e : existing.entrySet()) {
                    prefs.add(e.getKey(), e.getValue());
                }
            }
            prefs.addProperty(ACCOUNT_PREFS_CONTACT_PHONE, phone.trim());

            URL urlPatch = new URL(BASE_URL + "/account/prefs");
            HttpURLConnection patch = (HttpURLConnection) urlPatch.openConnection();
            patch.setRequestMethod("PATCH");
            patch.setRequestProperty("Content-Type", "application/json");
            patch.setRequestProperty("X-Appwrite-Project", PROJECT_ID);
            patch.setRequestProperty("Cookie", sessionCookie);
            patch.setConnectTimeout(10000);
            patch.setReadTimeout(10000);
            patch.setDoOutput(true);
            JsonObject body = new JsonObject();
            body.add("prefs", prefs);
            byte[] bytes = gson.toJson(body).getBytes(StandardCharsets.UTF_8);
            try (OutputStream os = patch.getOutputStream()) {
                os.write(bytes);
            }
            patch.getResponseCode();
        } catch (Exception ignored) {
        }
    }

    private UserProfile parseUserProfileFromDocumentJson(String json) {
        UserProfile p = new UserProfile();
        if (json == null || json.isEmpty()) {
            return p;
        }
        try {
            JsonObject root = gson.fromJson(json, JsonObject.class);
            if (root == null) {
                return p;
            }
            JsonObject attrs = extractDocumentPayloadObject(root);
            p.firstName = coalesceString(attrs, root, "firstName", "first_name");
            p.lastName = coalesceString(attrs, root, "lastName", "last_name");
            p.birthDate = coalesceString(attrs, root, "birthDate", "birth_date");
            p.email = coalesceString(attrs, root, "email");
            p.phone = coalesceString(attrs, root, "phone", "mobile", "phone_number", "phoneNumber");
            p.avatarFileId = coalesceString(attrs, root, "avatarFileId", "avatar_file_id");
            p.imageUrl = coalesceString(attrs, root, "imageUrl", "image_url");
            p.age = coalesceIntField(attrs, root, "age", 0);
        } catch (Exception ignored) {
        }
        return p;
    }

    /**
     * يستخرج كائن الحقول من رد REST لمستند Appwrite (جذر أو data ككائن أو كنص JSON).
     */
    private static JsonObject extractDocumentPayloadObject(JsonObject root) {
        if (root == null || !root.has("data") || root.get("data").isJsonNull()) {
            return root;
        }
        JsonElement dataEl = root.get("data");
        if (dataEl.isJsonObject()) {
            return dataEl.getAsJsonObject();
        }
        if (dataEl.isJsonPrimitive() && dataEl.getAsJsonPrimitive().isString()) {
            try {
                JsonElement inner = JsonParser.parseString(dataEl.getAsString());
                if (inner != null && inner.isJsonObject()) {
                    return inner.getAsJsonObject();
                }
            } catch (Exception ignored) {
            }
        }
        return root;
    }

    private static String coalesceString(JsonObject attrs, JsonObject root, String... keys) {
        for (String key : keys) {
            String v = safeStringField(attrs, key);
            if (!v.isEmpty()) {
                return v;
            }
        }
        for (String key : keys) {
            String v = safeStringField(root, key);
            if (!v.isEmpty()) {
                return v;
            }
        }
        return "";
    }

    private static String safeStringField(JsonObject o, String key) {
        if (o == null || key == null || !o.has(key) || o.get(key).isJsonNull()) {
            return "";
        }
        JsonElement el = o.get(key);
        if (!el.isJsonPrimitive()) {
            return "";
        }
        return el.getAsString().trim();
    }

    private static int coalesceIntField(JsonObject attrs, JsonObject root, String key, int defaultVal) {
        for (JsonObject o : new JsonObject[]{attrs, root}) {
            if (o == null || !o.has(key) || o.get(key).isJsonNull()) {
                continue;
            }
            JsonElement el = o.get(key);
            try {
                if (el.isJsonPrimitive()) {
                    return el.getAsInt();
                }
            } catch (Exception ignored) {
            }
        }
        return defaultVal;
    }

    /**
     * يملأ حقول {@link UserProfile} الفارغة من {@link #getCurrentAccount()} عند وجود جلسة صالحة.
     * يُستخدم عند غياب مستند البروفايل أو فشل جزء من التحليل.
     */
    public void applyAccountDefaultsToProfileIfMissing(UserProfile p) {
        if (p == null) {
            return;
        }
        try {
            OperationResult<UserData> acc = getCurrentAccount();
            if (!acc.success || acc.data == null) {
                return;
            }
            UserData u = acc.data;
            if (isBlank(p.firstName) && !isBlank(u.firstName)) {
                p.firstName = u.firstName.trim();
            }
            if (isBlank(p.lastName) && !isBlank(u.lastName)) {
                p.lastName = u.lastName.trim();
            }
            if (isBlank(p.email) && !isBlank(u.email)) {
                p.email = u.email.trim();
            }
            if (isBlank(p.phone) && !isBlank(u.phone)) {
                p.phone = u.phone.trim();
            }
        } catch (Exception ignored) {
        }
    }

    private static boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }

    private void invalidateProfilesCollectionCache() {
        synchronized (profilesCollectionLock) {
            userProfilesCollectionIdResolved = null;
        }
        attemptedAutoCreateProfileCollection = false;
    }

    /**
     * معرف مجموعة البروفايل في REST: من الموارد، أو GET metadata، أو جرد المجموعات واختيار مناسب.
     */
    private String profilesCollectionId() {
        synchronized (profilesCollectionLock) {
            if (userProfilesCollectionIdResolved != null) {
                return userProfilesCollectionIdResolved;
            }
            String cfg = userProfilesCollectionIdConfigured;
            if (collectionMetadataExists(cfg)) {
                userProfilesCollectionIdResolved = cfg;
                return cfg;
            }
            String discovered = listCollectionsAndPickProfileTable();
            if (discovered != null && collectionMetadataExists(discovered)) {
                userProfilesCollectionIdResolved = discovered;
                Log.i(TAG, "تم اختيار مجموعة البروفايل تلقائياً: $id=" + discovered
                        + " (القيمة في appwrite_ids.xml كانت: \"" + cfg + "\")");
                return discovered;
            }
            if (discovered == null) {
                Log.w(TAG, "لم يُعثر على مجموعة بروفايل تلقائياً؛ عيّن appwrite_user_profiles_collection_id أو سمّ مجموعة بـ user_profiles أو باسم يحتوي profile.");
            } else {
                Log.w(TAG, "المجموعة المقترحة غير صالحة على الخادم: " + discovered);
            }
            if (!collectionMetadataExists(cfg) && !attemptedAutoCreateProfileCollection) {
                attemptedAutoCreateProfileCollection = true;
                if (tryCreateUserProfilesCollection(cfg)) {
                    userProfilesCollectionIdResolved = cfg;
                    Log.i(TAG, "تم إنشاء مجموعة البروفايل على Appwrite: " + cfg);
                    return cfg;
                }
                Log.w(TAG, "لم يُنشأ جدول البروفايل تلقائياً (تحقق من صلاحيات مفتاح API: databases.write). أنشئ المجموعة يدوياً أو عدّل appwrite_ids.xml.");
            }
            // لا نخزّن cfg إن لم يثبت وجودها — سيُعاد الجرد في الطلب التالي.
            return cfg;
        }
    }

    /**
     * ينشئ مجموعة + حقول بروفايل اختيارية عبر REST إن لم تكن موجودة.
     * يحتاج مفتاح API بصلاحيات إنشاء مجموعات وسمات في قاعدة البيانات.
     */
    private boolean tryCreateUserProfilesCollection(String collectionId) {
        if (collectionId == null || collectionId.isEmpty()) {
            return false;
        }
        if (collectionMetadataExists(collectionId)) {
            return true;
        }
        HttpURLConnection conn = null;
        try {
            URL url = new URL(BASE_URL + "/databases/" + MAIN_DATABASE_ID + "/collections");
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setRequestProperty("X-Appwrite-Project", PROJECT_ID);
            conn.setRequestProperty("X-Appwrite-Key", getApiKey());
            conn.setConnectTimeout(20000);
            conn.setReadTimeout(20000);
            conn.setDoOutput(true);
            JsonObject body = new JsonObject();
            body.addProperty("collectionId", collectionId);
            body.addProperty("name", "Profiles");
            body.addProperty("documentSecurity", false);
            body.addProperty("enabled", true);
            JsonArray perms = new JsonArray();
            perms.add("read(\"any\")");
            perms.add("create(\"any\")");
            perms.add("update(\"any\")");
            perms.add("delete(\"any\")");
            body.add("permissions", perms);
            byte[] bytes = gson.toJson(body).getBytes(StandardCharsets.UTF_8);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(bytes);
            }
            int code = conn.getResponseCode();
            if (code != 200 && code != 201) {
                if (code == 409) {
                    return collectionMetadataExists(collectionId);
                }
                Log.e(TAG, "إنشاء مجموعة البروفايل HTTP " + code + ": " + readErrorResponse(conn));
                return collectionMetadataExists(collectionId);
            }
        } catch (Exception e) {
            Log.e(TAG, "tryCreateUserProfilesCollection POST", e);
            return collectionMetadataExists(collectionId);
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
        String[] attrs = {
                "firstName:string:false:n",
                "lastName:string:false:n",
                "birthDate:string:false:n",
                "email:string:false:n",
                "phone:string:false:n",
                "avatarFileId:string:false:n",
                "imageUrl:url:false:n",
                "age:integer:false:n"
        };
        for (String a : attrs) {
            createAttribute(collectionId, a, collectionId);
        }
        try {
            Thread.sleep(3500);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        }
        boolean ok = collectionMetadataExists(collectionId);
        if (!ok) {
            Log.w(TAG, "المجموعة أُنشئت لكن التحقق لاحقاً فشل؛ قد تكون السمات ما زالت تُبنى في Appwrite.");
        }
        return ok;
    }

    private static boolean collectionMetadataExists(String collectionId) {
        if (collectionId == null || collectionId.isEmpty()) {
            return false;
        }
        HttpURLConnection c = null;
        try {
            URL url = new URL(BASE_URL + "/databases/" + MAIN_DATABASE_ID + "/collections/" + collectionId);
            c = (HttpURLConnection) url.openConnection();
            c.setRequestMethod("GET");
            c.setRequestProperty("X-Appwrite-Project", PROJECT_ID);
            c.setRequestProperty("X-Appwrite-Key", getApiKey());
            c.setConnectTimeout(8000);
            c.setReadTimeout(8000);
            return c.getResponseCode() == 200;
        } catch (Exception e) {
            return false;
        } finally {
            if (c != null) {
                c.disconnect();
            }
        }
    }

    private String listCollectionsAndPickProfileTable() {
        HttpURLConnection c = null;
        try {
            URL url = new URL(BASE_URL + "/databases/" + MAIN_DATABASE_ID + "/collections");
            c = (HttpURLConnection) url.openConnection();
            c.setRequestMethod("GET");
            c.setRequestProperty("X-Appwrite-Project", PROJECT_ID);
            c.setRequestProperty("X-Appwrite-Key", getApiKey());
            c.setConnectTimeout(15000);
            c.setReadTimeout(15000);
            int code = c.getResponseCode();
            if (code != 200) {
                Log.e(TAG, "listCollections HTTP " + code + ": " + readErrorResponse(c));
                return null;
            }
            String json = readAllStream(c.getInputStream());
            JsonObject root = gson.fromJson(json, JsonObject.class);
            if (root == null || !root.has("collections") || !root.get("collections").isJsonArray()) {
                return null;
            }
            JsonArray arr = root.getAsJsonArray("collections");
            StringBuilder logCols = new StringBuilder();
            List<String> ids = new ArrayList<>();
            List<String> names = new ArrayList<>();
            for (JsonElement el : arr) {
                if (!el.isJsonObject()) {
                    continue;
                }
                JsonObject o = el.getAsJsonObject();
                String id = jsonStringField(o, "$id");
                String name = jsonStringField(o, "name");
                ids.add(id);
                names.add(name);
                logCols.append("\n  $id=").append(id).append("  name=").append(name);
            }
            Log.i(TAG, "مجموعات قاعدة البيانات " + MAIN_DATABASE_ID + ":" + logCols);

            String cfg = userProfilesCollectionIdConfigured;
            for (int i = 0; i < ids.size(); i++) {
                if (cfg.equals(ids.get(i))) {
                    return ids.get(i);
                }
            }
            for (int i = 0; i < names.size(); i++) {
                if ("user_profiles".equalsIgnoreCase(names.get(i).trim())) {
                    return ids.get(i);
                }
            }
            for (int i = 0; i < names.size(); i++) {
                String n = names.get(i).toLowerCase(Locale.US);
                if (n.contains("profile") || n.contains("بروف")) {
                    return ids.get(i);
                }
            }
            Log.w(TAG, "لم تُطابق أي مجموعة قواعد البروفايل؛ عيّن appwrite_user_profiles_collection_id يدوياً ($id الصحيح من Appwrite).");
        } catch (Exception e) {
            Log.e(TAG, "listCollectionsAndPickProfileTable", e);
        } finally {
            if (c != null) {
                c.disconnect();
            }
        }
        return null;
    }

    private static String jsonStringField(JsonObject o, String key) {
        if (o == null || !o.has(key) || o.get(key).isJsonNull()) {
            return "";
        }
        JsonElement el = o.get(key);
        if (!el.isJsonPrimitive()) {
            return "";
        }
        return el.getAsString().trim();
    }

    /**
     * جلب مستند البروفايل حيث معرف المستند = معرف المستخدم.
     */
    public OperationResult<UserProfile> fetchUserProfile(String userId) {
        return fetchUserProfile(userId, true);
    }

    private OperationResult<UserProfile> fetchUserProfile(String userId, boolean mayRetryAfterCollectionFix) {
        try {
            if (userId == null || userId.isEmpty()) {
                return new OperationResult<>(false, "معرف المستخدم فارغ");
            }
            String col = profilesCollectionId();
            URL url = new URL(BASE_URL + "/databases/" + MAIN_DATABASE_ID + "/collections/"
                    + col + "/documents/" + userId);
            HttpURLConnection connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("GET");
            connection.setRequestProperty("X-Appwrite-Project", PROJECT_ID);
            connection.setRequestProperty("X-Appwrite-Key", getApiKey());
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(10000);
            int code = connection.getResponseCode();
            if (code == 404) {
                String err = readErrorResponse(connection);
                if (mayRetryAfterCollectionFix && err != null && err.contains("collection_not_found")) {
                    invalidateProfilesCollectionCache();
                    return fetchUserProfile(userId, false);
                }
                return new OperationResult<>(true, "__missing__", new UserProfile());
            }
            if (code != 200) {
                return new OperationResult<>(false, readErrorResponse(connection));
            }
            String json = readAllStream(connection.getInputStream());
            UserProfile p = parseUserProfileFromDocumentJson(json);
            return new OperationResult<>(true, "ok", p);
        } catch (Exception e) {
            return new OperationResult<>(false, e.getMessage());
        }
    }

    private boolean patchDocument(String collectionId, String documentId, Map<String, Object> data) {
        return patchDocument(collectionId, documentId, data, true);
    }

    /**
     * @param logFailures إن كان false لا يُسجَّل Log.e عند فشل HTTP (مثلاً حقل اختياري غير موجود في المخطط).
     */
    private boolean patchDocument(String collectionId, String documentId, Map<String, Object> data, boolean logFailures) {
        try {
            URL url = new URL(BASE_URL + "/databases/" + MAIN_DATABASE_ID + "/collections/"
                    + collectionId + "/documents/" + documentId);
            HttpURLConnection connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("PATCH");
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setRequestProperty("X-Appwrite-Project", PROJECT_ID);
            connection.setRequestProperty("X-Appwrite-Key", getApiKey());
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(10000);
            connection.setDoOutput(true);
            Map<String, Object> body = new HashMap<>();
            body.put("data", data);
            byte[] bytes = gson.toJson(body).getBytes(StandardCharsets.UTF_8);
            try (OutputStream os = connection.getOutputStream()) {
                os.write(bytes);
            }
            int code = connection.getResponseCode();
            if (code >= 200 && code < 300) {
                // يجب استهلاك جسم الاستجابة وإلا قد يفسد طلب HTTP التالي على نفس الاتصال (مثلاً PATCH التفاصيل بعد الاسم).
                discardSuccessResponseBody(connection);
                return true;
            }
            lastDatabaseWriteError = readErrorResponse(connection);
            if (logFailures) {
                Log.e(TAG, "patchDocument HTTP " + code + " collection=" + collectionId + " doc=" + documentId + " → " + lastDatabaseWriteError);
            }
            return false;
        } catch (Exception e) {
            lastDatabaseWriteError = e.getMessage() != null ? e.getMessage() : e.toString();
            if (logFailures) {
                Log.e(TAG, "patchDocument exception", e);
            }
            return false;
        }
    }

    private static void discardSuccessResponseBody(HttpURLConnection connection) {
        try {
            InputStream in = connection.getInputStream();
            if (in != null) {
                readAllStream(in);
            }
        } catch (Exception ignored) {
        }
    }

    /**
     * إنشاء أو تحديث مستند البروفايل (معرف المستند = userId).
     */
    public OperationResult<UserProfile> upsertUserProfile(String userId, UserProfile profile) {
        if (userId == null || userId.isEmpty()) {
            return new OperationResult<>(false, "معرف المستخدم فارغ");
        }
        lastDatabaseWriteError = "";
        Map<String, Object> map = profile.toDataMap();
        // معرف المستخدم هو documentId في المسار؛ حقل userId داخل data يسبب خطأ إن لم يُعرَّف في المخطط.
        OperationResult<UserProfile> existing = fetchUserProfile(userId);
        if (!existing.success) {
            return existing;
        }
        if ("__missing__".equals(existing.message)) {
            String col = profilesCollectionId();
            boolean ok = saveDocument(col, col, userId, map);
            if (!ok && lastDatabaseWriteError != null && lastDatabaseWriteError.contains("collection_not_found")) {
                invalidateProfilesCollectionCache();
                col = profilesCollectionId();
                ok = saveDocument(col, col, userId, map);
            }
            if (!ok) {
                String detail = shortErrorForUi(lastDatabaseWriteError);
                String hint = "";
                if (lastDatabaseWriteError != null && lastDatabaseWriteError.contains("collection_not_found")) {
                    hint = " راجع Logcat لقائمة المجموعات أو عيّن appwrite_user_profiles_collection_id في appwrite_ids.xml.";
                }
                return new OperationResult<>(false,
                        "فشل إنشاء البروفايل." + detail + hint
                                + " الحقول المتوقعة: firstName, lastName, birthDate, email, phone, avatarFileId.");
            }
            return new OperationResult<>(true, "تم الحفظ", profile);
        }
        String colUp = profilesCollectionId();
        boolean updated = patchDocument(colUp, userId, map);
        if (!updated && lastDatabaseWriteError != null && lastDatabaseWriteError.contains("collection_not_found")) {
            invalidateProfilesCollectionCache();
            colUp = profilesCollectionId();
            updated = patchDocument(colUp, userId, map);
        }
        if (!updated) {
            String detail = shortErrorForUi(lastDatabaseWriteError);
            return new OperationResult<>(false, "فشل تحديث البروفايل." + detail);
        }
        return new OperationResult<>(true, "تم التحديث", profile);
    }

    private static String shortErrorForUi(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return "";
        }
        String t = raw.trim().replace('\n', ' ');
        if (t.length() > 220) {
            t = t.substring(0, 220) + "…";
        }
        return " (" + t + ")";
    }

    /**
     * رابط REST لتحميل ملف من التخزين (مناسب لحقل imageUrl عند ربطه بصورة الملف الشخصي).
     */
    public String storageFileDownloadUrl(String fileId) {
        if (fileId == null || fileId.isEmpty()) {
            return "";
        }
        return BASE_URL + "/storage/buckets/" + MAIN_STORAGE_BUCKET_ID + "/files/" + fileId
                + "/download?project=" + PROJECT_ID;
    }

    /**
     * تنزيل ملف من التخزين (لعرض الصورة الشخصية مع مفتاح الخادم).
     */
    public OperationResult<byte[]> downloadStorageFile(String fileId) {
        try {
            if (fileId == null || fileId.isEmpty()) {
                return new OperationResult<>(false, "معرف الملف فارغ");
            }
            String bid = MAIN_STORAGE_BUCKET_ID;
            URL url = new URL(BASE_URL + "/storage/buckets/" + bid + "/files/" + fileId + "/download");
            HttpURLConnection c = (HttpURLConnection) url.openConnection();
            c.setRequestMethod("GET");
            c.setRequestProperty("X-Appwrite-Project", PROJECT_ID);
            c.setRequestProperty("X-Appwrite-Key", getApiKey());
            c.setConnectTimeout(20000);
            c.setReadTimeout(20000);
            int code = c.getResponseCode();
            if (code != 200) {
                return new OperationResult<>(false, readErrorResponse(c));
            }
            try (InputStream in = c.getInputStream(); ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) != -1) {
                    bos.write(buf, 0, n);
                }
                return new OperationResult<>(true, "ok", bos.toByteArray());
            }
        } catch (Exception e) {
            return new OperationResult<>(false, e.getMessage());
        }
    }
    
    /**
     * فحص حالة تسجيل الدخول للمستخدم الحالي
     * @return true إذا كان المستخدم مسجل الدخول، false إذا لم يكن كذلك
     * 
     * مثال على الاستخدام:
     * if (dal.isUserLoggedIn()) {
     *     Log.d("STATUS", "المستخدم مسجل الدخول");
     *     Log.d("USER_ID", "معرف المستخدم: " + dal.getCurrentUserId());
     *     Log.d("EMAIL", "البريد الإلكتروني: " + dal.getCurrentUserEmail());
     * } else {
     *     Log.d("STATUS", "المستخدم غير مسجل الدخول");
     * }
     */
    public boolean isUserLoggedIn() {
        boolean isLoggedIn = currentUserId != null && !currentUserId.isEmpty();
        
        if (isLoggedIn) {
        } else {
        }
        
        return isLoggedIn;
    }
    
    /**
     * تسجيل خروج المستخدم الحالي
     * @return نتيجة العملية
     * 
     * مثال على الاستخدام:
     * OperationResult<Void> result = dal.logoutUser();
     * 
     * if (result.success) {
     *     Log.d("SUCCESS", "تم تسجيل الخروج بنجاح");
     *     // يمكن الآن توجيه المستخدم لصفحة تسجيل الدخول
     * } else {
     *     Log.e("ERROR", "فشل تسجيل الخروج: " + result.message);
     * }
     */
    public OperationResult<Void> logoutUser() {
        try {
            URL url = new URL(BASE_URL + "/account/sessions/current");
            HttpURLConnection connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("DELETE");
            connection.setRequestProperty("X-Appwrite-Project", PROJECT_ID);
            if (sessionCookie != null && !sessionCookie.isEmpty()) {
                connection.setRequestProperty("Cookie", sessionCookie);
            } else {
                connection.setRequestProperty("X-Appwrite-Key", getApiKey());
            }
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(10000);
            
            int responseCode = connection.getResponseCode();
            clearLocalSession();
            
            if (responseCode == 200 || responseCode == 204) {
                return new OperationResult<>(true, "تم تسجيل الخروج بنجاح");
            }
            return new OperationResult<>(true, "تم مسح الجلسة محلياً");
            
        } catch (Exception e) {
            clearLocalSession();
            return new OperationResult<>(false, "خطأ في تسجيل الخروج: " + e.getMessage());
        }
    }
    
    /**
     * حذف المستخدم الحالي من النظام
     * @param userId معرف المستخدم المراد حذفه
     * @return نتيجة العملية
     * 
     * تحذير: هذه العملية نهائية ولا يمكن التراجع عنها
     * 
     * مثال على الاستخدام:
     * OperationResult<Void> result = dal.deleteUser("user-uuid-here");
     * 
     * if (result.success) {
     *     Log.d("SUCCESS", "تم حذف المستخدم بنجاح");
     * } else {
     *     Log.e("ERROR", "فشل حذف المستخدم: " + result.message);
     * }
     */
    public OperationResult<Void> deleteUser(String userId) {
        try {
            // حذف المستخدم من Appwrite
            URL url = new URL(BASE_URL + "/account");
            HttpURLConnection connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("DELETE");
            connection.setRequestProperty("X-Appwrite-Project", PROJECT_ID);
            connection.setRequestProperty("X-Appwrite-Key", getApiKey());
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(10000);
            
            int responseCode = connection.getResponseCode();
            
            // حذف جدول المستخدم
            deleteUserTable(userId);
            
            // مسح بيانات الجلسة إذا كان المستخدم الحالي
            if (currentUserId != null && currentUserId.equals(userId)) {
                this.currentUserId = null;
                this.currentUserEmail = null;
                this.sessionId = null;
            }
            
            if (responseCode == 200 || responseCode == 204) {
                return new OperationResult<>(true, "تم حذف المستخدم بنجاح");
            } else {
                String errorMessage = readErrorResponse(connection);
                return new OperationResult<>(false, "فشل حذف المستخدم: " + errorMessage);
            }
            
        } catch (Exception e) {
            return new OperationResult<>(false, "خطأ في حذف المستخدم: " + e.getMessage());
        }
    }
    
    /**
     * إنشاء مستخدم جديد مع جدول مخصص له
     * @param userModel نموذج المستخدم (يجب أن يحتوي على userId، email، وبيانات إضافية)
     * @param password كلمة المرور
     * @param tableName اسم الجدول الخاص بالمستخدم
     * @return نتيجة العملية مع بيانات المستخدم المحدثة
     * 
     * مثال على الاستخدام:
     * UserData user = new UserData();
     * user.email = "newuser@example.com";
     * user.firstName = "سارة";
     * user.lastName = "أحمد";
     * user.userId = "custom-user-id";
     * 
     * OperationResult<UserData> result = dal.registerNewUser(user, "securepassword", "user_posts");
     * 
     * if (result.success) {
     *     Log.d("SUCCESS", "تم تسجيل المستخدم الجديد");
     *     Log.d("TABLE", "تم إنشاء جدول: " + "user_posts");
     * }
     */
    public OperationResult<UserData> registerNewUser(UserData userModel, String password, String tableName) {
        try {
            if (userModel.userId == null || userModel.userId.isEmpty()) {
                userModel.userId = UUID.randomUUID().toString();
            }
            
            // إنشاء المستخدم في Appwrite
            OperationResult<UserData> userResult = createDefaultUser(
                userModel.email, password, userModel.firstName, userModel.lastName, userModel.phone
            );
            
            if (!userResult.success) {
                return userResult;
            }
            
            // إنشاء جدول مخصص للمستخدم
            boolean tableCreated = createUserTable(userModel.userId, tableName);
            
            if (tableCreated) {
                userModel.createdAt = new Date();
                userModel.isActive = true;
                
                return new OperationResult<>(true, "تم تسجيل المستخدم الجديد بنجاح", userModel);
            } else {
                return new OperationResult<>(false, "تم إنشاء المستخدم لكن فشل في إنشاء الجدول المخصص");
            }
            
        } catch (Exception e) {
            return new OperationResult<>(false, "خطأ في تسجيل المستخدم الجديد: " + e.getMessage());
        }
    }
    
    // === دوال مساعدة للمستخدمين ===
    
    /**
     * الحصول على معرف المستخدم الحالي
     * @return معرف المستخدم أو null إذا لم يكن مسجل الدخول
     */
    public String getCurrentUserId() {
        return currentUserId;
    }
    
    /**
     * الحصول على البريد الإلكتروني للمستخدم الحالي
     * @return البريد الإلكتروني أو null إذا لم يكن مسجل الدخول
     */
    public String getCurrentUserEmail() {
        return currentUserEmail;
    }
    
    /**
     * إنشاء جدول خاص بالمستخدم
     * @param userId معرف المستخدم
     * @return true إذا تم الإنشاء بنجاح، false إذا فشل
     */
    private boolean createUserTable(String userId) {
        return createUserTable(userId, "user_" + userId.replaceAll("-", "_") + "_data");
    }
    
    /**
     * إنشاء جدول مخصص للمستخدم
     * @param userId معرف المستخدم
     * @param tableName اسم الجدول
     * @return true إذا تم الإنشاء بنجاح، false إذا فشل
     */
    private boolean createUserTable(String userId, String tableName) {
        try {
            URL url = new URL(BASE_URL + "/databases/" + MAIN_DATABASE_ID + "/collections");
            HttpURLConnection connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("POST");
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setRequestProperty("X-Appwrite-Project", PROJECT_ID);
            connection.setRequestProperty("X-Appwrite-Key", getApiKey());
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(10000);
            connection.setDoOutput(true);
            
            // إعداد بيانات الجدول (Collection) بشكل صحيح لـ Appwrite
            Map<String, Object> collectionData = new HashMap<>();
            collectionData.put("collectionId", UUID.randomUUID().toString());
            collectionData.put("name", "جدول بيانات " + userId);
            collectionData.put("createdFrom", "DALAppWriteConnection");
            collectionData.put("userId", userId);
            
            String jsonBody = gson.toJson(collectionData);
            
            try (OutputStream os = connection.getOutputStream()) {
                os.write(jsonBody.getBytes());
            }
            
            int responseCode = connection.getResponseCode();
            connection.disconnect();
            
            if (responseCode == 201 || responseCode == 200) {
                
                // تعطيل permissions مؤقتاً - TODO: إصلاح API endpoints
                /*
                // إضافة Document permissions للجدول الجديد
                addDocumentPermissions(userId, tableName);
                */
                
                // تعطيل schema attributes مؤقتاً - TODO: إصلاح API endpoints
                /*
                // تفعيل إنشاء schema attributes إذا تم توفيرها
                if (tableName.toLowerCase().contains("clothes")) {
                    createDefaultClothesSchema(userId, tableName);
                }
                */
                
                return true;
            } else {
                // قراءة رسالة الخطأ
                String errorResponse = readErrorResponse(connection);
                return false;
            }
            
        } catch (Exception e) {
            return false;
        }
    }
    
    /**
     * حذف جدول المستخدم
     * @param userId معرف المستخدم
     */
    private void deleteUserTable(String userId) {
        try {
            String tableName = "user_" + userId.replaceAll("-", "_") + "_data";
            
            URL url = new URL(BASE_URL + "/databases/" + MAIN_DATABASE_ID + "/collections/" + tableName);
            HttpURLConnection connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("DELETE");
            connection.setRequestProperty("X-Appwrite-Project", PROJECT_ID);
            connection.setRequestProperty("X-Appwrite-Key", getApiKey());
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(10000);
            
            int responseCode = connection.getResponseCode();
            connection.disconnect();
            
            if (responseCode == 200 || responseCode == 204) {
            }
            
        } catch (Exception e) {
        }
    }
    
    /**
     * قراءة الرسالة الخطأ من استجابة Appwrite
     * @param connection اتصال HTTP
     * @return رسالة الخطأ أو "فشل غير محدد"
     */
    private String readErrorResponse(HttpURLConnection connection) {
        try {
            InputStream es = connection.getErrorStream();
            if (es == null) {
                return "HTTP " + connection.getResponseCode();
            }
            BufferedReader reader = new BufferedReader(new InputStreamReader(es, StandardCharsets.UTF_8));
            StringBuilder errorMessage = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                errorMessage.append(line);
            }
            reader.close();
            return errorMessage.toString();
        } catch (Exception e) {
            return "فشل غير محدد";
        }
    }
    
    /**
     * استخراج قيمة من سلسلة الاستجابة JSON
     * @param responseString سلسلة الاستجابة
     * @param key المفتاح المراد استخراج قيمته
     * @return قيمة المفتاح أو null إذا لم يكن موجوداً
     */
    private String extractValue(String responseString, String key) {
        try {
            // تحليل السلسلة الأولية
            String[] parts = responseString.split("\"");
            for (int i = 0; i < parts.length; i++) {
                if (parts[i].equals(key)) {
                    return parts[i + 2]; // القيمة هي بعد المفتاح والعلامة "
                }
            }
        } catch (Exception e) {
        }
        return null;
    }
    
    // === دوال إدارة قواعد البيانات العامة ===
    
    /**
     * حفظ كائن أو مجموعة كائنات في قاعدة البيانات
     * إذا كان الجدول غير موجود، سيتم إنشاؤه تلقائياً
     * إذا كان موجوداً، سيتم إضافة البيانات إليه
     * 
     * @param data البيانات المراد حفظها (كائن واحد أو ArrayList)
     * @param tableName اسم الجدول
     * @param collectionId معرف المجموعة (اختياري)
     * @return نتيجة العملية مع قائمة الكائنات المحفوظة
     * 
     * مثال على الاستخدام:
     * // حفظ كائن واحد
     * Product product = new Product();
     * product.name = "هاتف ذكي";
     * product.price = 999.99;
     * 
     * OperationResult<ArrayList<Product>> result = dal.saveData(product, "products");
     * 
     * if (result.success) {
     *     Log.d("SUCCESS", "تم حفظ " + result.data.size() + " منتج");
     * } else {
     *     Log.e("ERROR", "فشل حفظ البيانات: " + result.message);
     * }
     * 
     * // حفظ مجموعة كائنات
     * ArrayList<Product> products = new ArrayList<>();
     * products.add(product1);
     * products.add(product2);
     * 
     * OperationResult<ArrayList<Product>> bulkResult = dal.saveData(products, "products");
     * 
     * if (bulkResult.success) {
     *     Log.d("BULK", "تم حفظ " + bulkResult.data.size() + " منتج");
     * }
     */
    public <T> OperationResult<ArrayList<T>> saveData(T data, String tableName, String collectionId) {
        try {
            // التحقق من صحة البيانات
            if (data == null) {
                return new OperationResult<>(false, "البيانات المراد حفظها لا يمكن أن تكون فارغة");
            }
            
            // معالجة الكائن الواحد
            ArrayList<T> dataList;
            if (!(data instanceof Collection)) {
                dataList = new ArrayList<>();
                dataList.add(data);
            } else {
                @SuppressWarnings("unchecked")
                ArrayList<T> castedList = (ArrayList<T>) data;
                dataList = castedList;
            }
            
            if (dataList.isEmpty()) {
                return new OperationResult<>(false, "قائمة البيانات فارغة");
            }
            
            // إنشاء الجدول إذا لم يكن موجوداً
            // إذا كان الجدول موجوداً مسبقاً، سيتم استخدامه مباشرة
            String expectedCollectionName = collectionId != null ? collectionId : tableName;
            
            // الحصول على الـ collection ID الفعلي
            String actualCollectionId = getActualCollectionId(tableName, collectionId);
            if (actualCollectionId == null) {
                actualCollectionId = expectedCollectionName;
            }
            
            
            // فقط إذا لم يكن موجوداً، سنحاول إنشاؤه
            if (!tableExists(tableName, collectionId)) {
                
                // استنتاج schema تلقائياً من الكائن الأول
                String schema = null;
                if (!dataList.isEmpty()) {
                    schema = inferSchemaFromObject(dataList.get(0));
                }
                
                boolean tableCreated = ensureTableExists(tableName, collectionId, schema); // مع schema
                if (!tableCreated) {
                    return new OperationResult<>(false, "فشل في إنشاء الجدول: " + tableName);
                }
                
                // تحديث الـ collection ID بعد الإنشاء
                actualCollectionId = getActualCollectionId(tableName, collectionId);
                if (actualCollectionId == null) {
                    actualCollectionId = expectedCollectionName;
                }
            } else {
                
                // التحقق من وجود attributes - إذا كانت فارغة، أضف schema تلقائياً
                String schema = null;
                if (!dataList.isEmpty()) {
                    schema = inferSchemaFromObject(dataList.get(0));
                    createTableAttributes(actualCollectionId, schema, tableName);
                }
            }
            
            
            ArrayList<T> savedItems = new ArrayList<>();
            int successCount = 0;
            
            // حفظ كل عنصر
            for (T item : dataList) {
                try {
                    // إنشاء مستند جديد أو تحديث موجود
                    String documentId = getObjectId(item);
                    if (documentId == null || documentId.isEmpty()) {
                        documentId = UUID.randomUUID().toString();
                    }
                    
                    Map<String, Object> documentData = convertObjectToMap(item);
                    
                    // تنظيف البيانات من الحقول غير المرغوب فيها
                    documentData.remove("documentId");
                    documentData.remove("createdAt");
                    documentData.remove("createdBy");
                    documentData.remove("class"); // إزالة أي حقول من Java
                    documentData.remove("$"); // إزالة أي حقول خاصة
                    documentData.remove("metadata"); // إزالة metadata - يسبب مشاكل
                    
                    // تحويل "id" إلى اسم فريد حسب نوع الكائن
                    if (documentData.containsKey("id")) {
                        String className = item.getClass().getSimpleName().toLowerCase();
                        String newIdKey = className + "Id";
                        documentData.put(newIdKey, documentData.get("id"));
                        documentData.remove("id");
                    }
                    
                    // ملاحظة: لا نضيف metadata لأن Appwrite يتطلب تعريف الحقول مسبقاً
                    // يجب إضافة الحقول من لوحة التحكم Appwrite Console
                    
                    boolean saved = saveDocument(tableName, actualCollectionId, documentId, documentData);
                    if (saved) {
                        savedItems.add(item);
                        successCount++;
                    }
                } catch (Exception e) {
                }
            }
            
            if (successCount > 0) {
                String message = "تم حفظ " + successCount + " عنصر بنجاح من أصل " + dataList.size();
                return new OperationResult<>(true, message, savedItems);
            } else {
                return new OperationResult<>(false, "فشل في حفظ جميع العناصر");
            }
            
        } catch (Exception e) {
            return new OperationResult<>(false, "خطأ في حفظ البيانات: " + e.getMessage());
        }
    }
    
    /**
     * جلب البيانات من جدول محدد
     * @param tableName اسم الجدول
     * @param collectionId معرف المجموعة (اختياري)
     * @param classType نوع الكلاس المطلوب تحويل البيانات إليه
     * @return نتيجة العملية مع قائمة البيانات
     * 
     * مثال على الاستخدام:
     * // جلب المنتجات
     * OperationResult<ArrayList<Product>> result = dal.getData("products", null, Product.class);
     * 
     * if (result.success) {
     *     ArrayList<Product> products = result.data;
     *     Log.d("PRODUCTS", "تم جلب " + products.size() + " منتج");
     *     
     *     for (Product product : products) {
     *         Log.d("PRODUCT", "الاسم: " + product.name + ", السعر: " + product.price);
     *     }
     * } else {
     *     Log.e("ERROR", "فشل جلب البيانات: " + result.message);
     * }
     */
    public <T> OperationResult<ArrayList<T>> getData(String tableName, String collectionId, Class<T> classType) {
        try {
            // التحقق من وجود الجدول
            if (!tableExists(tableName, collectionId)) {
                return new OperationResult<>(false, "الجدول غير موجود: " + tableName);
            }
            
            URL url = new URL(BASE_URL + "/databases/" + MAIN_DATABASE_ID + "/collections/" + 
                            (collectionId != null ? collectionId : tableName) + "/documents");
            HttpURLConnection connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("GET");
            connection.setRequestProperty("X-Appwrite-Project", PROJECT_ID);
            connection.setRequestProperty("X-Appwrite-Key", getApiKey());
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(10000);
            
            int responseCode = connection.getResponseCode();
            
            if (responseCode == 200) {
                BufferedReader reader = new BufferedReader(new InputStreamReader(connection.getInputStream()));
                StringBuilder response = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) {
                    response.append(line);
                }
                reader.close();
                
                // تحليل الاستجابة وتحويلها لكائنات Java
                ArrayList<T> items = parseDocumentResponse(response.toString(), classType);
                
                return new OperationResult<>(true, "تم جلب البيانات بنجاح", items);
                
            } else {
                String errorMessage = readErrorResponse(connection);
                return new OperationResult<>(false, "فشل جلب البيانات: " + errorMessage);
            }
            
        } catch (Exception e) {
            return new OperationResult<>(false, "خطأ في جلب البيانات: " + e.getMessage());
        }
    }
    
    /**
     * تحديث كائن موجود في قاعدة البيانات
     * @param data البيانات المحدثة
     * @param tableName اسم الجدول
     * @param documentId معرف المستند المراد تحديثه
     * @param collectionId معرف المجموعة (اختياري)
     * @return نتيجة العملية مع البيانات المحدثة
     * 
     * مثال على الاستخدام:
     * Product product = existingProduct; // منتج موجود
     * product.price = 799.99; // تحديث السعر
     * 
     * OperationResult<Product> result = dal.updateData(product, "products", 
     *                                                  "document-id-here", null);
     * 
     * if (result.success) {
     *     Log.d("SUCCESS", "تم تحديث المنتج بنجاح");
     *     Log.d("NEW_PRICE", "السعر الجديد: " + result.data.price);
     * } else {
     *     Log.e("ERROR", "فشل تحديث المنتج: " + result.message);
     * }
     */
    public <T> OperationResult<T> updateData(T data, String tableName, String documentId, String collectionId) {
        try {
            if (data == null || documentId == null || documentId.isEmpty()) {
                return new OperationResult<>(false, "البيانات أو معرف المستند لا يمكن أن يكون فارغاً");
            }
            
            Map<String, Object> documentData = convertObjectToMap(data);
            documentData.put("updatedAt", new Date().toString());
            documentData.put("updatedBy", currentUserId != null ? currentUserId : "system");
            
            boolean updated = saveDocument(tableName, collectionId, documentId, documentData);
            
            if (updated) {
                return new OperationResult<>(true, "تم التحديث بنجاح", data);
            } else {
                return new OperationResult<>(false, "فشل في تحديث المستند");
            }
            
        } catch (Exception e) {
            return new OperationResult<>(false, "خطأ في تحديث البيانات: " + e.getMessage());
        }
    }
    
    /**
     * حذف مستند من قاعدة البيانات
     * @param tableName اسم الجدول
     * @param documentId معرف المستند المراد حذفه
     * @param collectionId معرف المجموعة (اختياري)
     * @return نتيجة العملية
     * 
     * تحذير: هذه العملية نهائية ولا يمكن التراجع عنها
     * 
     * مثال على الاستخدام:
     * OperationResult<Void> result = dal.deleteData("products", "document-id-here", null);
     * 
     * if (result.success) {
     *     Log.d("SUCCESS", "تم حذف المنتج بنجاح");
     * } else {
     *     Log.e("ERROR", "فشل حذف المنتج: " + result.message);
     * }
     */
    public OperationResult<Void> deleteData(String tableName, String documentId, String collectionId) {
        try {
            if (documentId == null || documentId.isEmpty()) {
                return new OperationResult<>(false, "معرف المستند لا يمكن أن يكون فارغاً");
            }
            
            URL url = new URL(BASE_URL + "/databases/" + MAIN_DATABASE_ID + "/collections/" + 
                            (collectionId != null ? collectionId : tableName) + "/documents/" + documentId);
            HttpURLConnection connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("DELETE");
            connection.setRequestProperty("X-Appwrite-Project", PROJECT_ID);
            connection.setRequestProperty("X-Appwrite-Key", getApiKey());
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(10000);
            
            int responseCode = connection.getResponseCode();
            
            if (responseCode == 200 || responseCode == 204) {
                return new OperationResult<>(true, "تم الحذف بنجاح");
            } else {
                String errorMessage = readErrorResponse(connection);
                return new OperationResult<>(false, "فشل حذف المستند: " + errorMessage);
            }
            
        } catch (Exception e) {
            return new OperationResult<>(false, "خطأ في حذف البيانات: " + e.getMessage());
        }
    }
    
    /**
     * جلب عنصر واحد من قاعدة البيانات بواسطة معرفه
     * @param tableName اسم الجدول
     * @param documentId معرف المستند
     * @param collectionId معرف المجموعة (اختياري)
     * @param classType نوع الكلاس المطلوب
     * @return نتيجة العملية مع العنصر المحدد
     * 
     * مثال على الاستخدام:
     * OperationResult<Product> result = dal.getDataById("products", "document-id-here", null, Product.class);
     * 
     * if (result.success) {
     *     Product product = result.data;
     *     Log.d("PRODUCT", "الاسم: " + product.name + ", السعر: " + product.price);
     * } else {
     *     Log.e("ERROR", "فشل جلب المنتج: " + result.message);
     * }
     */
    public <T> OperationResult<T> getDataById(String tableName, String documentId, String collectionId, Class<T> classType) {
        try {
            if (documentId == null || documentId.isEmpty()) {
                return new OperationResult<>(false, "معرف المستند لا يمكن أن يكون فارغاً");
            }
            
            URL url = new URL(BASE_URL + "/databases/" + MAIN_DATABASE_ID + "/collections/" + 
                            (collectionId != null ? collectionId : tableName) + "/documents/" + documentId);
            HttpURLConnection connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("GET");
            connection.setRequestProperty("X-Appwrite-Project", PROJECT_ID);
            connection.setRequestProperty("X-Appwrite-Key", getApiKey());
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(10000);
            
            int responseCode = connection.getResponseCode();
            
            if (responseCode == 200) {
                BufferedReader reader = new BufferedReader(new InputStreamReader(connection.getInputStream()));
                StringBuilder response = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) {
                    response.append(line);
                }
                reader.close();
                
                // تحويل JSON لكائن Java
                T item = gson.fromJson(response.toString(), classType);
                
                if (item != null) {
                    return new OperationResult<>(true, "تم جلب العنصر بنجاح", item);
                } else {
                    return new OperationResult<>(false, "فشل في تحويل البيانات");
                }
                
            } else {
                String errorMessage = readErrorResponse(connection);
                return new OperationResult<>(false, "فشل جلب العنصر: " + errorMessage);
            }
            
        } catch (Exception e) {
            return new OperationResult<>(false, "خطأ في جلب العنصر: " + e.getMessage());
        }
    }
    
    /**
     * إنشاء جدول جديد في قاعدة البيانات
     * @param tableName اسم الجدول
     * @param collectionId معرف المجموعة (اختياري)
     * @param schema هيكل الجدول (اختياري)
     * @return true إذا تم الإنشاء بنجاح، false إذا فشل
     * 
     * مثال على الاستخدام:
     * boolean created = dal.createTable("products", null, 
     *                                   "name:string,price:number,description:text");
     * 
     * if (created) {
     *     Log.d("SUCCESS", "تم إنشاء جدول المنتجات بنجاح");
     * } else {
     *     Log.e("ERROR", "فشل في إنشاء جدول المنتجات");
     * }
     */
    public boolean createTable(String tableName, String collectionId, String schema) {
        try {
            String actualCollectionId = collectionId != null ? collectionId : tableName;
            URL url = new URL(BASE_URL + "/databases/" + MAIN_DATABASE_ID + "/collections");
            HttpURLConnection connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("POST");
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setRequestProperty("X-Appwrite-Project", PROJECT_ID);
            connection.setRequestProperty("X-Appwrite-Key", getApiKey());
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(10000);
            connection.setDoOutput(true);
            
            // إعداد بيانات الجدول (Collection) بشكل صحيح لـ Appwrite
            Map<String, Object> collectionData = new HashMap<>();
            collectionData.put("collectionId", actualCollectionId);
            collectionData.put("name", tableName);
            collectionData.put("enabled", true); // تفعيل المجموعة
            
            String jsonBody = gson.toJson(collectionData);
            
            try (OutputStream os = connection.getOutputStream()) {
                os.write(jsonBody.getBytes());
            }
            
            int responseCode = connection.getResponseCode();
            String response = "";
            if (responseCode >= 200 && responseCode < 300) {
                // قراءة الاستجابة الناجحة
                BufferedReader reader = new BufferedReader(new InputStreamReader(connection.getInputStream()));
                StringBuilder responseBuilder = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) {
                    responseBuilder.append(line);
                }
                reader.close();
                response = responseBuilder.toString();
                
                // تفعيل إنشاء schema attributes
                if (schema != null && !schema.isEmpty()) {
                    createTableAttributes(actualCollectionId, schema, tableName);
                    
                    // انتظار 3 ثواني لتفعيل attributes في Appwrite
                    try {
                        Thread.sleep(3000);
                    } catch (InterruptedException e) {
                    }
                } else {
                    // إضافة schema افتراضي للملابس
                    if (tableName.toLowerCase().contains("clothes")) {
                        createDefaultClothesSchema(actualCollectionId, tableName);
                    }
                }
                
                return true;
            } else {
                // قراءة رسالة الخطأ
                String errorResponse = readErrorResponse(connection);
                return false;
            }
            
        } catch (Exception e) {
            return false;
        }
    }
    
    /**
     * فحص وجود جدول في قاعدة البيانات
     * @param tableName اسم الجدول
     * @param collectionId معرف المجموعة (اختياري)
     * @return true إذا كان الجدول موجوداً، false إذا لم يكن كذلك
     */
    public boolean tableExists(String tableName, String collectionId) {
        try {
            // محاولة الوصول إلى جداول قاعدة البيانات
            URL url = new URL(BASE_URL + "/databases/" + MAIN_DATABASE_ID + "/collections");
            HttpURLConnection connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("GET");
            connection.setRequestProperty("X-Appwrite-Project", PROJECT_ID);
            connection.setRequestProperty("X-Appwrite-Key", getApiKey());
            connection.setConnectTimeout(5000);
            connection.setReadTimeout(5000);
            
            int responseCode = connection.getResponseCode();
            
            if (responseCode == 200) {
                // قراءة قائمة الجداول الموجودة
                BufferedReader reader = new BufferedReader(new InputStreamReader(connection.getInputStream()));
                StringBuilder response = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) {
                    response.append(line);
                }
                reader.close();
                
                String responseString = response.toString();
                String expectedCollectionId = collectionId != null ? collectionId : tableName;
                
                // البحث عن الجدول في الاستجابة
                
                // إصلاح البحث الدقيق - البحث عن المطابقة التامة في $id أو name
                // البحث عن "$id\":\"expectedCollectionId\" أو "\"name\":\"expectedCollectionId\""
                boolean found = false;
                String searchPatternId = "\"$id\":\"" + expectedCollectionId + "\"";
                String searchPatternName = "\"name\":\"" + expectedCollectionId + "\"";
                
                if (responseString.contains(searchPatternId) || responseString.contains(searchPatternName)) {
                    found = true;
                } else {
                    // في حالة فشل المطابقة الدقيقة، نبحث عن تطابق جزئي آمن
                    // نتحقق من أن الاسم الصحيح موجود في قائمة collections
                    String collectionsPattern = "\"collections\":[";
                    int collectionsIndex = responseString.indexOf(collectionsPattern);
                    
                    if (collectionsIndex != -1) {
                        String collectionsContent = responseString.substring(collectionsIndex);
                        
                        // استخراج جميع IDs والأسماء
                        if (collectionsContent.contains("\"" + expectedCollectionId + "\"")) {
                            found = true;
                        } else {
                            // محاولة أخيرة: البحث عن جداول مماثلة للملابس
                            // إذا كان البحث عن "clothes" وجدنا "clothes2"، نعتبره تطابق
                            if (expectedCollectionId.equals("clothes") && collectionsContent.contains("clothes2")) {
                                found = true;
                            } else {
                                found = false;
                            }
                        }
                    } else {
                        found = false;
                    }
                }
                
                return found;
            } else {
                return false;
            }
            
        } catch (Exception e) {
            // في حالة الخطأ، نفترض أن الجدول موجود لتجنب إعادة إنشائه
            return true;
        }
    }
    
    // === دوال مساعدة لقواعد البيانات ===
    
    /**
     * التأكد من وجود الجدول وإنشاؤه إذا لم يكن موجوداً
     * @param tableName اسم الجدول
     * @param collectionId معرف المجموعة (اختياري)
     * @param schema تعريف schema للجدول (اختياري)
     * @return true إذا كان موجوداً أو تم إنشاؤه بنجاح
     */
    private boolean ensureTableExists(String tableName, String collectionId, String schema) {
        String expectedName = collectionId != null ? collectionId : tableName;
        
        // أولاً، تأكد من وجود الجدول
        if (tableExists(tableName, collectionId)) {
            return true;
        } else {
            return createTable(tableName, collectionId, schema);
        }
    }
    
    /**
     * التأكد من وجود الجدول وإنشاؤه إذا لم يكن موجوداً (signature قديم للتوافق)
     * @param tableName اسم الجدول
     * @param collectionId معرف المجموعة (اختياري)
     * @return true إذا كان موجوداً أو تم إنشاؤه بنجاح
     */
    private boolean ensureTableExists(String tableName, String collectionId) {
        return ensureTableExists(tableName, collectionId, null);
    }
    
    /**
     * حفظ مستند في قاعدة البيانات
     * @param tableName اسم الجدول
     * @param collectionId معرف المجموعة (اختياري)
     * @param documentId معرف المستند
     * @param documentData بيانات المستند
     * @return true إذا تم الحفظ بنجاح، false إذا فشل
     */
    private boolean saveDocument(String tableName, String collectionId, String documentId, Map<String, Object> documentData) {
        try {
            URL url = new URL(BASE_URL + "/databases/" + MAIN_DATABASE_ID + "/collections/" + 
                            (collectionId != null ? collectionId : tableName) + "/documents");
            HttpURLConnection connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("POST");
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setRequestProperty("X-Appwrite-Project", PROJECT_ID);
            connection.setRequestProperty("X-Appwrite-Key", getApiKey());
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(10000);
            connection.setDoOutput(true);
            
            // إنشاء طلب JSON بسيط يتجاهل schema attributes
            Map<String, Object> requestBody = new HashMap<>();
            requestBody.put("documentId", documentId); // ID المستند
            
            // حفظ البيانات مباشرة بدون schema validation
            // تنظيف البيانات من أي حقول غير معرفة في schema
            Map<String, Object> cleanData = new HashMap<>();
            
            // نسخ البيانات الأساسية فقط (name, price, dateAdded, imageUrl, id)
            for (Map.Entry<String, Object> entry : documentData.entrySet()) {
                String key = entry.getKey();
                Object value = entry.getValue();
                
                // تجاهل الحقول غير المطلوبة
                if (key.equals("metadata") || key.equals("documentId") || 
                    key.equals("createdAt") || key.equals("createdBy") ||
                    key.equals("class") || key.equals("$") || key.equals("id")) {
                    continue; // لا نضيف هذه الحقول (id تم تحويله مسبقاً)
                }
                
                // إضافة الحقول المهمة فقط
                cleanData.put(key, value);
            }
            
            requestBody.put("data", cleanData);
            
            String jsonBody = gson.toJson(requestBody);
            
            try (OutputStream os = connection.getOutputStream()) {
                os.write(jsonBody.getBytes());
            }
            
            int responseCode = connection.getResponseCode();
            
            if (responseCode >= 200 && responseCode < 300) {
                discardSuccessResponseBody(connection);
                return true;
            } else {
                String errorResponse = readErrorResponse(connection);
                lastDatabaseWriteError = errorResponse;
                Log.e(TAG, "saveDocument HTTP " + responseCode + " collection=" + collectionId + " docId=" + documentId + " → " + errorResponse);
                if (errorResponse.contains("collection_not_found")) {
                    Log.e(TAG, "عدّل appwrite_user_profiles_collection_id في res/values/appwrite_ids.xml إلى $id المجموعة من Appwrite Console.");
                }
                
                // إصلاح schema errors: محاولة أخرى بدون schema validation
                if (errorResponse.contains("Unknown attribute") || errorResponse.contains("document_invalid_structure")) {
                    return saveWithoutSchemaValidation(tableName, collectionId, documentId, cleanData);
                }
                
                return false;
            }
        } catch (Exception e) {
            lastDatabaseWriteError = e.getMessage() != null ? e.getMessage() : e.toString();
            Log.e(TAG, "saveDocument exception collection=" + collectionId, e);
            return false;
        }
    }
    
    /**
     * حفظ البيانات بدون schema validation نهائياً
     * 
     * ملاحظة: هذا حل مؤقت للمشكلة:
     * - Appwrite schema attributes API endpoints تعطي خطأ 404 في v1.8.0
     * - الجداول الموجودة فارغة من schema attributes
     * - الحل الأمثل: إنشاء schema attributes يدوياً من Appwrite dashboard
     * 
     * Schema attributes المطلوبة لـ clothes2:
     * - name: string (required)
     * - price: double (required) 
     * - dateAdded: datetime (required)
     * - imageUrl: string (optional)
     */
    private boolean saveWithoutSchemaValidation(String tableName, String collectionId, String documentId, Map<String, Object> documentData) {
        try {
            URL url = new URL(BASE_URL + "/databases/" + MAIN_DATABASE_ID + "/collections/" + 
                            (collectionId != null ? collectionId : tableName) + "/documents");
            HttpURLConnection connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("POST");
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setRequestProperty("X-Appwrite-Project", PROJECT_ID);
            connection.setRequestProperty("X-Appwrite-Key", getApiKey());
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(10000);
            connection.setDoOutput(true);
            
            // تنظيف إضافي: إزالة أي حقول غير مطلوبة
            Map<String, Object> cleanData = new HashMap<>(documentData);
            cleanData.remove("metadata");
            cleanData.remove("documentId");
            cleanData.remove("createdAt");
            cleanData.remove("createdBy");
            
            // طلب JSON مبسط جداً - يجب تضمين documentId
            Map<String, Object> simpleRequest = new HashMap<>();
            simpleRequest.put("documentId", documentId); // إضافة documentId
            simpleRequest.put("data", cleanData);
            
            String jsonBody = gson.toJson(simpleRequest);
            
            try (OutputStream os = connection.getOutputStream()) {
                os.write(jsonBody.getBytes());
            }
            
            int responseCode = connection.getResponseCode();
            
            if (responseCode >= 200 && responseCode < 300) {
                return true;
            } else {
                String errorResponse = readErrorResponse(connection);
                lastDatabaseWriteError = errorResponse;
                Log.e(TAG, "saveWithoutSchemaValidation HTTP " + responseCode + " → " + errorResponse);
                return false;
            }
        } catch (Exception e) {
            lastDatabaseWriteError = e.getMessage() != null ? e.getMessage() : e.toString();
            Log.e(TAG, "saveWithoutSchemaValidation exception", e);
            return false;
        }
    }
    
    /**
     * تحويل كائن Java إلى Map
     * @param obj الكائن المراد تحويله
     * @return Map يحتوي على بيانات الكائن
     */
    private Map<String, Object> convertObjectToMap(Object obj) {
        try {
            String json = gson.toJson(obj);
            Type type = new TypeToken<Map<String, Object>>(){}.getType();
            return gson.fromJson(json, type);
        } catch (Exception e) {
            return new HashMap<>();
        }
    }
    
    /**
     * الحصول على معرف الكائن (ID)
     * @param obj الكائن المراد فحصه
     * @return معرف الكائن أو null إذا لم يكن موجوداً
     */
    private String getObjectId(Object obj) {
        try {
            Map<String, Object> map = convertObjectToMap(obj);
            Object id = map.get("id");
            if (id == null) {
                id = map.get("userId");
            }
            if (id == null) {
                id = map.get("documentId");
            }
            return id != null ? id.toString() : null;
        } catch (Exception e) {
            return null;
        }
    }
    
    /**
     * تحليل استجابة جلب المستندات وتحويلها لكائنات Java
     * @param responseString استجابة JSON
     * @param classType نوع الكلاس المطلوب
     * @return قائمة الكائنات
     */
    private <T> ArrayList<T> parseDocumentResponse(String responseString, Class<T> classType) {
        try {
            ArrayList<T> items = new ArrayList<>();
            
            // استخدام Gson لتحليل الاستجابة بشكل صحيح
            JsonObject jsonResponse = gson.fromJson(responseString, JsonObject.class);
            
            if (jsonResponse != null && jsonResponse.has("documents")) {
                JsonArray documentsArray = jsonResponse.getAsJsonArray("documents");
                
                for (int i = 0; i < documentsArray.size(); i++) {
                    try {
                        JsonObject documentJson = documentsArray.get(i).getAsJsonObject();
                        
                        // تحويل المستند إلى كائن Java
                        T item = gson.fromJson(documentJson, classType);
                        
                        if (item != null) {
                            items.add(item);
                        }
                    } catch (Exception e) {
                        // خطأ في تحليل مستند
                    }
                }
            }
            
            return items;
        } catch (Exception e) {
            // خطأ في تحليل الاستجابة
            return new ArrayList<>();
        }
    }
    
    // === دوال إدارة التخزين والملفات ===
    
    /**
     * رفع ملف إلى التخزين وحفظ معلوماته في جدول خاص
     * @param fileData بيانات الملف (byte array)
     * @param fileName اسم الملف
     * @param mimeType نوع الملف (مثل "image/jpeg", "application/pdf")
     * @param bucketId معرف التخزين (اختياري، يستخدم التخزين الرئيسي إذا null)
     * @return نتيجة العملية مع معلومات الملف المرفوع
     * 
     * مثال على الاستخدام:
     * // رفع صورة
     * byte[] imageData = getImageBytesFromCamera(); // الحصول على بيانات الصورة
     * 
     * OperationResult<FileInfo> result = dal.uploadFile(imageData, "photo.jpg", "image/jpeg", null);
     * 
     * if (result.success) {
     *     FileInfo fileInfo = result.data;
     *     Log.d("SUCCESS", "تم رفع الملف بنجاح");
     *     Log.d("FILE_URL", "رابط الملف: " + fileInfo.fileUrl);
     *     Log.d("FILE_ID", "معرف الملف: " + fileInfo.fileId);
     * } else {
     *     Log.e("ERROR", "فشل رفع الملف: " + result.message);
     * }
     * 
     * // رفع مستند PDF
     * byte[] pdfData = getPdfBytes();
     * OperationResult<FileInfo> pdfResult = dal.uploadFile(pdfData, "document.pdf", "application/pdf", null);
     */
    public OperationResult<FileInfo> uploadFile(byte[] fileData, String fileName, String mimeType, String bucketId) {
        try {
            // التحقق من صحة البيانات
            if (fileData == null || fileData.length == 0) {
                return new OperationResult<>(false, "بيانات الملف لا يمكن أن تكون فارغة");
            }
            
            if (fileName == null || fileName.isEmpty()) {
                return new OperationResult<>(false, "اسم الملف لا يمكن أن يكون فارغاً");
            }
            
            // استخدام التخزين الرئيسي إذا لم يتم تحديد تخزين آخر
            String actualBucketId = bucketId != null ? bucketId : MAIN_STORAGE_BUCKET_ID;
            
            // إنشاء معرف فريد للملف
            String fileId = UUID.randomUUID().toString();
            
            // إعداد طلب رفع الملف
            URL url = new URL(BASE_URL + "/storage/buckets/" + actualBucketId + "/files");
            HttpURLConnection connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("POST");
            connection.setRequestProperty("Content-Type", "multipart/form-data; boundary=----WebKitFormBoundary");
            connection.setRequestProperty("X-Appwrite-Project", PROJECT_ID);
            connection.setRequestProperty("X-Appwrite-Key", getApiKey());
            connection.setConnectTimeout(30000); // 30 ثانية للملفات الكبيرة
            connection.setReadTimeout(30000);
            connection.setDoOutput(true);
            
            // إنشاء multipart form data
            String boundary = "----WebKitFormBoundary";
            
            StringBuilder formData = new StringBuilder();
            formData.append("--").append(boundary).append("\r\n");
            formData.append("Content-Disposition: form-data; name=\"fileId\"\r\n\r\n");
            formData.append(fileId).append("\r\n");
            
            formData.append("--").append(boundary).append("\r\n");
            formData.append("Content-Disposition: form-data; name=\"file\"; filename=\"").append(fileName).append("\"\r\n");
            formData.append("Content-Type: ").append(mimeType != null ? mimeType : "application/octet-stream").append("\r\n\r\n");
            
            byte[] headerBytes = formData.toString().getBytes("utf-8");
            byte[] footerBytes = ("\r\n--" + boundary + "--\r\n").getBytes("utf-8");
            
            // كتابة البيانات
            try (OutputStream os = connection.getOutputStream()) {
                os.write(headerBytes);
                os.write(fileData);
                os.write(footerBytes);
            }
            
            int responseCode = connection.getResponseCode();
            
            if (responseCode == 201 || responseCode == 200) {
                // قراءة الاستجابة
                BufferedReader reader = new BufferedReader(new InputStreamReader(connection.getInputStream()));
                StringBuilder response = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) {
                    response.append(line);
                }
                reader.close();
                
                // تحليل الاستجابة وإنشاء معلومات الملف
                FileInfo fileInfo = parseFileResponse(response.toString(), fileName, mimeType, actualBucketId, fileId);
                
                return new OperationResult<>(true, "تم رفع الملف بنجاح", fileInfo);
                
            } else {
                String errorMessage = readErrorResponse(connection);
                return new OperationResult<>(false, "فشل رفع الملف: " + errorMessage);
            }
            
        } catch (Exception e) {
            return new OperationResult<>(false, "خطأ في رفع الملف: " + e.getMessage());
        }
    }
    
    /**
     * جلب قائمة بجميع الملفات في تخزين محدد
     * @param bucketId معرف التخزين (اختياري، يستخدم التخزين الرئيسي إذا null)
     * @return نتيجة العملية مع قائمة الملفات
     * 
     * مثال على الاستخدام:
     * OperationResult<ArrayList<FileInfo>> result = dal.getStorageFiles(null);
     * 
     * if (result.success) {
     *     ArrayList<FileInfo> files = result.data;
     *     Log.d("FILES", "عدد الملفات: " + files.size());
     *     
     *     for (FileInfo file : files) {
     *         Log.d("FILE", "الاسم: " + file.fileName);
     *         Log.d("FILE", "النوع: " + file.mimeType);
     *         Log.d("FILE", "الحجم: " + (file.fileSize / 1024) + " KB");
     *     }
     * } else {
     *     Log.e("ERROR", "فشل جلب الملفات: " + result.message);
     * }
     */
    public OperationResult<ArrayList<FileInfo>> getStorageFiles(String bucketId) {
        try {
            String actualBucketId = bucketId != null ? bucketId : MAIN_STORAGE_BUCKET_ID;
            
            URL url = new URL(BASE_URL + "/storage/buckets/" + actualBucketId + "/files");
            HttpURLConnection connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("GET");
            connection.setRequestProperty("X-Appwrite-Project", PROJECT_ID);
            connection.setRequestProperty("X-Appwrite-Key", getApiKey());
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(10000);
            
            int responseCode = connection.getResponseCode();
            
            if (responseCode == 200) {
                BufferedReader reader = new BufferedReader(new InputStreamReader(connection.getInputStream()));
                StringBuilder response = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) {
                    response.append(line);
                }
                reader.close();
                
                // تحليل الاستجابة
                ArrayList<FileInfo> files = parseStorageFilesResponse(response.toString(), actualBucketId);
                
                return new OperationResult<>(true, "تم جلب الملفات بنجاح", files);
                
            } else {
                String errorMessage = readErrorResponse(connection);
                return new OperationResult<>(false, "فشل جلب الملفات: " + errorMessage);
            }
            
        } catch (Exception e) {
            return new OperationResult<>(false, "خطأ في جلب الملفات: " + e.getMessage());
        }
    }
    
    /**
     * حذف ملف من التخزين
     * @param fileId معرف الملف المراد حذفه
     * @param bucketId معرف التخزين (اختياري، يستخدم التخزين الرئيسي إذا null)
     * @return نتيجة العملية
     * 
     * تحذير: هذه العملية نهائية ولا يمكن التراجع عنها
     * 
     * مثال على الاستخدام:
     * OperationResult<Void> result = dal.deleteFile("file-id-here", null);
     * 
     * if (result.success) {
     *     Log.d("SUCCESS", "تم حذف الملف بنجاح");
     * } else {
     *     Log.e("ERROR", "فشل حذف الملف: " + result.message);
     * }
     */
    public OperationResult<Void> deleteFile(String fileId, String bucketId) {
        try {
            if (fileId == null || fileId.isEmpty()) {
                return new OperationResult<>(false, "معرف الملف لا يمكن أن يكون فارغاً");
            }
            
            String actualBucketId = bucketId != null ? bucketId : MAIN_STORAGE_BUCKET_ID;
            
            URL url = new URL(BASE_URL + "/storage/buckets/" + actualBucketId + "/files/" + fileId);
            HttpURLConnection connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("DELETE");
            connection.setRequestProperty("X-Appwrite-Project", PROJECT_ID);
            connection.setRequestProperty("X-Appwrite-Key", getApiKey());
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(10000);
            
            int responseCode = connection.getResponseCode();
            
            if (responseCode == 200 || responseCode == 204) {
                return new OperationResult<>(true, "تم حذف الملف بنجاح");
            } else {
                String errorMessage = readErrorResponse(connection);
                return new OperationResult<>(false, "فشل حذف الملف: " + errorMessage);
            }
            
        } catch (Exception e) {
            return new OperationResult<>(false, "خطأ في حذف الملف: " + e.getMessage());
        }
    }
    
    /**
     * جلب معلومات ملف محدد بواسطة معرفه
     * @param fileId معرف الملف
     * @param bucketId معرف التخزين (اختياري، يستخدم التخزين الرئيسي إذا null)
     * @return نتيجة العملية مع معلومات الملف
     * 
     * مثال على الاستخدام:
     * OperationResult<FileInfo> result = dal.getFileInfo("file-id-here", null);
     * 
     * if (result.success) {
     *     FileInfo fileInfo = result.data;
     *     Log.d("FILE", "الاسم: " + fileInfo.fileName);
     *     Log.d("FILE", "الرابط: " + fileInfo.fileUrl);
     *     Log.d("FILE", "الحجم: " + fileInfo.fileSize + " بايت");
     * } else {
     *     Log.e("ERROR", "فشل جلب معلومات الملف: " + result.message);
     * }
     */
    public OperationResult<FileInfo> getFileInfo(String fileId, String bucketId) {
        try {
            if (fileId == null || fileId.isEmpty()) {
                return new OperationResult<>(false, "معرف الملف لا يمكن أن يكون فارغاً");
            }
            
            String actualBucketId = bucketId != null ? bucketId : MAIN_STORAGE_BUCKET_ID;
            
            URL url = new URL(BASE_URL + "/storage/buckets/" + actualBucketId + "/files/" + fileId);
            HttpURLConnection connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("GET");
            connection.setRequestProperty("X-Appwrite-Project", PROJECT_ID);
            connection.setRequestProperty("X-Appwrite-Key", getApiKey());
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(10000);
            
            int responseCode = connection.getResponseCode();
            
            if (responseCode == 200) {
                BufferedReader reader = new BufferedReader(new InputStreamReader(connection.getInputStream()));
                StringBuilder response = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) {
                    response.append(line);
                }
                reader.close();
                
                // تحليل الاستجابة
                FileInfo fileInfo = parseSingleFileResponse(response.toString(), actualBucketId);
                
                if (fileInfo != null) {
                    return new OperationResult<>(true, "تم جلب معلومات الملف بنجاح", fileInfo);
                } else {
                    return new OperationResult<>(false, "فشل في تحليل بيانات الملف");
                }
                
            } else {
                String errorMessage = readErrorResponse(connection);
                return new OperationResult<>(false, "فشل جلب معلومات الملف: " + errorMessage);
            }
            
        } catch (Exception e) {
            return new OperationResult<>(false, "خطأ في جلب معلومات الملف: " + e.getMessage());
        }
    }
    
    /**
     * تحديث ملف موجود في التخزين
     * @param fileId معرف الملف المراد تحديثه
     * @param newFileData بيانات الملف الجديدة
     * @param newFileName الاسم الجديد للملف (اختياري)
     * @param newMimeType النوع الجديد للملف (اختياري)
     * @param bucketId معرف التخزين (اختياري)
     * @return نتيجة العملية مع معلومات الملف المحدث
     * 
     * مثال على الاستخدام:
     * // تحديث الصورة
     * byte[] newImageData = getNewImageBytes();
     * 
     * OperationResult<FileInfo> result = dal.updateFile("existing-file-id", 
     *                                                   newImageData, 
     *                                                   "updated_photo.jpg", 
     *                                                   "image/jpeg", 
     *                                                   null);
     * 
     * if (result.success) {
     *     Log.d("SUCCESS", "تم تحديث الملف بنجاح");
     *     Log.d("NEW_NAME", "الاسم الجديد: " + result.data.fileName);
     * } else {
     *     Log.e("ERROR", "فشل تحديث الملف: " + result.message);
     * }
     */
    public OperationResult<FileInfo> updateFile(String fileId, byte[] newFileData, String newFileName, String newMimeType, String bucketId) {
        try {
            if (fileId == null || fileId.isEmpty()) {
                return new OperationResult<>(false, "معرف الملف لا يمكن أن يكون فارغاً");
            }
            
            if (newFileData == null || newFileData.length == 0) {
                return new OperationResult<>(false, "بيانات الملف الجديدة لا يمكن أن تكون فارغة");
            }
            
            String actualBucketId = bucketId != null ? bucketId : MAIN_STORAGE_BUCKET_ID;
            
            // حذف الملف القديم
            OperationResult<Void> deleteResult = deleteFile(fileId, actualBucketId);
            if (!deleteResult.success) {
                return new OperationResult<>(false, "فشل في حذف الملف القديم: " + deleteResult.message);
            }
            
            // رفع الملف الجديد
            String finalFileName = newFileName != null ? newFileName : "updated_" + System.currentTimeMillis() + ".bin";
            String finalMimeType = newMimeType != null ? newMimeType : "application/octet-stream";
            
            OperationResult<FileInfo> uploadResult = uploadFile(newFileData, finalFileName, finalMimeType, actualBucketId);
            
            if (uploadResult.success) {
                return new OperationResult<>(true, "تم تحديث الملف بنجاح", uploadResult.data);
            } else {
                return new OperationResult<>(false, "فشل في رفع الملف الجديد: " + uploadResult.message);
            }
            
        } catch (Exception e) {
            return new OperationResult<>(false, "خطأ في تحديث الملف: " + e.getMessage());
        }
    }
    
    // === دوال مساعدة للتخزين ===
    
    /**
     * تحليل استجابة رفع الملف
     * @param responseString استجابة JSON
     * @param fileName اسم الملف
     * @param mimeType نوع الملف
     * @param bucketId معرف التخزين
     * @param fileId معرف الملف
     * @return معلومات الملف
     */
    private FileInfo parseFileResponse(String responseString, String fileName, String mimeType, String bucketId, String fileId) {
        FileInfo fileInfo = new FileInfo();
        fileInfo.fileId = fileId;
        fileInfo.fileName = fileName;
        fileInfo.mimeType = mimeType;
        fileInfo.bucketId = bucketId;
        fileInfo.uploadedBy = currentUserId != null ? currentUserId : "system";
        fileInfo.uploadDate = new Date();
        
        try {
            // بناء الرابط الصحيح للملف في Appwrite Frankfurt region
            // استخدام /download مع API key في الرابط للوصول للملف
            fileInfo.fileUrl = BASE_URL + "/storage/buckets/" + bucketId + "/files/" + fileId + "/download?project=" + PROJECT_ID;
            
            // محاولة استخراج حجم الملف إذا كان متوفراً من الاستجابة
            String sizeString = extractValue(responseString, "sizeOriginal");
            if (sizeString == null || sizeString.isEmpty()) {
                sizeString = extractValue(responseString, "size");
            }
            
            if (sizeString != null && !sizeString.isEmpty()) {
                try {
                    fileInfo.fileSize = Long.parseLong(sizeString);
                } catch (NumberFormatException e) {
                    fileInfo.fileSize = 0;
                }
            }
            
        } catch (Exception e) {
            // في حالة الخطأ، استخدم الرابط الافتراضي
            fileInfo.fileUrl = BASE_URL + "/storage/buckets/" + bucketId + "/files/" + fileId + "/download?project=" + PROJECT_ID;
        }
        
        return fileInfo;
    }
    
    /**
     * تحليل استجابة جلب الملفات من التخزين
     * @param responseString استجابة JSON
     * @param bucketId معرف التخزين
     * @return قائمة الملفات
     */
    private ArrayList<FileInfo> parseStorageFilesResponse(String responseString, String bucketId) {
        ArrayList<FileInfo> files = new ArrayList<>();
        
        try {
            String filesArray = extractValue(responseString, "files");
            if (filesArray != null && !filesArray.equals("null")) {
                // تحليل الملفات
                if (filesArray.contains("{")) {
                    String[] fileObjects = filesArray.split("\\{");
                    for (String fileObj : fileObjects) {
                        if (fileObj.contains("}")) {
                            String fileContent = "{" + fileObj;
                            FileInfo fileInfo = parseSingleFileResponse(fileContent, bucketId);
                            if (fileInfo != null) {
                                files.add(fileInfo);
                            }
                        }
                    }
                }
            }
            
        } catch (Exception e) {
        }
        
        return files;
    }
    
    /**
     * تحليل استجابة ملف واحد
     * @param responseString استجابة JSON
     * @param bucketId معرف التخزين
     * @return معلومات الملف أو null إذا فشل التحليل
     */
    private FileInfo parseSingleFileResponse(String responseString, String bucketId) {
        try {
            FileInfo fileInfo = new FileInfo();
            fileInfo.fileId = extractValue(responseString, "$id");
            fileInfo.fileName = extractValue(responseString, "name");
            fileInfo.mimeType = extractValue(responseString, "mimeType");
            fileInfo.bucketId = bucketId;
            
            if (fileInfo.fileId != null) {
                fileInfo.fileUrl = "https://cloud.appwrite.io/v1/storage/buckets/" + bucketId + "/files/" + fileInfo.fileId;
                
                // استخراج الحجم
                String sizeString = extractValue(responseString, "sizeOriginal");
                if (sizeString == null) {
                    sizeString = extractValue(responseString, "size");
                }
                
                if (sizeString != null) {
                    try {
                        fileInfo.fileSize = Long.parseLong(sizeString);
                    } catch (NumberFormatException e) {
                        fileInfo.fileSize = 0;
                    }
                }
                
                // استخراج معلومات إضافية إذا كانت متوفرة
                String uploadedBy = extractValue(responseString, "uploadedBy");
                if (uploadedBy != null) {
                    fileInfo.uploadedBy = uploadedBy;
                }
                
                return fileInfo;
            }
            
        } catch (Exception e) {
        }
        
        return null;
    }
    
    /**
     * إضافة Document permissions للجدول الجديد للسماح بالحفظ
     * @param collectionId معرف المجموعة
     * @param tableName اسم الجدول
     */
    private void addDocumentPermissions(String collectionId, String tableName) {
        try {
            // إضافة document permissions للعامة (allows read and write)
            URL url = new URL(BASE_URL + "/databases/" + MAIN_DATABASE_ID + "/collections/" + 
                            collectionId + "/permissions");
            HttpURLConnection connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("POST");
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setRequestProperty("X-Appwrite-Project", PROJECT_ID);
            connection.setRequestProperty("X-Appwrite-Key", getApiKey());
            connection.setConnectTimeout(5000);
            connection.setReadTimeout(5000);
            connection.setDoOutput(true);
            
            // إعداد permissions للعامة
            Map<String, Object> permissionData = new HashMap<>();
            permissionData.put("permission", "documents.read,documents.write");
            
            String jsonBody = gson.toJson(permissionData);
            
            try (OutputStream os = connection.getOutputStream()) {
                os.write(jsonBody.getBytes());
            }
            
            int responseCode = connection.getResponseCode();
            if (responseCode >= 200 && responseCode < 300) {
            } else {
                String errorResponse = readErrorResponse(connection);
            }
            
        } catch (Exception e) {
        }
    }
    
    /**
     * إنشاء schema افتراضي لجدول الملابس
     * @param collectionId معرف المجموعة
     * @param tableName اسم الجدول
     */
    private void createDefaultClothesSchema(String collectionId, String tableName) {
        try {
            
            // تحديد attributes للملابس
            String[] attributes = {
                "name:string:text:نص",
                "price:number:decimal:السعر",
                "dateAdded:date:datetime:تاريخ الإضافة",
                "imageUrl:string:url:رابط الصورة"
            };
            
            for (String attribute : attributes) {
                createAttribute(collectionId, attribute, tableName);
            }
            
        } catch (Exception e) {
        }
    }
    
    /**
     * إضافة attribute واحد للجدول
     * @param collectionId معرف المجموعة
     * @param attribute تعريف الـ attribute بصيغة "name:type:required:label"
     * @param tableName اسم الجدول (للمساعدة في logging)
     */
    private void createAttribute(String collectionId, String attribute, String tableName) {
        try {
            String[] parts = attribute.split(":");
            if (parts.length < 2) {
                return;
            }
            
            String name = parts[0];
            String type = parts[1];
            boolean required = parts.length > 2 ? Boolean.parseBoolean(parts[2]) : false;
            String label = parts.length > 3 ? parts[3] : name;
            
            // تحويل أنواع البيانات لـ Appwrite
            String appwriteType;
            int size = 255; // الحجم الافتراضي للنصوص
            
            switch (type.toLowerCase()) {
                case "string":
                case "text":
                case "url":
                    appwriteType = "string";
                    size = type.equalsIgnoreCase("url") ? 500 : 255;
                    break;
                case "longtext":
                    appwriteType = "string";
                    size = 8192;
                    break;
                case "number":
                case "decimal":
                case "double":
                case "float":
                    appwriteType = "float"; // Appwrite uses "float" not "double"
                    break;
                case "integer":
                case "int":
                    appwriteType = "integer";
                    break;
                case "date":
                case "datetime":
                    appwriteType = "datetime";
                    break;
                case "boolean":
                    appwriteType = "boolean";
                    break;
                default:
                    appwriteType = "string";
            }
            if ("details".equals(name) && "string".equals(appwriteType)) {
                size = Math.max(size, 8192);
            }

            // إصلاح API endpoint للـ attributes في Appwrite v1.8.0
            // الـ endpoint الصحيح: POST /databases/{databaseId}/collections/{collectionId}/attributes/{type}
            String endpoint;
            if (appwriteType.equals("string")) {
                endpoint = BASE_URL + "/databases/" + MAIN_DATABASE_ID + "/collections/" + 
                          collectionId + "/attributes/string";
            } else if (appwriteType.equals("float")) {
                endpoint = BASE_URL + "/databases/" + MAIN_DATABASE_ID + "/collections/" + 
                          collectionId + "/attributes/float";
            } else if (appwriteType.equals("integer")) {
                endpoint = BASE_URL + "/databases/" + MAIN_DATABASE_ID + "/collections/" + 
                          collectionId + "/attributes/integer";
            } else if (appwriteType.equals("datetime")) {
                endpoint = BASE_URL + "/databases/" + MAIN_DATABASE_ID + "/collections/" + 
                          collectionId + "/attributes/datetime";
            } else if (appwriteType.equals("boolean")) {
                endpoint = BASE_URL + "/databases/" + MAIN_DATABASE_ID + "/collections/" + 
                          collectionId + "/attributes/boolean";
            } else {
                endpoint = BASE_URL + "/databases/" + MAIN_DATABASE_ID + "/collections/" + 
                          collectionId + "/attributes/string";
            }
            
            URL url = new URL(endpoint);
            HttpURLConnection connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("POST");
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setRequestProperty("X-Appwrite-Project", PROJECT_ID);
            connection.setRequestProperty("X-Appwrite-Key", getApiKey());
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(10000);
            connection.setDoOutput(true);
            
            Map<String, Object> attributeData = new HashMap<>();
            attributeData.put("key", name); // اسم الحقل
            attributeData.put("required", required);
            
            // إضافة خصائص خاصة بكل نوع
            if (appwriteType.equals("string")) {
                attributeData.put("size", size);
                attributeData.put("default", null);
            } else if (appwriteType.equals("float")) {
                attributeData.put("min", null);
                attributeData.put("max", null);
                attributeData.put("default", null);
            } else if (appwriteType.equals("integer")) {
                attributeData.put("min", null);
                attributeData.put("max", null);
                attributeData.put("default", null);
            } else if (appwriteType.equals("datetime")) {
                attributeData.put("default", null);
            }
            
            String jsonBody = gson.toJson(attributeData);
            
            try (OutputStream os = connection.getOutputStream()) {
                os.write(jsonBody.getBytes());
            }
            
            int responseCode = connection.getResponseCode();
            if (responseCode >= 200 && responseCode < 300) {
                // تم إضافة الصلاحية بنجاح
            } else {
                String errorResponse = readErrorResponse(connection);
                // فشل إضافة الصلاحية
            }
            
        } catch (Exception e) {
            // خطأ في تحليل الاستجابة
        }
    }
    
    /**
     * إضافة table attributes مخصصة
     * @param collectionId معرف المجموعة
     * @param schema تعريف schema بصيغة "name:type:required:label,name2:type2:required2:label2"
     * @param tableName اسم الجدول
     */
    private void createTableAttributes(String collectionId, String schema, String tableName) {
        try {
            String[] attributes = schema.split(",");
            for (String attribute : attributes) {
                createAttribute(collectionId, attribute.trim(), tableName);
            }
        } catch (Exception e) {
        }
    }
    
    /**
     * العثور على الـ collection ID الفعلي لجدول محدد
     * @param tableName اسم الجدول المطلوب
     * @param collectionId معرف المجموعة (اختياري)
     * @return الـ collection ID الفعلي، أو null إذا لم يتم العثور عليه
     */
    private String getActualCollectionId(String tableName, String collectionId) {
        try {
            String expectedCollectionId = collectionId != null ? collectionId : tableName;
            
            // محاولة الوصول إلى جداول قاعدة البيانات
            URL url = new URL(BASE_URL + "/databases/" + MAIN_DATABASE_ID + "/collections");
            HttpURLConnection connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("GET");
            connection.setRequestProperty("X-Appwrite-Project", PROJECT_ID);
            connection.setRequestProperty("X-Appwrite-Key", getApiKey());
            connection.setConnectTimeout(5000);
            connection.setReadTimeout(5000);
            
            int responseCode = connection.getResponseCode();
            
            if (responseCode == 200) {
                // قراءة قائمة الجداول الموجودة
                BufferedReader reader = new BufferedReader(new InputStreamReader(connection.getInputStream()));
                StringBuilder response = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) {
                    response.append(line);
                }
                reader.close();
                
                String responseString = response.toString();
                
                // البحث الدقيق عن الجدول
                String searchPatternId = "\"$id\":\"" + expectedCollectionId + "\"";
                String searchPatternName = "\"name\":\"" + expectedCollectionId + "\"";
                
                if (responseString.contains(searchPatternId) || responseString.contains(searchPatternName)) {
                    return expectedCollectionId;
                }
                
                // البحث عن جدول موجود يحتوي على الاسم المطلوب
                String collectionsPattern = "\"collections\":[";
                int collectionsIndex = responseString.indexOf(collectionsPattern);
                
                if (collectionsIndex != -1) {
                    String collectionsContent = responseString.substring(collectionsIndex);
                    
                    // إذا وجد تطابق جزئي
                    if (collectionsContent.contains("\"" + expectedCollectionId + "\"")) {
                        
                        // استخراج الـ $id الفعلي من الاستجابة
                        String actualId = extractCollectionIdFromResponse(responseString, expectedCollectionId);
                        if (actualId != null) {
                            return actualId;
                        } else {
                            return expectedCollectionId;
                        }
                    } else {
                        // محاولة أخيرة: البحث عن جداول مماثلة للملابس
                        if (expectedCollectionId.equals("clothes") && collectionsContent.contains("clothes2")) {
                            
                            // استخراج clothes2 كـ actual ID
                            String clothes2Id = extractCollectionIdFromResponse(responseString, "clothes2");
                            if (clothes2Id != null) {
                                return clothes2Id;
                            } else {
                                return "clothes2";
                            }
                        }
                    }
                }
                
                return null;
            } else {
                return null;
            }
            
        } catch (Exception e) {
            return null;
        }
    }
    
    /**
     * استنتاج schema من كائن تلقائياً
     * @param obj الكائن المراد استنتاج schema منه
     * @return schema بصيغة "key:type:required:label,..."
     */
    private String inferSchemaFromObject(Object obj) {
        try {
            Map<String, Object> map = convertObjectToMap(obj);
            StringBuilder schema = new StringBuilder();
            
            for (Map.Entry<String, Object> entry : map.entrySet()) {
                String key = entry.getKey();
                Object value = entry.getValue();
                
                // تجاهل الحقول الخاصة
                if (key.equals("class") || key.equals("$") || key.equals("metadata") ||
                    key.equals("documentId") || key.equals("createdAt") || key.equals("createdBy")) {
                    continue;
                }
                
                // تحويل "id" إلى اسم فريد
                if (key.equals("id")) {
                    String className = obj.getClass().getSimpleName().toLowerCase();
                    key = className + "Id";
                }
                
                // تحديد نوع البيانات
                String type = "string"; // افتراضي
                boolean required = false; // افتراضي
                
                if (value != null) {
                    if (value instanceof String) {
                        String strValue = (String) value;
                        if (strValue.isEmpty()) {
                            required = false; // فارغ = اختياري
                        } else {
                            type = "string";
                            required = true;
                        }
                    } else if (value instanceof Integer) {
                        type = "integer";
                        required = true;
                    } else if (value instanceof Long) {
                        type = "integer";
                        required = true;
                    } else if (value instanceof Float || value instanceof Double) {
                        type = "float";
                        required = true;
                    } else if (value instanceof Boolean) {
                        type = "boolean";
                        required = true;
                    } else if (value instanceof java.util.Date) {
                        type = "datetime";
                        required = true;
                    } else {
                        type = "string";
                        required = false;
                    }
                } else {
                    // null = اختياري
                    type = "string";
                    required = false;
                }
                
                // إضافة للschema
                if (schema.length() > 0) {
                    schema.append(",");
                }
                schema.append(key).append(":").append(type).append(":").append(required).append(":").append(key);
            }
            
            return schema.toString();
            
        } catch (Exception e) {
            return null;
        }
    }
    
    private String extractCollectionIdFromResponse(String responseString, String expectedCollectionId) {
        try {
            // البحث عن \"name\":\"expectedCollectionId\" في الاستجابة
            String namePattern = "\"name\":\"" + expectedCollectionId + "\"";
            int nameStart = responseString.indexOf(namePattern);
            
            if (nameStart != -1) {
                // البحث عن بداية object التالي
                int objectStart = responseString.indexOf("{", nameStart);
                if (objectStart != -1) {
                    // البحث عن \"$id\":\"actualId\" في نفس الـ object
                    String idPattern = "\"$id\":\"";
                    int idStart = responseString.indexOf(idPattern, objectStart);
                    
                    if (idStart != -1) {
                        int idContentStart = idStart + idPattern.length();
                        int idEnd = responseString.indexOf("\"", idContentStart);
                        
                        if (idEnd != -1) {
                            return responseString.substring(idContentStart, idEnd);
                        }
                    }
                }
            }
            
            // طريقة بديلة: البحث عن $id مباشرة
            String directIdPattern = "\"name\":\"" + expectedCollectionId + "\",\"$id\":\"";
            int directStart = responseString.indexOf(directIdPattern);
            
            if (directStart != -1) {
                int idStart = directStart + directIdPattern.length();
                int idEnd = responseString.indexOf("\"", idStart);
                
                if (idEnd != -1) {
                    return responseString.substring(idStart, idEnd);
                }
            }
            
        } catch (Exception e) {
        }
        return null;
    }

    /*
     * ——— lessonstack ———
     * مواضيع الدروس وأحداثها في قاعدتين منفصلتين في نفس مشروع Appwrite.
     * - lesson_subjects: مستند لكل موضوع (مالك، اسم، وصف، لون، ترتيب عرض).
     * - subject_activities: مستند لكل حدث (نص/صورة/صوت) مرتبط بـ subjectId؛ fileId يشير لملف في التخزين عند الحاجة.
     * السلاسل SCHEMA_* هي صيغة داخلية لـ ensureTableExists (اسم_النوع:مطلوب:مفتاح_فريد...) وليست JSON لـ Appwrite مباشرة.
     */

    private static final String SCHEMA_LESSON_SUBJECTS =
            "userId:string:true:userId,name:string:true:name,details:longtext:false:details,colorHex:string:false:colorHex,sortOrder:integer:false:sortOrder";

    /**
     * مجموعات Appwrite القديمة قد تُنشأ بدون سمة {@code details}؛ الخادم يردّ بـ document_invalid_structure.
     */
    private static boolean errorIndicatesUnknownDetailsAttribute(String err) {
        if (err == null || err.isEmpty()) {
            return false;
        }
        return err.contains("Unknown attribute") && err.contains("details");
    }
    private static final String SCHEMA_SUBJECT_ACTIVITIES =
            "userId:string:true:userId,subjectId:string:true:subjectId,type:string:true:type,"
                    + "title:string:false:title,textContent:string:false:textContent,fileId:string:false:fileId";

    private String lessonSubjectsCollectionId() {
        return context.getString(R.string.appwrite_lesson_subjects_collection_id).trim();
    }

    private String subjectActivitiesCollectionId() {
        return context.getString(R.string.appwrite_subject_activities_collection_id).trim();
    }

    /**
     * يضمن وجود مجموعتي lesson_subjects و subject_activities (إنشاء تلقائي عند الحاجة).
     */
    public void ensureLessonstackCollections() {
        String sCol = lessonSubjectsCollectionId();
        String aCol = subjectActivitiesCollectionId();
        if (!tableExists("lesson_subjects", sCol)) {
            ensureTableExists("lesson_subjects", sCol, SCHEMA_LESSON_SUBJECTS);
        }
        if (!tableExists("subject_activities", aCol)) {
            ensureTableExists("subject_activities", aCol, SCHEMA_SUBJECT_ACTIVITIES);
        }
    }

    private OperationResult<String> httpGetDocumentsJson(String collectionId, List<String> queries) {
        try {
            StringBuilder url = new StringBuilder(BASE_URL + "/databases/" + MAIN_DATABASE_ID + "/collections/"
                    + collectionId + "/documents");
            if (queries != null && !queries.isEmpty()) {
                url.append("?");
                for (int i = 0; i < queries.size(); i++) {
                    if (i > 0) {
                        url.append("&");
                    }
                    url.append("queries[]=").append(
                            URLEncoder.encode(queries.get(i), StandardCharsets.UTF_8.name()).replace("+", "%20"));
                }
            }
            HttpURLConnection connection = (HttpURLConnection) new URL(url.toString()).openConnection();
            connection.setRequestMethod("GET");
            connection.setRequestProperty("X-Appwrite-Project", PROJECT_ID);
            connection.setRequestProperty("X-Appwrite-Key", getApiKey());
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(15000);
            int code = connection.getResponseCode();
            if (code != 200) {
                return new OperationResult<>(false, readErrorResponse(connection));
            }
            return new OperationResult<>(true, "ok", readAllStream(connection.getInputStream()));
        } catch (Exception e) {
            return new OperationResult<>(false, e.getMessage());
        }
    }

    /**
     * استعلام {@code equal} بصيغة JSON كما يتوقعها Appwrite/Utopia {@code Query::parse()}
     * (الصيغة النصية القديمة {@code equal("a",["x"])} تعطي general_query_invalid على السحابة الحديثة).
     */
    private static String queryEqualStringField(String attribute, String value) {
        JsonObject q = new JsonObject();
        q.addProperty("method", "equal");
        q.addProperty("attribute", attribute != null ? attribute : "");
        JsonArray vals = new JsonArray();
        vals.add(value != null ? value : "");
        q.add("values", vals);
        return q.toString();
    }

    private static int parseSortOrder(JsonObject attrs, JsonObject root) {
        int n = coalesceIntField(attrs, root, "sortOrder", 0);
        if (n != 0) {
            return n;
        }
        for (JsonObject o : new JsonObject[]{attrs, root}) {
            if (o == null || !o.has("sortOrder") || o.get("sortOrder").isJsonNull()) {
                continue;
            }
            try {
                JsonElement el = o.get("sortOrder");
                if (el.isJsonPrimitive()) {
                    if (el.getAsJsonPrimitive().isNumber()) {
                        return el.getAsJsonPrimitive().getAsInt();
                    }
                }
            } catch (Exception ignored) {
            }
        }
        return 0;
    }

    private LessonSubject parseLessonSubject(JsonObject doc) {
        LessonSubject s = new LessonSubject();
        if (doc == null) {
            return s;
        }
        s.id = jsonStringField(doc, "$id");
        JsonObject p = extractDocumentPayloadObject(doc);
        s.userId = coalesceString(p, doc, "userId", "user_id");
        s.name = coalesceString(p, doc, "name");
        s.details = coalesceString(p, doc, "details", "detail", "description");
        s.colorHex = coalesceString(p, doc, "colorHex", "color_hex");
        if (s.colorHex.isEmpty()) {
            s.colorHex = "#FFFFFF";
        }
        s.sortOrder = parseSortOrder(p, doc);
        return s;
    }

    private SubjectActivityEntry parseSubjectActivity(JsonObject doc) {
        SubjectActivityEntry e = new SubjectActivityEntry();
        if (doc == null) {
            return e;
        }
        e.id = jsonStringField(doc, "$id");
        JsonObject p = extractDocumentPayloadObject(doc);
        e.userId = coalesceString(p, doc, "userId", "user_id");
        e.subjectId = coalesceString(p, doc, "subjectId", "subject_id");
        e.type = coalesceString(p, doc, "type");
        if (e.type.isEmpty()) {
            e.type = SubjectActivityEntry.TYPE_NOTE;
        }
        e.title = coalesceString(p, doc, "title");
        e.textContent = coalesceString(p, doc, "textContent", "text_content");
        e.fileId = coalesceString(p, doc, "fileId", "file_id");
        String ca = jsonStringField(doc, "$createdAt");
        if (ca.isEmpty()) {
            ca = coalesceString(p, doc, "$createdAt", "createdAt");
        }
        e.createdAtMs = parseAppwriteInstantMillis(ca);
        return e;
    }

    private static long parseAppwriteInstantMillis(String iso) {
        if (iso == null || iso.isEmpty()) {
            return 0L;
        }
        try {
            return Instant.parse(iso).toEpochMilli();
        } catch (DateTimeParseException ignored) {
            return 0L;
        }
    }

    public OperationResult<ArrayList<LessonSubject>> listLessonSubjects(String userId) {
        try {
            if (userId == null || userId.isEmpty()) {
                return new OperationResult<>(false, "userId فارغ");
            }
            ensureLessonstackCollections();
            String col = lessonSubjectsCollectionId();
            if (!tableExists("lesson_subjects", col)) {
                Log.w(TAG, "listLessonSubjects: tableExists=false for collection " + col + " — محاولة الجلب على أي حال");
            }
            List<String> q = new ArrayList<>();
            q.add(queryEqualStringField("userId", userId));
            OperationResult<String> raw = httpGetDocumentsJson(col, q);
            boolean filterUserIdLocally = false;
            if (!raw.success || raw.data == null) {
                Log.e(TAG, "listLessonSubjects query failed: " + raw.message + " — إعادة المحاولة بدون استعلام");
                raw = httpGetDocumentsJson(col, Collections.emptyList());
                filterUserIdLocally = true;
            }
            if (!raw.success || raw.data == null) {
                return new OperationResult<>(false, raw.message != null ? raw.message : "فشل الجلب");
            }
            JsonObject root = gson.fromJson(raw.data, JsonObject.class);
            ArrayList<LessonSubject> list = new ArrayList<>();
            if (root != null && root.has("documents") && root.get("documents").isJsonArray()) {
                for (JsonElement el : root.getAsJsonArray("documents")) {
                    if (el.isJsonObject()) {
                        LessonSubject s = parseLessonSubject(el.getAsJsonObject());
                        if (!filterUserIdLocally || userId.equals(s.userId)) {
                            list.add(s);
                        }
                    }
                }
            }
            list.sort(Comparator.comparingInt(a -> a.sortOrder));
            return new OperationResult<>(true, "ok", list);
        } catch (Exception e) {
            return new OperationResult<>(false, e.getMessage());
        }
    }

    public OperationResult<LessonSubject> createLessonSubject(String userId, String name, String colorHex, String details) {
        try {
            if (userId == null || userId.isEmpty() || name == null || name.trim().isEmpty()) {
                return new OperationResult<>(false, "اسم الموضوع مطلوب");
            }
            ensureLessonstackCollections();
            String col = lessonSubjectsCollectionId();
            OperationResult<ArrayList<LessonSubject>> existing = listLessonSubjects(userId);
            int nextOrder = 0;
            if (existing.success && existing.data != null) {
                for (LessonSubject ls : existing.data) {
                    if (ls.sortOrder >= nextOrder) {
                        nextOrder = ls.sortOrder + 1;
                    }
                }
            }
            String docId = UUID.randomUUID().toString();
            String det = details != null ? details.trim() : "";
            Map<String, Object> data = new HashMap<>();
            data.put("userId", userId);
            data.put("name", name.trim());
            data.put("colorHex", colorHex != null && !colorHex.isEmpty() ? colorHex : "#FFFFFF");
            data.put("sortOrder", nextOrder);
            boolean ok = saveDocument("lesson_subjects", col, docId, data);
            if (!ok) {
                return new OperationResult<>(false, lastDatabaseWriteError != null ? lastDatabaseWriteError : "فشل الحفظ");
            }
            if (!det.isEmpty()) {
                Map<String, Object> detOnly = new HashMap<>();
                detOnly.put("details", det);
                if (!patchDocument(col, docId, detOnly, false)) {
                    if (errorIndicatesUnknownDetailsAttribute(lastDatabaseWriteError)) {
                        Log.d(TAG, "createLessonSubject: no \"details\" attribute on lesson_subjects — add longtext \"details\" in Appwrite to persist notes");
                    } else {
                        return new OperationResult<>(false, lastDatabaseWriteError != null ? lastDatabaseWriteError : "فشل حفظ التفاصيل");
                    }
                }
            }
            LessonSubject s = new LessonSubject();
            s.id = docId;
            s.userId = userId;
            s.name = name.trim();
            s.details = det;
            s.colorHex = data.get("colorHex").toString();
            s.sortOrder = nextOrder;
            return new OperationResult<>(true, "ok", s);
        } catch (Exception e) {
            return new OperationResult<>(false, e.getMessage());
        }
    }

    public OperationResult<Void> patchLessonSubjectSortOrder(String documentId, int sortOrder) {
        try {
            String col = lessonSubjectsCollectionId();
            Map<String, Object> m = new HashMap<>();
            m.put("sortOrder", sortOrder);
            if (patchDocument(col, documentId, m)) {
                return new OperationResult<>(true, "ok");
            }
            return new OperationResult<>(false, lastDatabaseWriteError);
        } catch (Exception e) {
            return new OperationResult<>(false, e.getMessage());
        }
    }

    public OperationResult<Void> patchLessonSubject(String documentId, String name, String colorHex, String details) {
        try {
            lastDatabaseWriteError = "";
            if (documentId == null || documentId.isEmpty()) {
                return new OperationResult<>(false, "معرف الموضوع فارغ");
            }
            String col = lessonSubjectsCollectionId();
            Map<String, Object> core = new HashMap<>();
            core.put("name", name != null ? name.trim() : "");
            core.put("colorHex", colorHex != null && !colorHex.isEmpty() ? colorHex : "#FFFFFF");
            if (!patchDocument(col, documentId, core)) {
                return new OperationResult<>(false, lastDatabaseWriteError != null ? lastDatabaseWriteError : "فشل التحديث");
            }
            String det = details != null ? details.trim() : "";
            Map<String, Object> detOnly = new HashMap<>();
            detOnly.put("details", det);
            if (!patchDocument(col, documentId, detOnly, false)) {
                if (!errorIndicatesUnknownDetailsAttribute(lastDatabaseWriteError)) {
                    return new OperationResult<>(false, lastDatabaseWriteError != null ? lastDatabaseWriteError : "فشل التحديث");
                }
                Log.d(TAG, "patchLessonSubject: no \"details\" on lesson_subjects — name/color saved; add attribute in Appwrite for notes");
            }
            return new OperationResult<>(true, "ok");
        } catch (Exception e) {
            return new OperationResult<>(false, e.getMessage());
        }
    }

    /**
     * يحذف جميع أحداث الموضوع ثم مستند الموضوع.
     */
    public OperationResult<Void> deleteLessonSubjectCascade(String subjectId) {
        try {
            if (subjectId == null || subjectId.isEmpty()) {
                return new OperationResult<>(false, "معرف الموضوع فارغ");
            }
            OperationResult<ArrayList<SubjectActivityEntry>> acts = listSubjectActivities(subjectId);
            if (acts.success && acts.data != null) {
                for (SubjectActivityEntry e : acts.data) {
                    if (e.id != null && !e.id.isEmpty()) {
                        deleteSubjectActivity(e.id);
                    }
                }
            }
            String col = lessonSubjectsCollectionId();
            return deleteData("lesson_subjects", subjectId, col);
        } catch (Exception e) {
            return new OperationResult<>(false, e.getMessage());
        }
    }

    public OperationResult<ArrayList<SubjectActivityEntry>> listSubjectActivities(String subjectId) {
        try {
            if (subjectId == null || subjectId.isEmpty()) {
                return new OperationResult<>(false, "subjectId فارغ");
            }
            String col = subjectActivitiesCollectionId();
            if (!tableExists("subject_activities", col)) {
                Log.w(TAG, "listSubjectActivities: tableExists=false for " + col);
            }
            List<String> q = new ArrayList<>();
            q.add(queryEqualStringField("subjectId", subjectId));
            OperationResult<String> raw = httpGetDocumentsJson(col, q);
            boolean filterSubjectLocally = false;
            if (!raw.success || raw.data == null) {
                Log.e(TAG, "listSubjectActivities query failed: " + raw.message + " — إعادة المحاولة بدون استعلام");
                raw = httpGetDocumentsJson(col, Collections.emptyList());
                filterSubjectLocally = true;
            }
            if (!raw.success || raw.data == null) {
                return new OperationResult<>(false, raw.message != null ? raw.message : "فشل الجلب");
            }
            JsonObject root = gson.fromJson(raw.data, JsonObject.class);
            ArrayList<SubjectActivityEntry> list = new ArrayList<>();
            if (root != null && root.has("documents") && root.get("documents").isJsonArray()) {
                for (JsonElement el : root.getAsJsonArray("documents")) {
                    if (el.isJsonObject()) {
                        SubjectActivityEntry e = parseSubjectActivity(el.getAsJsonObject());
                        if (!filterSubjectLocally || subjectId.equals(e.subjectId)) {
                            list.add(e);
                        }
                    }
                }
            }
            // الأحدث أولاً (وقت الإنشاء ثم معرف المستند تنازلياً)
            list.sort(Comparator
                    .<SubjectActivityEntry>comparingLong(a -> a.createdAtMs > 0 ? a.createdAtMs : 0L)
                    .reversed()
                    .thenComparing((a, b) -> b.id.compareTo(a.id)));
            return new OperationResult<>(true, "ok", list);
        } catch (Exception e) {
            return new OperationResult<>(false, e.getMessage());
        }
    }

    public OperationResult<SubjectActivityEntry> createSubjectActivity(
            String userId, String subjectId, String type, String title, String textContent, String fileId) {
        try {
            if (userId == null || subjectId == null || subjectId.isEmpty()) {
                return new OperationResult<>(false, "بيانات ناقصة");
            }
            ensureLessonstackCollections();
            String col = subjectActivitiesCollectionId();
            String docId = UUID.randomUUID().toString();
            Map<String, Object> data = new HashMap<>();
            data.put("userId", userId);
            data.put("subjectId", subjectId);
            data.put("type", type != null ? type : SubjectActivityEntry.TYPE_NOTE);
            data.put("title", title != null ? title : "");
            data.put("textContent", textContent != null ? textContent : "");
            data.put("fileId", fileId != null ? fileId : "");
            boolean ok = saveDocument("subject_activities", col, docId, data);
            if (!ok) {
                return new OperationResult<>(false, lastDatabaseWriteError != null ? lastDatabaseWriteError : "فشل الحفظ");
            }
            SubjectActivityEntry e = new SubjectActivityEntry();
            e.id = docId;
            e.userId = userId;
            e.subjectId = subjectId;
            e.type = (String) data.get("type");
            e.title = (String) data.get("title");
            e.textContent = (String) data.get("textContent");
            e.fileId = (String) data.get("fileId");
            e.createdAtMs = System.currentTimeMillis();
            return new OperationResult<>(true, "ok", e);
        } catch (Exception ex) {
            return new OperationResult<>(false, ex.getMessage());
        }
    }

    public OperationResult<Void> deleteSubjectActivity(String documentId) {
        return deleteData("subject_activities", documentId, subjectActivitiesCollectionId());
    }
}
