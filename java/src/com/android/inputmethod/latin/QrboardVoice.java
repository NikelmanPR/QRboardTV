package com.android.inputmethod.latin;

import android.content.Context;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import org.json.JSONObject;
import org.vosk.Model;
import org.vosk.Recognizer;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Offline Vosk dictation engine shared by the QRboard IME and Android recognition service.
 * Bundled models are extracted locally on first use, then reused in private storage.
 */
final class QrboardVoice {
    private static final String TAG = "QR18Voice";
    private static final int RATE = 16000;
    private static final long LIMIT_MS = 20000L;
    private static final long VAD_SILENCE_MS = 1800L;
    private static final long VAD_NO_SPEECH_TIMEOUT_MS = 8000L;
    private static final int VAD_RMS_THRESHOLD = 220;
    private static final int CHUNK_SAMPLES = 1600;
    private static final Object MODEL_LOCK = new Object();
    private static final java.util.concurrent.Semaphore AUDIO_LOCK =
            new java.util.concurrent.Semaphore(1);

    enum State {
        IDLE, PREPARING, RECORDING, SPEAKING, PROCESSING, SUCCESS, ERROR
    }

    private Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Consumer<State> stateListener;

    private Session current;
    private Consumer<String> preview;
    void setPreview(Consumer<String> listener) { preview = listener; }
    // A single decoder thread owns Vosk across IME, Activity and RecognitionService.
    private static final ExecutorService DECODER = Executors.newSingleThreadExecutor();
    private static Model model;
    private static volatile String modelName;
    private static final java.util.concurrent.atomic.AtomicBoolean warming =
            new java.util.concurrent.atomic.AtomicBoolean();

    void warmUp(String language) {
        final String name = modelNameForLanguage(language);
        if (name.equals(modelName) || !warming.compareAndSet(false, true)) return;
        DECODER.execute(() -> {
            try {
                ensureModel(name, new Session());
                Log.i(TAG, "Warm ready " + name);
            } catch (Exception | LinkageError e) {
                Log.w(TAG, "Warm load failed", e);
            } finally { warming.set(false); }
        });
    }

    private static final class Session {
        final java.util.concurrent.LinkedBlockingQueue<Integer> ends =
                new java.util.concurrent.LinkedBlockingQueue<>();
        volatile boolean stop;
        volatile boolean aborted;
        boolean readySent;
        Consumer<String> partial;
        volatile boolean keyDown, receiving, discard;
        volatile boolean cancelled;
    }

    QrboardVoice(Context context, Consumer<State> stateListener) {
        this.context = context;
        this.stateListener = stateListener;
    }

    boolean active() {
        return current != null;
    }

    void setAudioContext(Context audioContext) {
        if (!active() && audioContext != null) context = audioContext;
    }

    void finish() {
        final Session session = current;
        if (session != null) session.stop = true;
    }

    void cancel() {
        final Session session = current;
        if (session != null) {
            Log.i(TAG, "Session cancelled");
            session.cancelled = true;
        }
        current = null;
        setState(State.IDLE);
    }

    void close() {
        cancel();
        if (!worker.isShutdown()) {
            // The process retains at most one language until replacement or process exit.
            worker.shutdown();
        }
    }

