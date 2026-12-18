package ir.iroll.print;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.Charset;

/**
 * ارتباط با سرور iROLL (مسیرهای /device-api). همه متدها باید در thread پس‌زمینه صدا زده شوند.
 */
public class ApiClient {

    /** خطای قابل نمایش به کاربر (پیام فارسی از سرور یا خطای شبکه) */
    public static class ApiException extends Exception {
        public final int status;
        public final JSONObject body;

        public ApiException(String message, int status, JSONObject body) {
            super(message);
            this.status = status;
            this.body = body;
        }

        public boolean needMobile() {
            return body != null && body.optBoolean("need_mobile", false);
        }
    }

    private static final Charset UTF8 = Charset.forName("UTF-8");

    private final Prefs prefs;

    public ApiClient(Prefs prefs) {
        this.prefs = prefs;
    }

    public JSONObject ping() throws ApiException {
        return request("GET", "/device-api/ping", null);
    }

    /** پیدا کردن کوپن برای چاپ؛ موبایل فقط برای کدهای مشترک لازم است */
    public JSONObject lookup(String code, String mobile) throws ApiException {
        try {
            JSONObject body = new JSONObject();
            body.put("code", code);
            if (mobile != null && !mobile.trim().isEmpty()) {
                body.put("mobile", mobile.trim());
            }
            return request("POST", "/device-api/coupons/lookup", body).getJSONObject("ticket");
        } catch (org.json.JSONException e) {
            throw new ApiException("پاسخ نامعتبر از سرور", 0, null);
        }
    }

    /** بعد از چاپ موفق: ثبت «چاپ‌شده» تا کوپن دوباره چاپ نشود */
    public void markPrinted(long couponId) throws ApiException {
        request("POST", "/device-api/coupons/" + couponId + "/printed", new JSONObject());
    }

    private JSONObject request(String method, String path, JSONObject body) throws ApiException {
        if (!prefs.isConfigured()) {
            throw new ApiException("آدرس سرور و توکن دستگاه در تنظیمات وارد نشده است.", 0, null);
        }

        HttpURLConnection conn = null;
        try {
            URL url = new URL(prefs.serverUrl() + path);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod(method);
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(15000);
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("Authorization", "Bearer " + prefs.token());

            if (body != null) {
                byte[] bytes = body.toString().getBytes(UTF8);
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                conn.setFixedLengthStreamingMode(bytes.length);
                OutputStream out = conn.getOutputStream();
                out.write(bytes);
                out.close();
            }

            int status = conn.getResponseCode();
            InputStream in = status >= 400 ? conn.getErrorStream() : conn.getInputStream();
            String text = in == null ? "" : readAll(in);

            JSONObject json;
            try {
                json = new JSONObject(text);
            } catch (org.json.JSONException e) {
                throw new ApiException("پاسخ نامعتبر از سرور (کد " + status + "). آدرس سرور را بررسی کنید.", status, null);
            }

            if (status >= 400 || !json.optBoolean("ok", true)) {
                String message = json.optString("message", "خطای سرور (کد " + status + ")");
                throw new ApiException(message, status, json);
            }

            return json;
        } catch (IOException e) {
            throw new ApiException("ارتباط با سرور برقرار نشد؛ اینترنت دستگاه را بررسی کنید.", 0, null);
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private static String readAll(InputStream in) throws IOException {
        BufferedReader reader = new BufferedReader(new InputStreamReader(in, UTF8));
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = reader.readLine()) != null) {
            sb.append(line);
        }
        reader.close();
        return sb.toString();
    }
}
