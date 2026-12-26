package ir.iroll.print;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;

/**
 * تنظیمات دستگاه (آدرس سرور، توکن، پرینتر، عرض کاغذ، رمز تنظیمات)
 */
public class Prefs {

    public static final String CONN_AUTO = "auto";
    public static final String CONN_COM = "com";
    public static final String CONN_USB = "usb";

    /** آدرس پیش‌فرض سرور آیرول */
    public static final String DEFAULT_SERVER = "https://i-roll.co";

    private final SharedPreferences sp;

    public Prefs(Context context) {
        sp = context.getApplicationContext().getSharedPreferences("iroll_print", Context.MODE_PRIVATE);
    }

    public String serverUrl() {
        return sp.getString("server_url", DEFAULT_SERVER);
    }

    public String token() {
        return sp.getString("token", "");
    }

    public String connection() {
        return sp.getString("connection", CONN_AUTO);
    }

    /** پورت سریال پرینتر داخلی، مثلاً /dev/ttyS1 (خالی = پیدا کردن خودکار) */
    public String comPort() {
        return sp.getString("com_port", "");
    }

    public int baudRate() {
        return sp.getInt("baud", 115200);
    }

    /** عرض چاپ به نقطه: ۸۰ میلی‌متر = ۵۷۶، ۵۸ میلی‌متر = ۳۸۴ */
    public int paperWidth() {
        return sp.getInt("paper_width", 576);
    }

    public boolean cutPaper() {
        return sp.getBoolean("cut", true);
    }

    public String pin() {
        return sp.getString("pin", "1234");
    }

    public boolean isConfigured() {
        return !serverUrl().isEmpty() && !token().isEmpty();
    }

    public void save(String serverUrl, String token, String connection, String comPort, int baud, int paperWidth, boolean cut) {
        String url = serverUrl.trim();
        if (url.isEmpty()) {
            url = DEFAULT_SERVER;
        }
        // اگر فقط دامنه وارد شد، https اضافه شود
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            url = "https://" + url;
        }
        while (url.endsWith("/")) {
            url = url.substring(0, url.length() - 1);
        }
        sp.edit()
                .putString("server_url", url)
                .putString("token", token.trim())
                .putString("connection", connection)
                .putString("com_port", comPort.trim())
                .putInt("baud", baud)
                .putInt("paper_width", paperWidth)
                .putBoolean("cut", cut)
                .apply();
    }

    public void setPin(String pin) {
        sp.edit().putString("pin", pin).apply();
    }

    public void setLastWorkingComPort(String port) {
        sp.edit().putString("last_com_port", port).apply();
    }

    public String lastWorkingComPort() {
        return sp.getString("last_com_port", "");
    }

    // --- کوپن‌هایی که چاپ شده‌اند ولی ثبت چاپ به سرور نرسیده (قطعی اینترنت) ---

    public synchronized JSONArray pendingPrinted() {
        try {
            return new JSONArray(sp.getString("pending_printed", "[]"));
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    public synchronized void addPendingPrinted(long couponId) {
        JSONArray list = pendingPrinted();
        list.put(couponId);
        sp.edit().putString("pending_printed", list.toString()).apply();
    }

    public synchronized void setPendingPrinted(JSONArray list) {
        sp.edit().putString("pending_printed", list.toString()).apply();
    }
}