    void start(String language, Consumer<String> result, Consumer<String> failure) {
        start(language, true, result, message -> {
            if (message.contains("AudioRecord")) {
                android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_LONG).show();
            }
            failure.accept(message);
        });
    }

    void start(String language, boolean autoStopOnSilence,
            Consumer<String> result, Consumer<String> failure) {
        if (active() || worker.isShutdown()) {
            failure.accept("Распознаватель уже занят");
            return;
        }

        final Session session = new Session();
        current = session;
        final Consumer<String> listener = preview;
        if (listener != null && autoStopOnSilence) {
            session.partial = words -> main.post(() -> {
                if (current == session && !session.cancelled && !session.aborted)
                    listener.accept(words);
            });
        }
        final String name = modelNameForLanguage(language);

        setState(State.PREPARING);
        Log.i(TAG, "Starting dictation. Model=" + name);

        worker.execute(() -> {
            String recognized = "";
            String error = null;
            try {
                // Capture immediately, including calls from SpeechRecognizer.
                if (!session.cancelled && !session.stop) {
                    recognized = recognize(session, autoStopOnSilence, name);
                }
            } catch (Exception | LinkageError e) {
                Log.e(TAG, "Offline dictation failed", e);
                error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }

            final String words = recognized == null ? "" : recognized.trim();
            final String errorText = error;
            main.post(() -> {
                if (current != session) return;
                current = null;
                if (session.cancelled) {
                    setState(State.IDLE);
                } else if (errorText != null) {
                    setState(State.ERROR);
                    failure.accept("Ошибка голосового ввода: " + errorText);
                } else if (words.isEmpty()) {
                    setState(State.ERROR);
                    failure.accept("Речь не распознана");
                } else {
                    setState(State.SUCCESS);
                    result.accept(words);
                }
            });
        });
    }

    static String resolveLanguage(String languageTag, String fallbackLanguage) {
        String tag = languageTag;
        if (tag == null || tag.trim().isEmpty()) tag = fallbackLanguage;
        if (tag == null || tag.trim().isEmpty()) tag = "ru";
        final String language = Locale.forLanguageTag(tag.replace('_', '-')).getLanguage();
        return "en".equalsIgnoreCase(language) ? "en" : "ru";
    }

    void prepareModel(String language, Consumer<Boolean> success, Consumer<String> failure) {
        if (active() || worker.isShutdown()) {
            failure.accept("Распознаватель уже занят");
            return;
        }

        final Session session = new Session();
        current = session;
        final String name = modelNameForLanguage(language);
        setState(State.PREPARING);

        DECODER.execute(() -> {
            String error = null;
            try {
                if (!session.cancelled) ensureModel(name, session);
            } catch (Exception | LinkageError e) {
                Log.e(TAG, "Vosk model preparation failed", e);
                error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
            final String errorText = error;
            main.post(() -> {
                if (current != session) return;
                current = null;
                if (session.cancelled) {
                    setState(State.IDLE);
                } else if (errorText != null) {
                    setState(State.ERROR);
                    failure.accept(errorText);
                } else {
                    setState(State.SUCCESS);
                    success.accept(true);
                }
            });
        });
    }

    static boolean isModelAvailable(Context context, String language) {
        final String name = modelNameForLanguage(language);
        try (InputStream ignored = context.getAssets().open(name + ".zip")) {
            return true;
        } catch (IOException ignored) {
            return false;
        }
    }

    static String modelNameForLanguage(String language) {
        return "ru".equalsIgnoreCase(language)
                ? "vosk-model-small-ru-0.22"
                : "vosk-model-small-en-us-0.15";
    }

    private void setState(State state) {
        final Runnable update = () -> {
            Log.i(TAG, "State=" + state);
            if (stateListener != null) stateListener.accept(state);
        };
        if (Looper.myLooper() == Looper.getMainLooper()) update.run();
        else main.post(update);
    }

    private void setState(Session session, State state) {
        main.post(() -> {
            if (current == session && !session.cancelled && stateListener != null) {
                Log.i(TAG, "State=" + state);
                stateListener.accept(state);
            }
        });
    }

    private void releaseModel() {
        synchronized (MODEL_LOCK) {
            if (model != null) {
                try {
                    model.close();
                } catch (Exception e) {
                    Log.w(TAG, "Model close failed", e);
                }
            }
            model = null;
            modelName = null;
        }
    }

    private void ensureModel(String name, Session session) throws Exception {
        synchronized (MODEL_LOCK) {
            if (session.cancelled) return;
            if (model != null && name.equals(modelName)) return;

            Log.i(TAG, "Loading model " + name);
            releaseModel();

            final long start = SystemClock.elapsedRealtime();
            final String path = installAsset(name, session);
            if (session.cancelled) return;
            Log.i(TAG, "Offline model ready " + name + " elapsedMs=" + (SystemClock.elapsedRealtime() - start));
            model = new Model(path);
            modelName = name;
            Log.i(TAG, "Vosk model loaded: " + path);
        }
    }

    private String installAsset(String name, Session session) throws IOException {
        final File root = new File(context.getNoBackupFilesDir(), "qrboard-offline-v1");
        final File models = new File(root, "models");
        final File target = new File(models, name);

        if (isModelDirectory(target)) return target.getAbsolutePath();
        if (!models.exists() && !models.mkdirs()) {
            throw new IOException("Не удалось создать каталог моделей");
        }
        if (session.cancelled) return target.getAbsolutePath();

        Log.i(TAG, "Extracting bundled model " + name);
        final File staging = new File(models, name + ".extracting");
        deleteRecursively(staging);
        if (!staging.mkdirs()) throw new IOException("Не удалось подготовить распаковку модели");

        try {
            unzipSafely(context.getAssets().open(name + ".zip"), staging, session);
            if (session.cancelled) return target.getAbsolutePath();

            final File candidate = findModelDirectory(staging, name);
            if (candidate == null) throw new IOException("В архиве отсутствуют файлы модели Vosk");

            deleteRecursively(target);
            if (!candidate.renameTo(target)) {
                throw new IOException("Не удалось переместить модель Vosk");
            }
            if (!isModelDirectory(target)) {
                deleteRecursively(target);
                throw new IOException("Модель распакована некорректно");
            }
            Log.i(TAG, "Vosk model installed: " + target.getAbsolutePath());
            return target.getAbsolutePath();
        } finally {
            deleteRecursively(staging);

        }
    }

    private static void unzipSafely(InputStream archive, File destination, Session session)
            throws IOException {
        final String destinationPath = destination.getCanonicalPath() + File.separator;
        try (ZipInputStream input = new ZipInputStream(
                new BufferedInputStream(archive))) {
            ZipEntry entry;
            byte[] buffer = new byte[64 * 1024];
            while (!session.cancelled && (entry = input.getNextEntry()) != null) {
                final String entryName = entry.getName().replace('\\', '/');
                if (entryName.startsWith("/") || entryName.contains("../")
                        || entryName.equals("..") || entryName.contains("/../")) {
                    throw new IOException("Недопустимый путь в архиве модели");
                }
                final File outputFile = new File(destination, entryName);
                final String outputPath = outputFile.getCanonicalPath();
                if (!outputPath.startsWith(destinationPath)) {
                    throw new IOException("Архив модели содержит выход за каталог распаковки");
                }
                if (entry.isDirectory()) {
                    if (!outputFile.exists() && !outputFile.mkdirs()) {
                        throw new IOException("Не удалось создать каталог модели");
                    }
                } else {
                    final File parent = outputFile.getParentFile();
                    if (parent != null && !parent.exists() && !parent.mkdirs()) {
                        throw new IOException("Не удалось создать каталог файла модели");
                    }
                    try (BufferedOutputStream output =
                                 new BufferedOutputStream(new FileOutputStream(outputFile))) {
                        int read;
                        while (!session.cancelled && (read = input.read(buffer)) != -1) {
                            output.write(buffer, 0, read);
                        }
                    }
                }
                if (session.cancelled) return;
                input.closeEntry();
            }
        }
    }

    private static File findModelDirectory(File staging, String name) {
        if (isModelDirectory(staging)) return staging;
        final File named = new File(staging, name);
        if (isModelDirectory(named)) return named;
        final File[] children = staging.listFiles();
        if (children != null) {
            for (File child : children) {
                if (child.isDirectory() && isModelDirectory(child)) return child;
            }
        }
        return null;
    }

    private static boolean isModelDirectory(File directory) {
        return directory != null
                && new File(directory, "am/final.mdl").isFile()
                && new File(directory, "conf/model.conf").isFile()
                && new File(directory, "graph/Gr.fst").length() > 0
                && new File(directory, "graph/HCLr.fst").length() > 0
                && new File(directory, "ivector/final.ie").length() > 0;
    }

    private static void deleteRecursively(File file) {
        if (file == null || !file.exists()) return;
        if (file.isDirectory()) {
            final File[] children = file.listFiles();
            if (children != null) {
                for (File child : children) deleteRecursively(child);
            }
        }
        if (!file.delete()) Log.w(TAG, "Could not delete " + file.getAbsolutePath());
    }

    private AudioDeviceInfo preferredInput() {
        final AudioManager manager = context.getSystemService(AudioManager.class);
        if (manager == null) return null;
        AudioDeviceInfo selected = null;
        for (AudioDeviceInfo device : manager.getDevices(AudioManager.GET_DEVICES_INPUTS)) {
            final CharSequence productName = device.getProductName();
            final String name = productName == null ? "" : productName.toString().toLowerCase(Locale.ROOT);
            Log.i(TAG, "Input id=" + device.getId() + " type=" + device.getType()
                    + " remote=" + (name.contains("mibt") || name.contains("rc in")));
            final boolean match = name.contains("mibt") || name.contains("rc in");
            if (selected == null && match) selected = device;
        }
        return selected;
    }

    private String recognize(Session session, boolean autoStopOnSilence, String name)
            throws Exception {
        if (!AUDIO_LOCK.tryAcquire(200, java.util.concurrent.TimeUnit.MILLISECONDS)) throw new IOException("Микрофон уже занят");
        final short[] pcm = new short[(int) (RATE * LIMIT_MS / 1000L)];
        final int count;
        final java.util.concurrent.Future<String> transcript;
        try {
            if (autoStopOnSilence) WAITING.set(session);
            transcript = DECODER.submit(() -> {
                if (session.cancelled || session.aborted) return "";
                ensureModel(name, session);
                if (session.cancelled || session.aborted) return "";
                try (Recognizer recognizer = new Recognizer(model, RATE)) {
                    return decode(recognizer, pcm, session);
                }
            });
            Log.i(TAG, "Requested input=" + (autoStopOnSilence ? "REMOTE_AUTO" : "REMOTE_PTT"));
            count = autoStopOnSilence ? recordRemoteRequest(session, pcm) : record(session, false, pcm);
            if (count > 0) session.ends.offer(count);
            else session.aborted = true;
        } catch (Exception | LinkageError e) {
            session.aborted = true;
            throw e;
        } finally {
            session.ends.offer(-1);
            WAITING.compareAndSet(session, null);
            AUDIO_LOCK.release();
        }
        if (session.cancelled || count <= 0) return "";
        setState(session, State.PROCESSING);
        final long started = SystemClock.elapsedRealtime();
        final String text = transcript.get();
        Log.i(TAG, "Decoded length=" + text.length() + " finalMs=" + (SystemClock.elapsedRealtime() - started));
        return text;
    }

    private static final java.util.concurrent.atomic.AtomicReference<Session> WAITING =
            new java.util.concurrent.atomic.AtomicReference<>();

    static boolean joinRemotePress() {
        Session s = WAITING.get();
        if (s == null || s.cancelled || s.stop) return false;
        s.keyDown = true;
        Log.i(TAG, "Remote joined");
        return true;
    }

    static boolean releaseRemotePress(boolean cancelled) {
        Session s = WAITING.get();
        if (s == null || !s.keyDown) return false;
        s.discard = cancelled;
        s.stop = true;
        return true;
    }

    private int recordRemoteRequest(Session s, short[] pcm) throws IOException {
        AudioManager audio = context.getSystemService(AudioManager.class);
        if (audio == null || audio.isMicrophoneMute())
            throw new IOException("AudioRecord: микрофон недоступен или выключен");
        if (s.stop || s.cancelled) return 0;
        int n = probeRemote(s, pcm, MediaRecorder.AudioSource.VOICE_RECOGNITION);
        if (n > 0) return s.discard ? 0 : n;
        if (s.stop || s.cancelled) return 0;
        throw new IOException("AudioRecord: звук с пульта не поступил");
    }

    private int probeRemote(Session s, short[] pcm, int source) throws IOException {
        AudioDeviceInfo target = preferredInput();
        if (target == null && !s.stop && !s.cancelled) {
            main.post(() -> {
                if (current == s && !s.cancelled && !s.stop && !s.receiving)
                    android.widget.Toast.makeText(context, "Пульт не найден. Зажмите микрофон пульта",
                            android.widget.Toast.LENGTH_LONG).show();
            });
            long until = SystemClock.elapsedRealtime() + 5500;
            while (target == null && !s.stop && !s.cancelled && SystemClock.elapsedRealtime() < until) {
                SystemClock.sleep(200);
                target = preferredInput();
            }
        }
        if (target == null) throw new IOException("Микрофон пульта не найден");
        Log.i(TAG, "Remote probe source=" + source + " id=" + target.getId());
        int min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT);
        AudioRecord rec = new AudioRecord.Builder().setContext(context).setAudioSource(source)
                .setAudioFormat(new AudioFormat.Builder().setSampleRate(RATE)
                        .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                .setBufferSizeInBytes(Math.max(min, RATE * 2)).build();
        try {
            if (rec.getState() != AudioRecord.STATE_INITIALIZED || !rec.setPreferredDevice(target))
                throw new IOException("Не удалось выбрать пульт");
            if (s.stop || s.cancelled) return 0;
            rec.startRecording();
            if (rec.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING)
                throw new IOException("Запись не запустилась");
            long start = SystemClock.elapsedRealtime(), lastFrame = start, check = start;
            long lastSpeech = -1, tail = 0;
            int n = 0, sent = 0, peak = 0;
            boolean routed = false, prompted = false;
            while (!s.cancelled && n < pcm.length) {
                long now = SystemClock.elapsedRealtime(), age = now - start;
                if (s.stop && tail == 0) tail = now + 150;
                if (age >= LIMIT_MS || (tail != 0 && now >= tail)) break;
                if (!s.receiving && age >= 9000) break;
                if (!prompted && !s.receiving && age >= 400 && !s.keyDown) {
                    prompted = true;
                    Log.i(TAG, "Remote prompt");
                    main.post(() -> {
                        if (current == s && !s.cancelled && !s.stop && !s.keyDown && !s.receiving)
                            android.widget.Toast.makeText(context, "Зажмите микрофон пульта и говорите",
                                    android.widget.Toast.LENGTH_LONG).show();
                    });
                }
                if (now >= check) {
                    check = now + 120;
                    AudioDeviceInfo actual = rec.getRoutedDevice();
                    android.media.AudioRecordingConfiguration cfg = rec.getActiveRecordingConfiguration();
                    if (cfg != null && cfg.isClientSilenced())
                        throw new IOException("Android заглушил запись");
                    if (actual == null || actual.getId() != target.getId()) {
                        if (routed)
                            throw new IOException("Другой вход id=" + (actual == null ? -1 : actual.getId()));
                    } else if (!routed) {
                        routed = true;
                        Log.i(TAG, "Remote routed id=" + actual.getId() + " source=" + source);
                        if (!s.readySent) {
                            s.readySent = true;
                            setState(s, State.RECORDING);
                        }
                    }
                }
                if (!routed) { SystemClock.sleep(10); continue; }
                int read = rec.read(pcm, n, Math.min(CHUNK_SAMPLES, pcm.length - n),
                        AudioRecord.READ_NON_BLOCKING);
                if (read < 0) throw new IOException("read=" + read);
                if (read == 0) {
                    if (s.receiving && now - lastFrame >= 650) break;
                    SystemClock.sleep(10);
                    continue;
                }
                lastFrame = now;
                long sum = 0;
                for (int i = n; i < n + read; ++i) {
                    int v = pcm[i];
                    peak = Math.max(peak, Math.abs(v));
                    sum += (long) v * v;
                }
                n += read;
                double rms = Math.sqrt((double) sum / read);
                if (rms >= VAD_RMS_THRESHOLD) {
                    if (!s.receiving) {
                        s.receiving = true;
                        Log.i(TAG, "Remote signal source=" + source + " delayMs=" + age
                                + " keyObserved=" + s.keyDown + " prompted=" + prompted);
                        setState(s, State.SPEAKING);
                    }
                    lastSpeech = now;
                }
                if (!s.receiving) {
                    // Retain a short pre-roll without feeding silent probes to Vosk.
                    if (n > RATE) {
                        System.arraycopy(pcm, n - RATE / 2, pcm, 0, RATE / 2);
                        n = RATE / 2;
                    }
                    continue;
                }
                if (n - sent >= CHUNK_SAMPLES) { s.ends.offer(n); sent = n; }
                if (!s.keyDown && now - lastSpeech >= 1250) break;
            }
            Log.i(TAG, (s.receiving ? "Remote PCM" : "Remote timeout") + " source=" + source
                    + " buffered=" + n + " peak=" + peak + " keyObserved=" + s.keyDown);
            return s.receiving && !s.cancelled ? n : 0;
        } finally {
            try {
                if (rec.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) rec.stop();
            } finally { rec.release(); }
        }
    }

    private int record(Session session, boolean autoStopOnSilence, short[] pcm)
            throws Exception {
        final int minBuffer = AudioRecord.getMinBufferSize(RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        if (minBuffer <= 0) throw new IOException("PCM 16 kHz недоступен: " + minBuffer);

        final AudioFormat format = new AudioFormat.Builder()
                .setSampleRate(RATE)
                .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .build();
        final AudioRecord recorder = new AudioRecord.Builder()
                .setAudioSource(MediaRecorder.AudioSource.VOICE_COMMUNICATION)
                .setAudioFormat(format)
                .setBufferSizeInBytes(Math.max(RATE * 2, minBuffer))
                .setContext(context)
                .build();

        int count;
        try {
            if (recorder.getState() != AudioRecord.STATE_INITIALIZED) {
                throw new IOException("Не удалось инициализировать микрофон");
            }
            final AudioDeviceInfo preferred = preferredInput();
            if (preferred == null) throw new IOException("Микрофон пульта недоступен");
            final boolean accepted = recorder.setPreferredDevice(preferred);
            Log.i(TAG, "Route request=REMOTE accepted=" + accepted);
            if (!accepted) throw new IOException("Не удалось выбрать микрофон пульта");
            if (session.cancelled || session.stop) return 0;
            recorder.startRecording();
            if (recorder.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
                throw new IOException("AudioRecord failed to start");
            }
            final AudioDeviceInfo route = recorder.getRoutedDevice();
            Log.i(TAG, "Recording route: "
                    + (route == null ? "unknown" : route.getProductName() + " id=" + route.getId() + " type=" + route.getType()));
            // Standard recognition clients expect readyForSpeech on recorder start.
            // For a held key the icon stays amber until PCM actually arrives.
            if (autoStopOnSilence && !session.readySent) {
                session.readySent = true;
                setState(session, State.RECORDING);
            }
            Log.i(TAG, "Waiting for PCM autoStop=" + autoStopOnSilence);
            count = capture(recorder, session, pcm, autoStopOnSilence);
            return count;
        } finally {
            try {
                if (recorder.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) {
                    recorder.stop();
                }
            } finally {
                recorder.release();
            }
        }
    }

    private int capture(AudioRecord recorder, Session session, short[] pcm,
            boolean autoStopOnSilence) throws IOException {
        final long startedAt = SystemClock.elapsedRealtime();
        final long deadline = startedAt + LIMIT_MS;
        long lastFrame = startedAt;
        long lastSpeechAt = 0L;
        long stopDeadline = 0L;
        int samples = 0;
        int published = 0;
        int peak = 0;
        double maxRms = 0.0;
        boolean speechStarted = false;

        while (!session.cancelled && samples < pcm.length) {
            final long now = SystemClock.elapsedRealtime();
            if (now >= deadline) break;
            if (session.stop && stopDeadline == 0L) stopDeadline = now + 150L;
            if (stopDeadline != 0L && now >= stopDeadline) break;

            final int read = recorder.read(pcm, samples,
                    Math.min(CHUNK_SAMPLES, pcm.length - samples),
                    AudioRecord.READ_NON_BLOCKING);
            if (read < 0) throw new IOException("AudioRecord.read: " + read);
            if (read == 0) {
                if (samples == 0 && now - startedAt >= (autoStopOnSilence ? 8000L : 4000L))
                    throw new IOException("AudioRecord: зажмите кнопку микрофона на пульте");
                if (samples > 0 && now - lastFrame >= (autoStopOnSilence ? 700L : 1500L)) {
                    if (autoStopOnSilence || session.stop) break;
                    throw new IOException("AudioRecord: поток прерван");
                }
                if (autoStopOnSilence && !speechStarted
                        && now - startedAt >= VAD_NO_SPEECH_TIMEOUT_MS) break;
                SystemClock.sleep(10L);
                continue;
            }

            if (samples == 0) {
                Log.i(TAG, "First PCM delayMs=" + (now - startedAt) + " count=" + read);
                if (!autoStopOnSilence) setState(session, State.RECORDING);
            }
            lastFrame = now;
            long sumSquares = 0L;
            for (int i = samples; i < samples + read; i++) {
                final int level = (int) pcm[i];
                final int absolute = Math.abs(level);
                peak = Math.max(peak, absolute);
                sumSquares += (long) level * level;
            }
            final double rms = Math.sqrt((double) sumSquares / read);
            maxRms = Math.max(maxRms, rms);

            if (!autoStopOnSilence) {
                final boolean speaking = rms >= VAD_RMS_THRESHOLD;
                if (speaking) lastSpeechAt = now;
                if (speaking && !speechStarted) {
                    speechStarted = true;
                    setState(session, State.SPEAKING);
                } else if (!speaking && speechStarted && now - lastSpeechAt >= 300L) {
                    speechStarted = false;
                    setState(session, State.RECORDING);
                }
            } else if (rms >= VAD_RMS_THRESHOLD) {
                if (!speechStarted) setState(session, State.SPEAKING);
                speechStarted = true;
                lastSpeechAt = now;
            } else if (speechStarted && now - lastSpeechAt >= VAD_SILENCE_MS) {
                samples += read;
                break;
            } else if (!speechStarted && now - startedAt >= VAD_NO_SPEECH_TIMEOUT_MS) {
                samples += read;
                break;
            }

            samples += read;
            if (samples - published >= CHUNK_SAMPLES) {
                session.ends.offer(samples);
                published = samples;
            }
        }
        if (!autoStopOnSilence && !session.cancelled && !session.stop) {
            throw new IOException("Лимит удержания микрофона: 20 секунд");
        }
        Log.i(TAG, "PCM samples=" + samples + " peak=" + peak
                + " maxRms=" + (int) maxRms + " autoStop=" + autoStopOnSilence);
        if (!session.cancelled && peak <= 2)
            throw new IOException("Зажмите кнопку микрофона на пульте");
        return samples;
    }

    private static String decode(Recognizer recognizer, short[] pcm, Session session) throws Exception {
        final short[] chunk = new short[CHUNK_SAMPLES];
        final StringBuilder text = new StringBuilder();
        int offset = 0, previewAt = RATE / 4;
        String previous = "";
        while (!session.cancelled && !session.aborted) {
            final int end = session.ends.take();
            if (end < 0) break;
            while (offset < end) {
                if (session.cancelled || session.aborted) return "";
                final int length = Math.min(chunk.length, end - offset);
                System.arraycopy(pcm, offset, chunk, 0, length);
                offset += length;
                boolean complete = recognizer.acceptWaveForm(chunk, length);
                if (complete) appendResult(text, recognizer.getResult());
                if (session.partial != null && (complete || offset >= previewAt)) {
                    previewAt = offset + RATE / 4;
                    try {
                        String fragment = complete ? "" :
                                new JSONObject(recognizer.getPartialResult()).optString("partial");
                        String words = (text.toString() + " " + fragment).trim();
                        if (!words.isEmpty() && !words.equals(previous)) {
                            previous = words;
                            session.partial.accept(words);
                        }
                    } catch (Exception e) {
                        Log.w(TAG, "Partial unavailable");
                    }
                }
            }
        }
        if (session.cancelled || session.aborted) return "";
        appendResult(text, recognizer.getFinalResult());
        return text.toString();
    }

    private static void appendResult(StringBuilder text, String json) throws Exception {
        final String words = new JSONObject(json).optString("text").trim();
        if (words.isEmpty()) return;
        if (text.length() > 0) text.append(' ');
        text.append(words);
    }
}
