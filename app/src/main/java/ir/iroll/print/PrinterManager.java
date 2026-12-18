package ir.iroll.print;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.os.Build;

import com.csnprintersdk.csnio.CSNPOS;
import com.csnprintersdk.csnio.csnbase.CSNCOMIO;
import com.csnprintersdk.csnio.csnbase.CSNIO;
import com.csnprintersdk.csnio.csnbase.CSNUSBIO;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * اتصال و چاپ با SDK پرینتر رول (CSNPrinterSDK)
 *
 * روند SDK: باز کردن پورت (سریال داخلی یا USB) ← CSNPOS.Set(io) ← بررسی وضعیت ← چاپ ← برش
 * همه متدها در thread پس‌زمینه صدا زده شوند.
 */
public class PrinterManager {

    public static class PrinterException extends Exception {
        public PrinterException(String message) {
            super(message);
        }
    }

    private static final String ACTION_USB_PERMISSION = "ir.iroll.print.USB_PERMISSION";

    // پورت‌های رایج پرینتر داخلی دستگاه‌های POS اندرویدی (اول این‌ها امتحان می‌شوند)
    private static final String[] COMMON_PORTS = {"/dev/ttyS1", "/dev/ttyS3", "/dev/ttyS4", "/dev/ttyS2", "/dev/ttyS0", "/dev/ttyMT1", "/dev/ttyHSL1"};

    private final Context context;
    private final Prefs prefs;
    private final CSNPOS pos = new CSNPOS();
    private CSNIO io;
    private String connectedName = "";

    public PrinterManager(Context context, Prefs prefs) {
        this.context = context.getApplicationContext();
        this.prefs = prefs;
    }

    public synchronized boolean isConnected() {
        return io != null && io.IsOpened();
    }

    public synchronized String connectedName() {
        return connectedName;
    }

    public synchronized void close() {
        if (io instanceof CSNCOMIO) {
            ((CSNCOMIO) io).Close();
        } else if (io instanceof CSNUSBIO) {
            ((CSNUSBIO) io).Close();
        }
        io = null;
        connectedName = "";
    }

    /**
     * اتصال به پرینتر طبق تنظیمات (خودکار: اول سریال داخلی، بعد USB)
     */
    public synchronized void connect() throws PrinterException {
        if (isConnected()) {
            return;
        }
        close();

        String mode = prefs.connection();
        if (Prefs.CONN_COM.equals(mode) || Prefs.CONN_AUTO.equals(mode)) {
            if (connectCom()) {
                return;
            }
        }
        if (Prefs.CONN_USB.equals(mode) || Prefs.CONN_AUTO.equals(mode)) {
            if (connectUsb()) {
                return;
            }
        }

        throw new PrinterException("پرینتر پیدا نشد. در تنظیمات نوع اتصال، پورت و سرعت (baud) را بررسی کنید.");
    }

    private boolean connectCom() {
        List<String> ports = new ArrayList<>();
        addPort(ports, prefs.comPort());
        addPort(ports, prefs.lastWorkingComPort());
        for (String p : COMMON_PORTS) {
            addPort(ports, p);
        }
        try {
            String[] found = CSNCOMIO.enumPorts();
            if (found != null) {
                for (String p : found) {
                    addPort(ports, p);
                }
            }
        } catch (Throwable ignored) {
        }

        for (String port : ports) {
            if (!new java.io.File(port).exists()) {
                continue;
            }
            CSNCOMIO com = new CSNCOMIO();
            try {
                // پارامترها مثل دموی سازنده: (پورت، baud، 1، 8، 0، 0، 0)
                if (com.Open(port, prefs.baudRate(), 1, 8, 0, 0, 0)) {
                    pos.Set(com);
                    // پرینتر واقعی به درخواست وضعیت جواب می‌دهد؛ پورت اشتباه جواب نمی‌دهد
                    byte[] status = new byte[1];
                    if (pos.POS_RTQueryStatus(status, 1, 800, 1)) {
                        io = com;
                        connectedName = "سریال " + port;
                        prefs.setLastWorkingComPort(port);
                        return true;
                    }
                    com.Close();
                }
            } catch (Throwable ignored) {
                try {
                    com.Close();
                } catch (Throwable ignored2) {
                }
            }
        }
        return false;
    }

    private static void addPort(List<String> ports, String port) {
        if (port != null && !port.trim().isEmpty() && !ports.contains(port.trim())) {
            ports.add(port.trim());
        }
    }

