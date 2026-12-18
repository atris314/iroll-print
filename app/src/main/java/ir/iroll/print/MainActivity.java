package ir.iroll.print;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * صفحه اصلی: وارد کردن کد کوپن ← دریافت از سرور ← چاپ روی رول ← ثبت چاپ در سرور
 */
public class MainActivity extends Activity {

    private Prefs prefs;
    private ApiClient api;
    private PrinterManager printer;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());

    private EditText inputCode, inputMobile;
    private View mobileRow;
    private Button btnPrint;
    private TextView txtMessage, txtStatus, txtDevice;
    private ImageView imgPreview;

    private final Runnable resetRunnable = new Runnable() {
        @Override
        public void run() {
            resetForm();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setContentView(R.layout.activity_main);

        prefs = new Prefs(this);
        api = new ApiClient(prefs);
        printer = new PrinterManager(this, prefs);

        inputCode = findViewById(R.id.inputCode);
        inputMobile = findViewById(R.id.inputMobile);
        mobileRow = findViewById(R.id.mobileRow);
        btnPrint = findViewById(R.id.btnPrint);
        txtMessage = findViewById(R.id.txtMessage);
        txtStatus = findViewById(R.id.txtStatus);
        txtDevice = findViewById(R.id.txtDevice);
        imgPreview = findViewById(R.id.imgPreview);

        inputCode.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        inputCode.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_DONE || actionId == EditorInfo.IME_ACTION_GO) {
                    startPrint();
                    return true;
                }
                return false;
            }
        });

        btnPrint.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startPrint();
            }
        });

        findViewById(R.id.btnSettings).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                askPinThenOpenSettings();
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!prefs.isConfigured()) {
            showMessage("ابتدا در تنظیمات، آدرس سرور و توکن دستگاه را وارد کنید.", false);
        }
        refreshStatus();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        ui.removeCallbacksAndMessages(null);
        worker.execute(new Runnable() {
            @Override
            public void run() {
                printer.close();
            }
        });
        worker.shutdown();
    }

    /** اتصال سرور + پرینتر و ارسال چاپ‌های ثبت‌نشده قبلی */
    private void refreshStatus() {
        worker.execute(new Runnable() {
            @Override
            public void run() {
                String server;
                String device = "";
                try {
                    JSONObject ping = api.ping();
                    JSONObject d = ping.getJSONObject("device");
                    device = d.optString("name");
                    server = "سرور ✓";
                    flushPending();
                } catch (Exception e) {
                    server = "سرور ✗";
                }

                String printerText;
                try {
                    printer.connect();
                    printerText = "پرینتر ✓ (" + printer.connectedName() + ")";
                } catch (PrinterManager.PrinterException e) {
                    printerText = "پرینتر ✗";
                }

                final String status = server + "   ·   " + printerText;
                final String deviceName = device;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        txtStatus.setText(status);
                        txtDevice.setText(deviceName);
                    }
                });
            }
        });
    }

    private void startPrint() {
        final String code = inputCode.getText().toString().trim();
        final String mobile = inputMobile.getText().toString().trim();
        if (code.isEmpty()) {
            showMessage("کد کوپن را وارد کنید.", false);
            return;
        }

        ui.removeCallbacks(resetRunnable);
        setBusy(true);
        showMessage("در حال بررسی کوپن...", true);

        worker.execute(new Runnable() {
            @Override
            public void run() {
                printFlow(code, mobile);
            }
        });
    }

    /** اجرا در thread پس‌زمینه */
    private void printFlow(String code, String mobile) {
        JSONObject ticket;
        try {
            ticket = api.lookup(code, mobile);
        } catch (final ApiClient.ApiException e) {
            ui.post(new Runnable() {
                @Override
                public void run() {
                    setBusy(false);
                    if (e.needMobile()) {
                        mobileRow.setVisibility(View.VISIBLE);
                        inputMobile.requestFocus();
                    }
                    showMessage(e.getMessage(), false);
                }
            });
            return;
        }

        final Bitmap bitmap = new CouponRenderer(prefs.paperWidth()).render(ticket);
        ui.post(new Runnable() {
            @Override
            public void run() {
                imgPreview.setImageBitmap(bitmap);
                imgPreview.setVisibility(View.VISIBLE);
                showMessage("در حال چاپ...", true);
            }
        });

        try {
            printer.connect();
            printer.printTicket(bitmap, ticket.optString("qr"));
        } catch (final PrinterManager.PrinterException e) {
            ui.post(new Runnable() {
                @Override
                public void run() {
                    setBusy(false);
                    showMessage(e.getMessage(), false);
                }
            });
            return;
        }

        // چاپ موفق ← ثبت در سرور (با تکرار؛ اگر نشد بعداً فرستاده می‌شود)
        long couponId = ticket.optLong("id");
        boolean saved = false;
        for (int i = 0; i < 3 && !saved; i++) {
            try {
                api.markPrinted(couponId);
                saved = true;
            } catch (ApiClient.ApiException e) {
                if (e.status == 409 || e.status == 404) {
                    saved = true; // قبلاً ثبت شده
                } else {
                    sleep(1500);
                }
            }
        }
        if (!saved) {
            prefs.addPendingPrinted(couponId);
        }

        final boolean savedFinal = saved;
        ui.post(new Runnable() {
            @Override
            public void run() {
                setBusy(false);
                showMessage(savedFinal ? "کوپن چاپ شد. برگه را بردارید." : "کوپن چاپ شد؛ ثبت آن بعد از وصل شدن اینترنت انجام می‌شود.", true);
                ui.postDelayed(resetRunnable, 8000);
            }
        });
    }

    /** ارسال چاپ‌هایی که قبلاً به‌خاطر قطعی اینترنت ثبت نشده‌اند */
    private void flushPending() {
        JSONArray pending = prefs.pendingPrinted();
        if (pending.length() == 0) {
            return;
        }
        JSONArray left = new JSONArray();
        for (int i = 0; i < pending.length(); i++) {
            long id = pending.optLong(i);
            try {
                api.markPrinted(id);
            } catch (ApiClient.ApiException e) {
                if (e.status != 409 && e.status != 404) {
                    left.put(id);
                }
            }
        }
        prefs.setPendingPrinted(left);
    }

    private void resetForm() {
        inputCode.setText("");
        inputMobile.setText("");
        mobileRow.setVisibility(View.GONE);
        imgPreview.setVisibility(View.GONE);
        txtMessage.setText(R.string.hint_enter_code);
        txtMessage.setTextColor(getResources().getColor(R.color.muted));
        inputCode.requestFocus();
    }

    private void setBusy(boolean busy) {
        btnPrint.setEnabled(!busy);
        btnPrint.setText(busy ? R.string.printing : R.string.print);
    }

    private void showMessage(String text, boolean ok) {
        txtMessage.setText(text);
        txtMessage.setTextColor(getResources().getColor(ok ? R.color.ok : R.color.error));
    }

    private void askPinThenOpenSettings() {
        final EditText pin = new EditText(this);
        pin.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        pin.setHint("رمز تنظیمات");
        new AlertDialog.Builder(this)
                .setTitle("تنظیمات دستگاه")
                .setView(pin)
                .setPositiveButton("ورود", (d, w) -> {
                    if (pin.getText().toString().equals(prefs.pin())) {
                        worker.execute(new Runnable() {
                            @Override
                            public void run() {
                                printer.close(); // آزاد کردن پورت برای چاپ تست در تنظیمات
                            }
                        });
                        startActivity(new Intent(MainActivity.this, SettingsActivity.class));
                    } else {
                        showMessage("رمز اشتباه است.", false);
                    }
                })
                .setNegativeButton("انصراف", null)
                .show();
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
        }
    }
}
