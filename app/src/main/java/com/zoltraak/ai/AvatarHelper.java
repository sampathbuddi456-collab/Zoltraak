package com.zoltraak.ai;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.widget.ImageView;

import java.io.File;

/**
 * Renders circular profile pictures for AI 1 (Fern) and AI 2 (Frieren)
 * from Documents/Zoltraak_Save/, falling back to WhatsApp-style colored
 * initial badges if no custom gallery photo has been selected yet.
 */
public final class AvatarHelper {

    private AvatarHelper() {}

    public static void bindAvatar(ImageView target, File imageFile, String displayName, int bgColor) {
        if (target == null) return;
        Bitmap custom = loadCircularBitmap(imageFile, 128);
        if (custom != null) {
            target.setImageBitmap(custom);
            return;
        }
        target.setImageBitmap(createInitialBadge(displayName, bgColor, 128));
    }

    public static Bitmap loadCircularBitmap(File file, int sizePx) {
        if (file == null || !file.exists() || file.length() == 0) return null;
        try {
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), opts);

            int sample = 1;
            while ((opts.outWidth / sample) > sizePx * 2 && (opts.outHeight / sample) > sizePx * 2) {
                sample *= 2;
            }

            BitmapFactory.Options decodeOpts = new BitmapFactory.Options();
            decodeOpts.inSampleSize = sample;
            Bitmap raw = BitmapFactory.decodeFile(file.getAbsolutePath(), decodeOpts);
            if (raw == null) return null;

            Bitmap scaled = Bitmap.createScaledBitmap(raw, sizePx, sizePx, true);
            if (scaled != raw) raw.recycle();
            return cropCircle(scaled);
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static Bitmap createInitialBadge(String name, int bgColor, int sizePx) {
        Bitmap output = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(output);

        Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        bgPaint.setColor(bgColor);
        float radius = sizePx / 2f;
        canvas.drawCircle(radius, radius, radius, bgPaint);

        String initials = extractInitials(name);
        Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        textPaint.setColor(Color.WHITE);
        textPaint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setTextSize(sizePx * 0.40f);

        Paint.FontMetrics fm = textPaint.getFontMetrics();
        float textY = radius - (fm.ascent + fm.descent) / 2f;
        canvas.drawText(initials, radius, textY, textPaint);
        return output;
    }

    private static Bitmap cropCircle(Bitmap src) {
        int size = Math.min(src.getWidth(), src.getHeight());
        Bitmap output = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(output);

        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        Rect rect = new Rect(0, 0, size, size);
        float radius = size / 2f;

        canvas.drawCircle(radius, radius, radius, paint);
        paint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_IN));
        canvas.drawBitmap(src, rect, rect, paint);
        src.recycle();
        return output;
    }

    private static String extractInitials(String name) {
        if (name == null || name.trim().isEmpty()) return "AI";
        String[] parts = name.trim().split("\\s+");
        if (parts.length >= 2) {
            return ("" + parts[0].charAt(0) + parts[1].charAt(0)).toUpperCase();
        }
        String clean = parts[0];
        return clean.substring(0, Math.min(2, clean.length())).toUpperCase();
    }
}
