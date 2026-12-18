package ir.iroll.print;

import android.app.Activity;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.RadioButton;
import android.widget.Spinner;
import android.widget.TextView;

import com.csnprintersdk.csnio.csnbase.CSNCOMIO;

import org.json.JSONObject;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * تنظیمات: سرور و توکن (از پنل › دستگاه‌های چاپ کوپن)، اتصال پرینتر، عرض کاغذ، رمز
 */
public class SettingsActivity extends Activity {

    private static final String[] CONN_VALUES = {Prefs.CONN_AUTO, Prefs.CONN_COM, Prefs.CONN_USB};
    private static final String[] CONN_LABELS = {"خودکار (پیشنهادی)", "سریال داخلی (COM)", "USB"};
    private static final Integer[] BAUDS = {9600, 19200, 38400, 57600, 115200};

    private Prefs prefs;
    private PrinterManager printer;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());

    private EditText inputServer, inputToken, inputPort, inputPin;
    private Spinner spinConn, spinBaud;
    private RadioButton radio80, radio58;
    private CheckBox checkCut;
    private TextView txtResult, txtPorts;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);

        prefs = new Prefs(this);
        printer = new PrinterManager(this, prefs);

        inputServer = findViewById(R.id.inputServer);
        inputToken = findViewById(R.id.inputToken);
        inputPort = findViewById(R.id.inputPort);
        inputPin = findViewById(R.id.inputPin);
        spinConn = findViewById(R.id.spinConn);
        spinBaud = findViewById(R.id.spinBaud);
        radio80 = findViewById(R.id.radio80);
        radio58 = findViewById(R.id.radio58);
        checkCut = findViewById(R.id.checkCut);
        txtResult = findViewById(R.id.txtResult);
        txtPorts = findViewById(R.id.txtPorts);

        spinConn.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, CONN_LABELS));
        spinBaud.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, BAUDS));

        inputServer.setText(prefs.serverUrl());
        inputToken.setText(prefs.token());
        inputPort.setText(prefs.comPort());
        for (int i = 0; i < CONN_VALUES.length; i++) {
            if (CONN_VALUES[i].equals(prefs.connection())) {
                spinConn.setSelection(i);
            }
        }
        for (int i = 0; i < BAUDS.length; i++) {
            if (BAUDS[i] == prefs.baudRate()) {
                spinBaud.setSelection(i);
            }
        }
        radio80.setChecked(prefs.paperWidth() >= 576);
        radio58.setChecked(prefs.paperWidth() < 576);
        checkCut.setChecked(prefs.cutPaper());

        // پورت‌های سریال موجود روی دستگاه (برای راهنمایی)
        try {
            String[] ports = CSNCOMIO.enumPorts();
            txtPorts.setText(ports == null || ports.length == 0 ? "پورت سریالی پیدا نشد" : "پورت‌های سریال: " + android.text.TextUtils.join("، ", ports));
        } catch (Throwable e) {
            txtPorts.setText("");
        }

        findViewById(R.id.btnSave).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                save();
                show("ذخیره شد.", true);
            }
        });
        findViewById(R.id.btnTestServer).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                save();
                testServer();
            }
        });
        findViewById(R.id.btnTestPrint).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                save();
                testPrint();
            }
        });
        findViewById(R.id.btnBack).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                save();
                finish();
            }
        });
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        worker.execute(new Runnable() {
            @Override
            public void run() {
                printer.close();
            }
        });
        worker.shutdown();
    }

    private void save() {
        prefs.save(
                inputServer.getText().toString(),
                inputToken.getText().toString(),
                CONN_VALUES[spinConn.getSelectedItemPosition()],
                inputPort.getText().toString(),
                BAUDS[spinBaud.getSelectedItemPosition()],
                radio80.isChecked() ? 576 : 384,
                checkCut.isChecked());

        String pin = inputPin.getText().toString().trim();
        if (pin.length() >= 4) {
            prefs.setPin(pin);
            inputPin.setText("");
        }
        // تنظیمات اتصال عوض شده؛ اتصال قبلی بسته شود
        worker.execute(new Runnable() {
            @Override
            public void run() {
                printer.close();
            }
        });
    }

    private void testServer() {
        show("در حال اتصال به سرور...", true);
        worker.execute(new Runnable() {
            @Override
            public void run() {
                String msg;
                boolean ok;
                try {
                    JSONObject ping = new ApiClient(prefs).ping();
                    JSONObject d = ping.getJSONObject("device");
                    msg = "اتصال برقرار است ✓\nدستگاه: " + d.optString("name")
                            + ("null".equals(d.optString("brand")) || d.optString("brand").isEmpty() ? "" : "\nبرند: " + d.optString("brand"));
                    ok = true;
                } catch (Exception e) {
                    msg = e.getMessage();
                    ok = false;
                }
                post(msg, ok);
            }
        });
    }

    private void testPrint() {
        show("در حال اتصال به پرینتر...", true);
        worker.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    JSONObject t = new JSONObject();
                    t.put("footer", "iROLL");
                    t.put("brand", "برگه آزمایشی");
                    t.put("title", "تست چاپ دستگاه");
                    t.put("discount", "۲۰٪ تخفیف");
                    t.put("code", "TEST-1234");
                    t.put("min_purchase", "حداقل خرید: ۲۰۰٬۰۰۰ تومان");
                    t.put("expires", "این برگه آزمایشی است و اعتبار ندارد");
                    t.put("printed", new java.text.SimpleDateFormat("yyyy/MM/dd HH:mm", java.util.Locale.US).format(new java.util.Date()));
                    t.put("qr", "TEST-1234");

                    Bitmap bmp = new CouponRenderer(prefs.paperWidth()).render(t);
                    printer.connect();
                    printer.printTicket(bmp, t.optString("qr"));
                    post("چاپ تست انجام شد ✓ (" + printer.connectedName() + ")", true);
                } catch (PrinterManager.PrinterException e) {
                    post(e.getMessage(), false);
                } catch (Exception e) {
                    post("خطا: " + e.getMessage(), false);
                }
            }
        });
    }

    private void post(final String msg, final boolean ok) {
        ui.post(new Runnable() {
            @Override
            public void run() {
                show(msg, ok);
            }
        });
    }

    private void show(String msg, boolean ok) {
        txtResult.setText(msg);
        txtResult.setTextColor(getResources().getColor(ok ? R.color.ok : R.color.error));
    }
}
