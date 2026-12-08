package com.android.inputmethod.latin.qr;

import android.graphics.Bitmap;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.MultiFormatWriter;
import com.google.zxing.common.BitMatrix;

import java.util.EnumMap;
import java.util.Map;

final class QrCodeUtil {
    private QrCodeUtil() {}

    static Bitmap create(final String value, final int size) throws Exception {
        final Map<EncodeHintType, Object> hints = new EnumMap<>(EncodeHintType.class);
        hints.put(EncodeHintType.MARGIN, 4);
        hints.put(EncodeHintType.CHARACTER_SET, "UTF-8");
        final BitMatrix matrix = new MultiFormatWriter().encode(
                value, BarcodeFormat.QR_CODE, size, size, hints);
        final Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                bitmap.setPixel(x, y, matrix.get(x, y) ? 0xFF101820 : 0xFFFFFFFF);
            }
        }
        return bitmap;
    }
}
