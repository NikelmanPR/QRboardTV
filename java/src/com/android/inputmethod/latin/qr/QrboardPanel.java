package com.android.inputmethod.latin.qr;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** QR pairing panel embedded directly into the QRboard input-method window. */
public final class QrboardPanel extends LinearLayout {
    private static final int DEFAULT_QR_SIZE_DP = 116;
    private static final int MIN_QR_SIZE_DP = 64;
    private static final ExecutorService QR_EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        final Thread thread = new Thread(r, "QRboard-QR-Generator");
        thread.setDaemon(true);
        return thread;
    });

    private final ImageView mQrImage;
    private final TextView mTitle;
    private final TextView mStatus;
    private String mRequestedUrl;
    private int mGeneration;
    private boolean mQrReady;

    public QrboardPanel(final Context context, final android.util.AttributeSet attrs) {
        super(context, attrs);
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER);
        setPadding(dp(4), dp(4), dp(4), dp(4));
        setBackgroundColor(0xFF1B2833);
        setFocusable(false);
        setClipChildren(false);
        setClipToPadding(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);

        mTitle = new TextView(context);
        mTitle.setText("QRboard TV");
        mTitle.setTextColor(Color.WHITE);
        mTitle.setTextSize(14);
        mTitle.setGravity(Gravity.CENTER);
        mTitle.setIncludeFontPadding(false);
        addView(mTitle, new LayoutParams(LayoutParams.MATCH_PARENT, dp(22)));

        mQrImage = new ImageView(context);
        mQrImage.setScaleType(ImageView.ScaleType.FIT_CENTER);
        mQrImage.setBackgroundColor(Color.WHITE);
        addView(mQrImage, new LayoutParams(dp(DEFAULT_QR_SIZE_DP), dp(DEFAULT_QR_SIZE_DP)));

        mStatus = new TextView(context);
        mStatus.setText("Scan Me");
        mStatus.setTextColor(Color.WHITE);
        mStatus.setTextSize(12);
        mStatus.setGravity(Gravity.CENTER);
        mStatus.setSingleLine(true);
        mStatus.setIncludeFontPadding(false);
        mStatus.setPadding(0, 0, 0, 0);
        final LayoutParams statusParams = new LayoutParams(dp(DEFAULT_QR_SIZE_DP), dp(28));
        statusParams.topMargin = dp(3);
        addView(mStatus, statusParams);
        setStatus(false, "Scan Me");
    }

    /** Shrinks the QR image and caption when the selected keyboard layout has less height. */
    @Override
    protected void onMeasure(final int widthMeasureSpec, final int heightMeasureSpec) {
        final int heightMode = MeasureSpec.getMode(heightMeasureSpec);
        final int measuredLimit = MeasureSpec.getSize(heightMeasureSpec);
        if (heightMode != MeasureSpec.UNSPECIFIED && measuredLimit > 0) {
            final int fixedHeight = getPaddingTop() + getPaddingBottom()
                    + dp(22) + dp(28) + dp(3);
            final int availableQrHeight = Math.max(dp(MIN_QR_SIZE_DP), measuredLimit - fixedHeight);
            final int qrSize = Math.min(dp(DEFAULT_QR_SIZE_DP), availableQrHeight);
            final LayoutParams qrParams = (LayoutParams)mQrImage.getLayoutParams();
            if (qrParams.width != qrSize || qrParams.height != qrSize) {
                qrParams.width = qrSize;
                qrParams.height = qrSize;
                mQrImage.setLayoutParams(qrParams);
            }
            final LayoutParams statusParams = (LayoutParams)mStatus.getLayoutParams();
            if (statusParams.width != qrSize || statusParams.height != dp(28)) {
                statusParams.width = qrSize;
                statusParams.height = dp(28);
                mStatus.setLayoutParams(statusParams);
            }
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }

    public void setPanelWidth(final int widthPx) {
        final LayoutParams params = (LayoutParams)getLayoutParams();
        if (params != null && params.width != widthPx) {
            params.width = widthPx;
            setLayoutParams(params);
        }
    }

    public void showPairing(final String url) {
        if (url == null || url.isEmpty()) {
            showUnavailable("Нет Wi-Fi");
            return;
        }
        if (url.equals(mRequestedUrl)) {
            mQrImage.setVisibility(VISIBLE);
            if (!mQrReady) setStatus(false, "Подключение…");
            return;
        }

        mRequestedUrl = url;
        mQrReady = false;
        final int generation = ++mGeneration;
        final int qrSize = dp(DEFAULT_QR_SIZE_DP);
        mQrImage.setImageDrawable(null);
        mQrImage.setVisibility(VISIBLE);
        setStatus(false, "Подключение…");

        // ZXing encoding and bitmap pixel generation must not delay the first keyboard frame.
        QR_EXECUTOR.execute(() -> {
            final Bitmap bitmap;
            try {
                bitmap = QrCodeUtil.create(url, qrSize);
            } catch (Exception e) {
                post(() -> {
                    if (generation != mGeneration || !url.equals(mRequestedUrl)) return;
                    mQrImage.setImageDrawable(null);
                    setStatus(false, "Ошибка QR");
                    android.util.Log.e("QRboard", "QR generation failed", e);
                });
                return;
            }
            post(() -> {
                if (generation != mGeneration || !url.equals(mRequestedUrl)) return;
                mQrImage.setImageBitmap(bitmap);
                mQrReady = true;
                setStatus(false, "Scan Me");
            });
        });
    }

    public void setConnected(final boolean connected) {
        if (mRequestedUrl == null) return;
        if (connected) {
            setStatus(true, "Connected");
        } else if (mQrReady) {
            setStatus(false, "Scan Me");
        }
    }

    public void showUnavailable(final String message) {
        ++mGeneration;
        mRequestedUrl = null;
        mQrReady = false;
        mQrImage.setImageDrawable(null);
        mQrImage.setVisibility(GONE);
        setStatus(false, message);
    }

    private void setStatus(final boolean connected, final String text) {
        mStatus.setText(text);
        mStatus.setTextColor(Color.WHITE);
        mStatus.setBackground(roundRect(connected ? 0xFF176B3A : 0xFF344B5E, dp(10)));
    }

    /** Rounded status pill; the QR panel itself intentionally remains square. */
    private GradientDrawable roundRect(final int color, final int radius) {
        final GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(radius);
        return drawable;
    }

    private int dp(final int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
