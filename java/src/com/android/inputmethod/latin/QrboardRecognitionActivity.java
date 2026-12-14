package com.android.inputmethod.latin;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.speech.RecognizerIntent;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Locale;

/**
 * Activity adapter for apps that launch RecognizerIntent.ACTION_RECOGNIZE_SPEECH.
 * The recognized phrase is returned in RecognizerIntent.EXTRA_RESULTS.
 */
public final class QrboardRecognitionActivity extends Activity {
    private static final int REQUEST_AUDIO_PERMISSION = 701;
    private QrboardVoice voice;
    private TextView statusView;
    private boolean started;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        createContent();
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED) {
            startRecognition();
        } else {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},
                    REQUEST_AUDIO_PERMISSION);
        }
    }

    private void createContent() {
        final LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setPadding(32, 24, 32, 24);

        statusView = new TextView(this);
        statusView.setText("Подготовка голосового ввода…");
        statusView.setTextSize(22);
        statusView.setGravity(Gravity.CENTER);
        root.addView(statusView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        final Button done = new Button(this);
        done.setText("Завершить");
        done.setOnClickListener(v -> { if (voice != null) voice.finish(); });
        root.addView(done, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        final Button cancel = new Button(this);
        cancel.setText("Отмена");
        cancel.setOnClickListener(v -> cancelRecognition());
        root.addView(cancel, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        setContentView(root);
    }

    private void startRecognition() {
        if (started || isFinishing()) return;
        started = true;
        voice = new QrboardVoice(this, this::onVoiceState);

        final String requestedLanguage = getIntent() == null ? null
                : getIntent().getStringExtra(RecognizerIntent.EXTRA_LANGUAGE);
        final String preferredLanguage = getIntent() == null ? null
                : getIntent().getStringExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE);
        final String language = QrboardVoice.resolveLanguage(
                requestedLanguage != null ? requestedLanguage : preferredLanguage,
                Locale.getDefault().getLanguage());

        android.util.Log.i("QR18Recognition", "RecognizerIntent started, language=" + language);
        voice.start(language, this::returnResults, this::returnFailure);
    }

    private void onVoiceState(final QrboardVoice.State state) {
        if (statusView == null) return;
        switch (state) {
            case PREPARING:
                statusView.setText("Подключаю микрофон пульта…");
                break;
            case RECORDING:
                statusView.setText("Зажмите микрофон пульта и говорите");
                break;
            case SPEAKING:
                statusView.setText("Говорите…");
                break;
            case PROCESSING:
                statusView.setText("Распознаю фразу…");
                break;
            case SUCCESS:
                statusView.setText("Готово");
                break;
            case ERROR:
                statusView.setText("Не удалось распознать речь");
                break;
            case IDLE:
            default:
                statusView.setText("Голосовой ввод остановлен");
                break;
        }
    }

    private void returnResults(final String text) {
        final Intent data = new Intent();
        data.putStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS,
                new ArrayList<>(Collections.singletonList(text)));
        android.util.Log.i("QR18Recognition", "RecognizerIntent result, length=" + text.length());
        data.putExtra(RecognizerIntent.EXTRA_CONFIDENCE_SCORES, new float[] { -1f });
        data.putExtra(android.app.SearchManager.QUERY, text);
        setResult(RESULT_OK, data);
        finish();
    }

    private void returnFailure(final String message) {
        if (statusView != null) statusView.setText(message);
        setResult(RESULT_CANCELED);
        finish();
    }

    private void cancelRecognition() {
        if (voice != null) voice.cancel();
        setResult(RESULT_CANCELED);
        finish();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
            int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_AUDIO_PERMISSION) {
            if (grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                startRecognition();
            } else {
                setResult(RESULT_CANCELED);
                finish();
            }
        }
    }

    @Override
    public void onBackPressed() {
        cancelRecognition();
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (started && !isFinishing()) cancelRecognition();
    }

    @Override
    protected void onDestroy() {
        if (voice != null) {
            voice.close();
            voice = null;
        }
        super.onDestroy();
    }
}
