package ir.iroll.print;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * کشیدن کوپن به شکل تصویر سیاه‌وسفید (عرض کاغذ رول)
 *
 * چرا تصویر؟ دستورهای متنی پرینتر حروف فارسی را به هم نمی‌چسبانند و راست‌به‌چپ نمی‌نویسند؛
 * موتور متن اندروید فارسی را درست می‌چیند و ما تصویر آماده را چاپ می‌کنیم.
 */
public class CouponRenderer {

    private final int width;
    private final float scale;

    public CouponRenderer(int paperWidth) {
        this.width = paperWidth;
        this.scale = paperWidth / 576f;
    }

    private float px(float v) {
        return v * scale;
    }

    private TextPaint paint(float size, boolean bold) {
        TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(Color.BLACK);
        p.setTextSize(px(size));
        p.setTypeface(Typeface.create(Typeface.SANS_SERIF, bold ? Typeface.BOLD : Typeface.NORMAL));
        return p;
    }

    @SuppressWarnings("deprecation")
    private StaticLayout layout(String text, TextPaint paint, int w) {
        return new StaticLayout(text, paint, w, Layout.Alignment.ALIGN_CENTER, 1.15f, 0f, false);
    }

    /** یک ردیف از محتوای کوپن (متن یا خط‌چین) */
    private static class Block {
        StaticLayout layout;
        float gapBefore;
        boolean separator;
        boolean boxed;
    }

    public Bitmap render(JSONObject t) {
        int margin = (int) px(24);
        int inner = width - margin * 2;
        List<Block> blocks = new ArrayList<>();

        addText(blocks, t.optString("footer", "iROLL"), paint(26, true), inner, 0, false);
        if (!t.optString("brand").isEmpty() && !"null".equals(t.optString("brand"))) {
            addText(blocks, t.optString("brand"), paint(24, false), inner, px(4), false);
        }
        addSeparator(blocks, px(14));
        addText(blocks, t.optString("title"), paint(28, true), inner, px(14), false);
        addText(blocks, t.optString("discount"), paint(58, true), inner, px(10), false);

        // کد کوپن در کادر
        addText(blocks, "کد کوپن", paint(22, false), inner, px(18), false);
        TextPaint codePaint = paint(46, true);
        codePaint.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        codePaint.setLetterSpacing(0.06f);
        addText(blocks, t.optString("code"), codePaint, inner - (int) px(40), px(6), true);

        // شرایط
        float gap = px(16);
        for (String key : new String[]{"min_purchase", "max_discount", "channel", "expires"}) {
            String v = t.optString(key, "");
            if (!v.isEmpty() && !"null".equals(v)) {
                addText(blocks, v, paint(24, "expires".equals(key)), inner, gap, false);
                gap = px(4);
            }
        }

        addSeparator(blocks, px(16));
        String customer = t.optString("customer", "");
        if (!customer.isEmpty() && !"null".equals(customer)) {
            addText(blocks, "مشتری: \u2066" + customer + "\u2069", paint(20, false), inner, px(10), false);
        }
        addText(blocks, "زمان چاپ: \u2066" + t.optString("printed") + "\u2069", paint(20, false), inner, px(4), false);
        addText(blocks, "برای استفاده، این برگه یا کد را به فروشنده نشان دهید", paint(20, false), inner, px(10), false);

        // اندازه نهایی
        float height = px(16);
        for (Block b : blocks) {
            height += b.gapBefore + (b.separator ? px(4) : b.layout.getHeight() + (b.boxed ? px(28) : 0));
        }
        height += px(16);

        Bitmap bmp = Bitmap.createBitmap(width, (int) Math.ceil(height), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bmp);
        canvas.drawColor(Color.WHITE);

        Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
        line.setColor(Color.BLACK);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(px(3));

        float y = px(16);
        for (Block b : blocks) {
            y += b.gapBefore;
            if (b.separator) {
                Paint dash = new Paint(line);
                dash.setPathEffect(new DashPathEffect(new float[]{px(12), px(8)}, 0));
                canvas.drawLine(margin, y + px(2), width - margin, y + px(2), dash);
                y += px(4);
                continue;
            }
            if (b.boxed) {
                float h = b.layout.getHeight() + px(28);
                RectF box = new RectF(margin, y, width - margin, y + h);
                canvas.drawRoundRect(box, px(14), px(14), line);
                canvas.save();
                canvas.translate((width - b.layout.getWidth()) / 2f, y + px(14));
                b.layout.draw(canvas);
                canvas.restore();
                y += h;
            } else {
                canvas.save();
                canvas.translate(margin, y);
                b.layout.draw(canvas);
                canvas.restore();
                y += b.layout.getHeight();
            }
        }

        return bmp;
    }

    private void addText(List<Block> blocks, String text, TextPaint paint, int w, float gapBefore, boolean boxed) {
        if (text == null || text.isEmpty()) {
            return;
        }
        Block b = new Block();
        b.layout = layout(text, paint, w);
        b.gapBefore = gapBefore;
        b.boxed = boxed;
        blocks.add(b);
    }

    private void addSeparator(List<Block> blocks, float gapBefore) {
        Block b = new Block();
        b.separator = true;
        b.gapBefore = gapBefore;
        blocks.add(b);
    }
}
