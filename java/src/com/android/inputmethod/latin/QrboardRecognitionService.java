package com.android.inputmethod.latin;

import android.Manifest;
import android.annotation.TargetApi;
import android.content.AttributionSource;
import android.content.Context;
import android.content.ContextParams;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.RemoteException;
import android.speech.ModelDownloadListener;
import android.speech.RecognitionService;
import android.speech.RecognitionSupport;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.util.Log;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Android RecognitionService adapter. Third-party apps that use SpeechRecognizer can use
 * QRboard when it is selected as the system voice-recognition provider.
 */
public final class QrboardRecognitionService extends RecognitionService {
    private static final String TAG = "QR18Recognition";
    private QrboardVoice voice;
    private volatile Callback activeCallback;
    private boolean readySent;
    private boolean partialRequested;
    private String previousPreview = "";
    private boolean speechStarted;
    private boolean speechEnded;

    @Override
    public void onCreate() {
        super.onCreate();
        voice = new QrboardVoice(this, this::onVoiceState);
    }

    @Override
    protected void onStartListening(final Intent recognizerIntent, final Callback listener) {
        if (activeCallback != null || (voice != null && voice.active())) {
            sendError(listener, SpeechRecognizer.ERROR_RECOGNIZER_BUSY);
            return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            sendError(listener, SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS);
            return;
        }

        final String requestedTag = requestedLanguageTag(recognizerIntent);
        if (!isSupportedLanguageTag(requestedTag)) {
            sendError(listener, SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED);
            return;
        }

        activeCallback = listener;
        partialRequested = recognizerIntent != null && recognizerIntent.getBooleanExtra(
                RecognizerIntent.EXTRA_PARTIAL_RESULTS, false);
        previousPreview = "";
        readySent = false;
        speechStarted = false;
        speechEnded = false;

        try {
            Context audioContext = this;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                audioContext = createContext(new ContextParams.Builder()
                        .setNextAttributionSource(listener.getCallingAttributionSource())
                        .build());
            }

            if (voice == null) voice = new QrboardVoice(this, this::onVoiceState);
            voice.setAudioContext(audioContext);
            voice.setPreview(partialRequested ? this::sendPreview : null);
            Log.i(TAG, "Client uid=" + listener.getCallingUid() + " partial=" + partialRequested);

            final String language = QrboardVoice.resolveLanguage(
                    requestedTag, Locale.getDefault().getLanguage());
            Log.i(TAG, "Recognition requested, language=" + language);
            voice.start(language, this::sendResults, this::sendRecognitionFailure);
        } catch (Exception e) {
            Log.e(TAG, "Could not start recognition", e);
            activeCallback = null;
            sendError(listener, SpeechRecognizer.ERROR_SERVER);
        }
    }

    @Override
    protected void onStopListening(final Callback listener) {
        if (activeCallback == listener && voice != null) {
            Log.i(TAG, "Client stop");
            voice.finish();
        }
    }

    @Override
    protected void onCancel(final Callback listener) {
        if (activeCallback == listener) {
            activeCallback = null;
            Log.i(TAG, "Client cancel");
            if (voice != null) voice.cancel();
        }
    }

    @TargetApi(Build.VERSION_CODES.TIRAMISU)
    @Override
    public void onCheckRecognitionSupport(final Intent recognizerIntent,
            final SupportCallback callback) {
        sendRecognitionSupport(recognizerIntent, callback);
    }

    @TargetApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    @Override
    public void onCheckRecognitionSupport(final Intent recognizerIntent,
            final AttributionSource attributionSource, final SupportCallback callback) {
        sendRecognitionSupport(recognizerIntent, callback);
    }

    @TargetApi(Build.VERSION_CODES.TIRAMISU)
    @Override
    public void onTriggerModelDownload(final Intent recognizerIntent) {
        prepareRequestedModel(recognizerIntent);
    }

    @TargetApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    @Override
    public void onTriggerModelDownload(final Intent recognizerIntent,
            final AttributionSource attributionSource) {
        prepareRequestedModel(recognizerIntent);
    }

    @TargetApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    @Override
    public void onTriggerModelDownload(final Intent recognizerIntent,
            final AttributionSource attributionSource, final ModelDownloadListener listener) {
        prepareRequestedModel(recognizerIntent, listener);
    }

    @Override
    public void onDestroy() {
        if (voice != null) {
            voice.close();
            voice = null;
        }
        activeCallback = null;
        super.onDestroy();
    }

    private void onVoiceState(final QrboardVoice.State state) {
        final Callback callback = activeCallback;
        if (callback == null) return;

        if (state == QrboardVoice.State.RECORDING && !readySent) {
            readySent = true;
            try {
                callback.readyForSpeech(new Bundle());
            } catch (RemoteException e) {
                Log.w(TAG, "Recognition client disconnected before ready", e);
            }
        } else if (state == QrboardVoice.State.SPEAKING && !speechStarted) {
            speechStarted = true;
            try {
                callback.beginningOfSpeech();
            } catch (RemoteException e) {
                Log.w(TAG, "Recognition client disconnected at speech start", e);
            }
        }
    }

    private static Bundle wordsBundle(String text) {
        Bundle result = new Bundle();
        result.putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION,
                new ArrayList<>(Collections.singletonList(text)));
        return result;
    }

    private void sendPreview(String text) {
        Callback client = activeCallback;
        if (client == null || !partialRequested || !speechStarted || speechEnded
                || text.equals(previousPreview)) return;
        try {
            client.partialResults(wordsBundle(text));
            previousPreview = text;
            Log.i(TAG, "Partial callback sent length=" + text.length());
        } catch (RemoteException e) {
            Log.w(TAG, "Partial callback failed", e);
        }
    }

    private void sendResults(final String text) {
        final Callback callback = activeCallback;
        if (callback == null) return;
        sendPreview(text);
        activeCallback = null;
        if (readySent && !speechEnded) {
            speechEnded = true;
            try {
                callback.endOfSpeech();
                Log.i(TAG, "End callback sent");
            } catch (RemoteException e) {
                Log.w(TAG, "End callback failed", e);
            }
        }
        try {
            callback.results(wordsBundle(text));
            Log.i(TAG, "Final callback sent length=" + text.length()
                    + " testMatch=" + "проверка поиска".equalsIgnoreCase(text.trim()));
        } catch (RemoteException e) {
            Log.w(TAG, "Final callback failed", e);
        }
    }

    private void sendRecognitionFailure(final String message) {
        Log.w(TAG, message);
        final Callback callback = activeCallback;
        activeCallback = null;
        if (callback == null) return;
        int code = SpeechRecognizer.ERROR_SERVER;
        if (message != null) {
            if (message.contains("не распознана")) code = SpeechRecognizer.ERROR_NO_MATCH;
            else if (message.contains("занят")) code = SpeechRecognizer.ERROR_RECOGNIZER_BUSY;
            else if (message.contains("AudioRecord") || message.contains("PCM"))
                code = SpeechRecognizer.ERROR_AUDIO;
        }
        sendError(callback, code);
    }

    @TargetApi(Build.VERSION_CODES.TIRAMISU)
    private void sendRecognitionSupport(final Intent intent, final SupportCallback callback) {
        final List<String> installed = new ArrayList<>();
        final List<String> supported = new ArrayList<>();
        final String requestedTag = requestedLanguageTag(intent);
        final List<String> languages = new ArrayList<>();

        if (requestedTag == null || requestedTag.trim().isEmpty()) {
            languages.add("ru");
            languages.add("en");
        } else if (isSupportedLanguageTag(requestedTag)) {
            languages.add(QrboardVoice.resolveLanguage(requestedTag, "ru"));
        }

        for (String language : languages) {
            final String bcp47 = "ru".equals(language) ? "ru-RU" : "en-US";
            if (QrboardVoice.isModelAvailable(this, language)) installed.add(bcp47);
            else supported.add(bcp47);
        }

        final RecognitionSupport support = new RecognitionSupport.Builder()
                .setInstalledOnDeviceLanguages(installed)
                .setSupportedOnDeviceLanguages(supported)
                .setPendingOnDeviceLanguages(Collections.emptyList())
                .setOnlineLanguages(Collections.emptyList())
                .build();
        callback.onSupportResult(support);
    }

    private void prepareRequestedModel(final Intent intent) {
        final String requestedTag = requestedLanguageTag(intent);
        if (!isSupportedLanguageTag(requestedTag)) return;
        final String language = QrboardVoice.resolveLanguage(
                requestedTag, Locale.getDefault().getLanguage());
        if (voice == null) voice = new QrboardVoice(this, this::onVoiceState);
        voice.prepareModel(language, ready -> { }, error ->
                Log.w(TAG, "Model download failed: " + error));
    }

    @TargetApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private void prepareRequestedModel(final Intent intent, final ModelDownloadListener listener) {
        final String requestedTag = requestedLanguageTag(intent);
        if (!isSupportedLanguageTag(requestedTag)) {
            if (listener != null) listener.onError(SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED);
            return;
        }

        final String language = QrboardVoice.resolveLanguage(
                requestedTag, Locale.getDefault().getLanguage());
        if (voice == null) voice = new QrboardVoice(this, this::onVoiceState);

        voice.prepareModel(language, ready -> {
            if (listener != null) listener.onSuccess();
        }, error -> {
            Log.w(TAG, "Model download failed: " + error);
            if (listener != null) {
                final int code = error != null && error.contains("занят")
                        ? SpeechRecognizer.ERROR_RECOGNIZER_BUSY
                        : SpeechRecognizer.ERROR_NETWORK;
                listener.onError(code);
            }
        });
    }

    private static String requestedLanguageTag(final Intent intent) {
        if (intent == null) return null;
        String tag = intent.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE);
        if (tag == null || tag.trim().isEmpty()) {
            tag = intent.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE);
        }
        return tag;
    }

    private static boolean isSupportedLanguageTag(final String tag) {
        if (tag == null || tag.trim().isEmpty()) return true;
        final String language = Locale.forLanguageTag(tag.replace('_', '-')).getLanguage();
        return "ru".equalsIgnoreCase(language) || "en".equalsIgnoreCase(language);
    }

    private void sendError(final Callback callback, final int error) {
        try {
            callback.error(error);
        } catch (RemoteException e) {
            Log.w(TAG, "Could not send recognition error", e);
        }
    }
}