    private boolean connectUsb() {
        UsbManager manager = (UsbManager) context.getSystemService(Context.USB_SERVICE);
        if (manager == null) {
            return false;
        }

        for (UsbDevice device : manager.getDeviceList().values()) {
            if (!isPrinterLike(device)) {
                continue;
            }
            if (!manager.hasPermission(device) && !requestUsbPermission(manager, device)) {
                continue;
            }
            CSNUSBIO usb = new CSNUSBIO();
            try {
                if (usb.Open(manager, device, context)) {
                    pos.Set(usb);
                    io = usb;
                    connectedName = "USB " + device.getVendorId() + ":" + device.getProductId();
                    return true;
                }
            } catch (Throwable ignored) {
            }
        }
        return false;
    }

    /** دستگاه USB با کلاس پرینتر (7) یا کلاس سازنده (255) */
    private static boolean isPrinterLike(UsbDevice device) {
        for (int i = 0; i < device.getInterfaceCount(); i++) {
            int cls = device.getInterface(i).getInterfaceClass();
            if (cls == 7 || cls == 255) {
                return true;
            }
        }
        return false;
    }

    /** درخواست اجازه USB و انتظار تا ۳۰ ثانیه برای جواب کاربر */
    private boolean requestUsbPermission(UsbManager manager, UsbDevice device) {
        final CountDownLatch latch = new CountDownLatch(1);
        final boolean[] granted = {false};

        BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent intent) {
                granted[0] = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false);
                latch.countDown();
            }
        };

        IntentFilter filter = new IntentFilter(ACTION_USB_PERMISSION);
        if (Build.VERSION.SDK_INT >= 33) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            context.registerReceiver(receiver, filter);
        }

        int flags = Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0;
        Intent intent = new Intent(ACTION_USB_PERMISSION).setPackage(context.getPackageName());
        manager.requestPermission(device, PendingIntent.getBroadcast(context, 0, intent, flags));

        try {
            latch.await(30, TimeUnit.SECONDS);
        } catch (InterruptedException ignored) {
        } finally {
            try {
                context.unregisterReceiver(receiver);
            } catch (Exception ignored) {
            }
        }
        return granted[0];
    }

    /**
     * بررسی وضعیت قبل از چاپ (مثل دموی سازنده): کاتر، هد، در، کاغذ
     */
    public synchronized void checkReady() throws PrinterException {
        if (!isConnected()) {
            throw new PrinterException("پرینتر وصل نیست.");
        }
        byte[] status = new byte[1];

        if (!pos.POS_RTQueryStatus(status, 3, 1000, 2)) {
            close();
            throw new PrinterException("پرینتر جواب نمی‌دهد؛ اتصال را بررسی کنید.");
        }
        if ((status[0] & 0x08) == 0x08) {
            throw new PrinterException("کاتر پرینتر گیر کرده است.");
        }
        if ((status[0] & 0x40) == 0x40) {
            throw new PrinterException("هد پرینتر داغ شده؛ چند دقیقه صبر کنید.");
        }

        if (!pos.POS_RTQueryStatus(status, 2, 1000, 2)) {
            throw new PrinterException("وضعیت پرینتر خوانده نشد.");
        }
        if ((status[0] & 0x04) == 0x04) {
            throw new PrinterException("در پرینتر باز است.");
        }
        if ((status[0] & 0x20) == 0x20) {
            throw new PrinterException("کاغذ پرینتر تمام شده است.");
        }
    }

    /**
     * چاپ کوپن: تصویر کوپن (متن فارسی) + QR کد + برش
     */
    public synchronized void printTicket(Bitmap ticket, String qrData) throws PrinterException {
        checkReady();

        int width = prefs.paperWidth();
        boolean ok = pos.POS_Reset();
        // nBinaryAlgorithm=1: آستانه میانگین، برای متن واضح‌تر است
        ok &= pos.POS_PrintPicture(ticket, width, 1, 0);

        if (qrData != null && !qrData.isEmpty()) {
            pos.POS_S_Align(1);
            pos.POS_S_SetQRcode(qrData, width >= 576 ? 8 : 6, 0, 3);
            pos.POS_S_Align(0);
        }

        pos.POS_FeedLine();
        pos.POS_FeedLine();
        pos.POS_FeedLine();
        pos.POS_FeedLine();
        if (prefs.cutPaper()) {
            pos.POS_FullCutPaper();
        }

        if (!ok) {
            close();
            throw new PrinterException("ارسال اطلاعات به پرینتر ناموفق بود؛ دوباره امتحان کنید.");
        }

        // بعد از چاپ: اگر وسط چاپ کاغذ تمام شده باشد، کوپن ناقص است
        byte[] status = new byte[1];
        try {
            Thread.sleep(400);
        } catch (InterruptedException ignored) {
        }
        if (pos.POS_RTQueryStatus(status, 2, 1500, 2) && (status[0] & 0x20) == 0x20) {
            throw new PrinterException("کاغذ وسط چاپ تمام شد؛ کاغذ بگذارید و دوباره چاپ کنید.");
        }
    }
}
