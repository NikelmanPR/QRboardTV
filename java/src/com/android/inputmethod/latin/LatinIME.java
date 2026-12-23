/*
 * Copyright (C) 2008 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.inputmethod.latin;

import static android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
import static android.view.WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS;
import static com.android.inputmethod.latin.common.Constants.ImeOption.FORCE_ASCII;
import static com.android.inputmethod.latin.common.Constants.ImeOption.NO_MICROPHONE;
import static com.android.inputmethod.latin.common.Constants.ImeOption.NO_MICROPHONE_COMPAT;

import android.Manifest.permission;
import android.app.ActivityOptions;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.DialogInterface.OnClickListener;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.inputmethodservice.InputMethodService;
import android.media.AudioManager;
import android.os.Build;
import android.os.Debug;
import android.os.Handler;
import android.os.Looper;
import android.os.IBinder;
import android.os.Message;
import android.os.SystemClock;
import android.preference.PreferenceManager;
import android.text.InputType;
import android.util.Log;
import android.util.PrintWriterPrinter;
import android.util.Printer;
import android.util.SparseArray;
import android.view.Display;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup.LayoutParams;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Toast;
import android.view.inputmethod.CompletionInfo;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.ExtractedText;
import android.view.inputmethod.ExtractedTextRequest;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodSubtype;

import androidx.annotation.NonNull;

import com.android.inputmethod.accessibility.AccessibilityUtils;
import com.android.inputmethod.annotations.UsedForTesting;
import com.android.inputmethod.compat.BuildCompatUtils;
import com.android.inputmethod.compat.EditorInfoCompatUtils;
import com.android.inputmethod.compat.InputMethodServiceCompatUtils;
import com.android.inputmethod.compat.ViewOutlineProviderCompatUtils;
import com.android.inputmethod.compat.ViewOutlineProviderCompatUtils.InsetsUpdater;
import com.android.inputmethod.dictionarypack.DictionaryPackConstants;
import com.android.inputmethod.event.Event;
import com.android.inputmethod.event.HardwareEventDecoder;
import com.android.inputmethod.event.HardwareKeyboardEventDecoder;
import com.android.inputmethod.event.InputTransaction;
import com.android.inputmethod.keyboard.Keyboard;
import com.android.inputmethod.keyboard.KeyboardActionListener;
import com.android.inputmethod.keyboard.KeyboardId;
import com.android.inputmethod.keyboard.KeyboardSwitcher;
import com.android.inputmethod.keyboard.MainKeyboardView;
import com.android.inputmethod.latin.Suggest.OnGetSuggestedWordsCallback;
import com.android.inputmethod.latin.SuggestedWords.SuggestedWordInfo;
import com.android.inputmethod.latin.common.Constants;
import com.android.inputmethod.latin.common.CoordinateUtils;
import com.android.inputmethod.latin.common.InputPointers;
import com.android.inputmethod.latin.define.DebugFlags;
import com.android.inputmethod.latin.define.ProductionFlags;
import com.android.inputmethod.latin.inputlogic.InputLogic;
import com.android.inputmethod.latin.permissions.PermissionsManager;
import com.android.inputmethod.latin.personalization.PersonalizationHelper;
import com.android.inputmethod.latin.settings.Settings;
import com.android.inputmethod.latin.settings.SettingsActivity;
import com.android.inputmethod.latin.settings.SettingsValues;
import com.android.inputmethod.latin.suggestions.SuggestionStripView;
import com.android.inputmethod.latin.suggestions.SuggestionStripViewAccessor;
import com.android.inputmethod.latin.touchinputconsumer.GestureConsumer;
import com.android.inputmethod.latin.utils.ApplicationUtils;
import com.android.inputmethod.latin.utils.DialogUtils;
import com.android.inputmethod.latin.utils.ImportantNoticeUtils;
import com.android.inputmethod.latin.utils.IntentUtils;
import com.android.inputmethod.latin.utils.InputTypeUtils;
import com.android.inputmethod.latin.utils.JniUtils;
import com.android.inputmethod.latin.utils.LeakGuardHandlerWrapper;
import com.android.inputmethod.latin.utils.StatsUtils;
import com.android.inputmethod.latin.utils.StatsUtilsManager;
import com.android.inputmethod.latin.utils.SubtypeLocaleUtils;
import com.android.inputmethod.latin.utils.ViewLayoutUtils;
import com.android.inputmethod.latin.qr.QrboardHttpServer;
import com.android.inputmethod.latin.qr.QrboardPanel;

import java.io.FileDescriptor;
import java.io.PrintWriter;
import java.net.Inet4Address;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.Collections;
import java.util.Enumeration;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Input method implementation for Qwerty'ish keyboard.
 */
public class LatinIME extends InputMethodService implements KeyboardActionListener,
        SuggestionStripView.Listener, SuggestionStripViewAccessor,
        DictionaryFacilitator.DictionaryInitializationListener,
        PermissionsManager.PermissionsResultCallback {
    static final String TAG = LatinIME.class.getSimpleName();
    private static final boolean TRACE = false;

    private static final int PERIOD_FOR_AUDIO_AND_HAPTIC_FEEDBACK_IN_KEY_REPEAT = 2;
    private static final int PENDING_IMS_CALLBACK_DURATION_MILLIS = 800;
    static final long DELAY_WAIT_FOR_DICTIONARY_LOAD_MILLIS = TimeUnit.SECONDS.toMillis(2);
    static final long DELAY_DEALLOCATE_MEMORY_MILLIS = TimeUnit.SECONDS.toMillis(10);

    private static final int MAX_SPACESLIDE_CHARS = 32;

    /**
     * A broadcast intent action to hide the software keyboard.
     */
    static final String ACTION_HIDE_SOFT_INPUT =
            "com.qrboard.HIDE_SOFT_INPUT";

    /**
     * A custom permission for external apps to send {@link #ACTION_HIDE_SOFT_INPUT}.
     */
    static final String PERMISSION_HIDE_SOFT_INPUT =
            "com.qrboard.HIDE_SOFT_INPUT";

    /**
     * The name of the scheme used by the Package Manager to warn of a new package installation,
     * replacement or removal.
     */
    private static final String SCHEME_PACKAGE = "package";

    final Settings mSettings;
    private final DictionaryFacilitator mDictionaryFacilitator =
            DictionaryFacilitatorProvider.getDictionaryFacilitator(
                    false /* isNeededForSpellChecking */);
    final InputLogic mInputLogic = new InputLogic(this /* LatinIME */,
            this /* SuggestionStripViewAccessor */, mDictionaryFacilitator);
    // We expect to have only one decoder in almost all cases, hence the default capacity of 1.
    // If it turns out we need several, it will get grown seamlessly.
    final SparseArray<HardwareEventDecoder> mHardwareEventDecoders = new SparseArray<>(1);
    // DPAD key-down events consumed by the IME. Pairing DOWN/UP prevents a key-up from leaking
    // to the editor if the IME window changes visibility between the two events.
    private final SparseArray<Boolean> mConsumedTvDpadKeys = new SparseArray<>(5);
    private static final long TV_DPAD_LONG_PRESS_TIMEOUT_MS = 550L;
    private boolean mTvDpadCenterDown;
    private boolean mTvDpadLongPressTriggered;
    private boolean mTvDpadSuggestionActivation;
    private boolean mTvDpadBackKeyConsumed;

    // QRboard TV text-editing state. Selection is extended with Shift+Left/Right semantics.
    private boolean mQrboardTextSelectionMode;
    private int mQrboardSelectionAnchor = Constants.NOT_A_CURSOR_POSITION;
    private int mQrboardSelectionActive = Constants.NOT_A_CURSOR_POSITION;
    private boolean mQrboardManualEditing;
    private static final long QRBOARD_CLEAR_LONG_PRESS_TIMEOUT_MS = 300L;
    private int mQrboardCenterDownKey = Constants.CODE_UNSPECIFIED;
    private final Handler mQrboardMainHandler = new Handler(Looper.getMainLooper());
    private final QrboardVoice mQrboardVoice = new QrboardVoice(this, this::onQrboardVoiceState);
    private boolean mQrboardVoiceRemoteKeyDown;
    private int mQrboardRemoteDevice;
    private int mQrboardRemoteCode;
    private boolean mQrboardVoiceCenterDown;
    private static final int VOICE_TOUCH = 1, VOICE_REMOTE = 2, VOICE_CENTER = 3, VOICE_STRIP = 4;
    private int mQrboardVoiceOwner;
    private long mScreenMicDown;
    private int mQrboardVoiceIconColor = android.graphics.Color.TRANSPARENT;
    private boolean mQrboardPulsing;
    private long mQrboardPulseStart;
    private final Runnable mQrboardPulse = new Runnable() {
        @Override public void run() {
            if (!mQrboardPulsing) return;
            final long elapsed = android.os.SystemClock.uptimeMillis() - mQrboardPulseStart;
            setQrboardVoiceIconColor(VoiceUi.orange(elapsed));
            mQrboardMainHandler.postDelayed(this, 32L);
        }
    };
    static final class VoiceUi {
        static int orange(long elapsed) {
            final int alpha = 165 + (int)Math.round(90 * Math.cos(2 * Math.PI * (elapsed % 700L) / 700.0));
            return (alpha << 24) | 0x00ff8900;
        }
        static boolean strip(boolean assistance, boolean suggestions, boolean password,
                             boolean editorSuggestions, boolean completions) {
            return assistance && suggestions && !password && (editorSuggestions || completions);
        }
    }
    private final Runnable mRefreshQrboardOptions = () -> refreshQrboardOptions();
    private final android.content.SharedPreferences.OnSharedPreferenceChangeListener
            mQrboardPrefListener = (prefs, key) -> {
        if (Settings.PREF_VOICE_INPUT_KEY.equals(key) || Settings.PREF_SHOW_SUGGESTIONS.equals(key)
                || Settings.PREF_INPUT_ASSISTANCE_ENABLED.equals(key)) {
            mQrboardMainHandler.removeCallbacks(mRefreshQrboardOptions);
            mQrboardMainHandler.post(mRefreshQrboardOptions);
        }
    };
    private QrboardPanel mQrboardPanel;
    private QrboardHttpServer mQrboardServer;
    private boolean mQrboardInputViewActive;
    private String mQrboardSessionToken;
    private String mQrboardPairingUrl;
    private static final String QRBOARD_PAIRING_TOKEN_PREF = "qrboard_pairing_token_v1";
    private static final long QRBOARD_HIDDEN_SESSION_GRACE_MS = 120000L;
    private final Runnable mQrboardStopAfterHiddenGrace = new Runnable() {
        @Override public void run() {
            if (!mQrboardInputViewActive || !isInputViewShown()) stopQrboardServer();
        }
    };
    private final Runnable mQrboardConnectionMonitor = new Runnable() {
        @Override public void run() {
            if (mQrboardServer == null || mQrboardPanel == null) return;
            mQrboardPanel.setConnected(mQrboardServer.isPhoneConnected());
            mQrboardMainHandler.postDelayed(this, 700L);
        }
    };
    private final Runnable mTvDpadLongPressRunnable = new Runnable() {
        @Override
        public void run() {
            if (!mTvDpadCenterDown || !isInputViewShown()) return;
            final MainKeyboardView keyboardView = mKeyboardSwitcher.getMainKeyboardView();
            if (keyboardView == null || keyboardView.isShowingMoreKeysPanel()) return;
            if (keyboardView.getDpadSelectedKeyCode() == Constants.CODE_CLEAR_ALL
                    && mQrboardCenterDownKey == Constants.CODE_CLEAR_ALL) {
                mTvDpadLongPressTriggered = true;
                clearQrboardEditorText();
                return;
            }
            final int selectedCode = keyboardView.getDpadSelectedKeyCode();
            if (selectedCode != mQrboardCenterDownKey) return;
            // Cursor keys are editing menus, not alternate characters.
            if (selectedCode == Constants.CODE_CURSOR_LEFT
                    || selectedCode == Constants.CODE_CURSOR_RIGHT) {
                mTvDpadLongPressTriggered = keyboardView.showMoreKeysKeyboardForDpadSelectedKey();
            } else if (mSettings.getCurrent().mEnableLongPressMoreKeys) {
                // Consume OK-up after a successful alternate input so the base letter is
                // never inserted a second time. Non-text action menus remain selectable.
                mTvDpadLongPressTriggered = keyboardView.prepareQrAlternative()
                        || keyboardView.showMoreKeysKeyboardForDpadSelectedKey();
            }
        }
    };

    // TODO: Move these {@link View}s to {@link KeyboardSwitcher}.
    private View mInputView;
    private InsetsUpdater mInsetsUpdater;
    private SuggestionStripView mSuggestionStripView;

    private RichInputMethodManager mRichImm;
    @UsedForTesting final KeyboardSwitcher mKeyboardSwitcher;
    private final SubtypeState mSubtypeState = new SubtypeState();
    private EmojiAltPhysicalKeyDetector mEmojiAltPhysicalKeyDetector;
    private StatsUtilsManager mStatsUtilsManager;
    // Working variable for {@link #startShowingInputView()} and
    // {@link #onEvaluateInputViewShown()}.
    private boolean mIsExecutingStartShowingInputView;

    // Used for re-initialize keyboard layout after onConfigurationChange.
    @Nullable private Context mDisplayContext;

    // Object for reacting to adding/removing a dictionary pack.
    private final BroadcastReceiver mDictionaryPackInstallReceiver =
            new DictionaryPackInstallBroadcastReceiver(this);

    private final BroadcastReceiver mDictionaryDumpBroadcastReceiver =
            new DictionaryDumpBroadcastReceiver(this);

    final static class HideSoftInputReceiver extends BroadcastReceiver {
        private final InputMethodService mIms;

        public HideSoftInputReceiver(InputMethodService ims) {
            mIms = ims;
        }

        @Override
        public void onReceive(Context context, Intent intent) {
            final String action = intent.getAction();
            if (ACTION_HIDE_SOFT_INPUT.equals(action)) {
                mIms.requestHideSelf(0 /* flags */);
            } else {
                Log.e(TAG, "Unexpected intent " + intent);
            }
        }
    }
    final HideSoftInputReceiver mHideSoftInputReceiver = new HideSoftInputReceiver(this);

    private AlertDialog mOptionsDialog;

    private final boolean mIsHardwareAcceleratedDrawingEnabled;

    private GestureConsumer mGestureConsumer = GestureConsumer.NULL_GESTURE_CONSUMER;

    public final UIHandler mHandler = new UIHandler(this);

    public static final class UIHandler extends LeakGuardHandlerWrapper<LatinIME> {
        private static final int MSG_UPDATE_SHIFT_STATE = 0;
        private static final int MSG_PENDING_IMS_CALLBACK = 1;
        private static final int MSG_UPDATE_SUGGESTION_STRIP = 2;
        private static final int MSG_SHOW_GESTURE_PREVIEW_AND_SUGGESTION_STRIP = 3;
        private static final int MSG_RESUME_SUGGESTIONS = 4;
        private static final int MSG_REOPEN_DICTIONARIES = 5;
        private static final int MSG_UPDATE_TAIL_BATCH_INPUT_COMPLETED = 6;
        private static final int MSG_RESET_CACHES = 7;
        private static final int MSG_WAIT_FOR_DICTIONARY_LOAD = 8;
        private static final int MSG_DEALLOCATE_MEMORY = 9;
        private static final int MSG_RESUME_SUGGESTIONS_FOR_START_INPUT = 10;
        private static final int MSG_SWITCH_LANGUAGE_AUTOMATICALLY = 11;
        // Update this when adding new messages
        private static final int MSG_LAST = MSG_SWITCH_LANGUAGE_AUTOMATICALLY;

        private static final int ARG1_NOT_GESTURE_INPUT = 0;
        private static final int ARG1_DISMISS_GESTURE_FLOATING_PREVIEW_TEXT = 1;
        private static final int ARG1_SHOW_GESTURE_FLOATING_PREVIEW_TEXT = 2;
        private static final int ARG2_UNUSED = 0;
        private static final int ARG1_TRUE = 1;

        private int mDelayInMillisecondsToUpdateSuggestions;
        private int mDelayInMillisecondsToUpdateShiftState;

        public UIHandler(@Nonnull final LatinIME ownerInstance) {
            super(ownerInstance);
        }

        public void onCreate() {
            final LatinIME latinIme = getOwnerInstance();
            if (latinIme == null) {
                return;
            }
            final Resources res = latinIme.getResources();
            mDelayInMillisecondsToUpdateSuggestions = res.getInteger(
                    R.integer.config_delay_in_milliseconds_to_update_suggestions);
            mDelayInMillisecondsToUpdateShiftState = res.getInteger(
                    R.integer.config_delay_in_milliseconds_to_update_shift_state);
        }

        @Override
        public void handleMessage(final Message msg) {
            final LatinIME latinIme = getOwnerInstance();
            if (latinIme == null) {
                return;
            }
            final KeyboardSwitcher switcher = latinIme.mKeyboardSwitcher;
            switch (msg.what) {
            case MSG_UPDATE_SUGGESTION_STRIP:
                cancelUpdateSuggestionStrip();
                latinIme.mInputLogic.performUpdateSuggestionStripSync(
                        latinIme.mSettings.getCurrent(), msg.arg1 /* inputStyle */);
                break;
            case MSG_UPDATE_SHIFT_STATE:
                switcher.requestUpdatingShiftState(latinIme.getCurrentAutoCapsState(),
                        latinIme.getCurrentRecapitalizeState());
                break;
            case MSG_SHOW_GESTURE_PREVIEW_AND_SUGGESTION_STRIP:
                if (msg.arg1 == ARG1_NOT_GESTURE_INPUT) {
                    final SuggestedWords suggestedWords = (SuggestedWords) msg.obj;
                    latinIme.showSuggestionStrip(suggestedWords);
                } else {
                    latinIme.showGesturePreviewAndSuggestionStrip((SuggestedWords) msg.obj,
                            msg.arg1 == ARG1_DISMISS_GESTURE_FLOATING_PREVIEW_TEXT);
                }
                break;
            case MSG_RESUME_SUGGESTIONS:
                if (latinIme.mQrboardManualEditing) break;
                latinIme.mInputLogic.restartSuggestionsOnWordTouchedByCursor(
                        latinIme.mSettings.getCurrent(), false /* forStartInput */,
                        latinIme.mKeyboardSwitcher.getCurrentKeyboardScriptId());
                break;
            case MSG_RESUME_SUGGESTIONS_FOR_START_INPUT:
                if (latinIme.mQrboardManualEditing) break;
                latinIme.mInputLogic.restartSuggestionsOnWordTouchedByCursor(
                        latinIme.mSettings.getCurrent(), true /* forStartInput */,
                        latinIme.mKeyboardSwitcher.getCurrentKeyboardScriptId());
                break;
            case MSG_REOPEN_DICTIONARIES:
                // We need to re-evaluate the currently composing word in case the script has
                // changed.
                postWaitForDictionaryLoad();
                latinIme.resetDictionaryFacilitatorIfNecessary();
                break;
            case MSG_UPDATE_TAIL_BATCH_INPUT_COMPLETED:
                final SuggestedWords suggestedWords = (SuggestedWords) msg.obj;
                latinIme.mInputLogic.onUpdateTailBatchInputCompleted(
                        latinIme.mSettings.getCurrent(),
                        suggestedWords, latinIme.mKeyboardSwitcher);
                latinIme.onTailBatchInputResultShown(suggestedWords);
                break;
            case MSG_RESET_CACHES:
                final SettingsValues settingsValues = latinIme.mSettings.getCurrent();
                if (latinIme.mInputLogic.retryResetCachesAndReturnSuccess(
                        msg.arg1 == ARG1_TRUE /* tryResumeSuggestions */,
                        msg.arg2 /* remainingTries */, this /* handler */)) {
                    // If we were able to reset the caches, then we can reload the keyboard.
                    // Otherwise, we'll do it when we can.
                    latinIme.mKeyboardSwitcher.loadKeyboard(latinIme.getCurrentInputEditorInfo(),
                            settingsValues, latinIme.getCurrentAutoCapsState(),
                            latinIme.getCurrentRecapitalizeState());
                }
                break;
            case MSG_WAIT_FOR_DICTIONARY_LOAD:
                Log.i(TAG, "Timeout waiting for dictionary load");
                break;
            case MSG_DEALLOCATE_MEMORY:
                latinIme.deallocateMemory();
                break;
            case MSG_SWITCH_LANGUAGE_AUTOMATICALLY:
                latinIme.switchLanguage((InputMethodSubtype)msg.obj);
                break;
            }
        }

        public void postUpdateSuggestionStrip(final int inputStyle) {
            sendMessageDelayed(obtainMessage(MSG_UPDATE_SUGGESTION_STRIP, inputStyle,
                    0 /* ignored */), mDelayInMillisecondsToUpdateSuggestions);
        }

        public void postReopenDictionaries() {
            sendMessage(obtainMessage(MSG_REOPEN_DICTIONARIES));
        }

        private void postResumeSuggestionsInternal(final boolean shouldDelay,
                final boolean forStartInput) {
            final LatinIME latinIme = getOwnerInstance();
            if (latinIme == null) {
                return;
            }
            if (!latinIme.mSettings.getCurrent().isSuggestionsEnabledPerUserSettings()) {
                return;
            }
            removeMessages(MSG_RESUME_SUGGESTIONS);
            removeMessages(MSG_RESUME_SUGGESTIONS_FOR_START_INPUT);
            final int message = forStartInput ? MSG_RESUME_SUGGESTIONS_FOR_START_INPUT
                    : MSG_RESUME_SUGGESTIONS;
            if (shouldDelay) {
                sendMessageDelayed(obtainMessage(message),
                        mDelayInMillisecondsToUpdateSuggestions);
            } else {
                sendMessage(obtainMessage(message));
            }
        }

        public void postResumeSuggestions(final boolean shouldDelay) {
            postResumeSuggestionsInternal(shouldDelay, false /* forStartInput */);
        }

        public void postResumeSuggestionsForStartInput(final boolean shouldDelay) {
            postResumeSuggestionsInternal(shouldDelay, true /* forStartInput */);
        }

        public void postResetCaches(final boolean tryResumeSuggestions, final int remainingTries) {
            removeMessages(MSG_RESET_CACHES);
            sendMessage(obtainMessage(MSG_RESET_CACHES, tryResumeSuggestions ? 1 : 0,
                    remainingTries, null));
        }

        public void postWaitForDictionaryLoad() {
            sendMessageDelayed(obtainMessage(MSG_WAIT_FOR_DICTIONARY_LOAD),
                    DELAY_WAIT_FOR_DICTIONARY_LOAD_MILLIS);
        }

        public void cancelWaitForDictionaryLoad() {
            removeMessages(MSG_WAIT_FOR_DICTIONARY_LOAD);
        }

        public boolean hasPendingWaitForDictionaryLoad() {
            return hasMessages(MSG_WAIT_FOR_DICTIONARY_LOAD);
        }

        public void cancelUpdateSuggestionStrip() {
            removeMessages(MSG_UPDATE_SUGGESTION_STRIP);
        }

        public void cancelQrboardRecorrection() {
            cancelUpdateSuggestionStrip();
            removeMessages(MSG_RESUME_SUGGESTIONS);
            removeMessages(MSG_RESUME_SUGGESTIONS_FOR_START_INPUT);
        }

        public boolean hasPendingUpdateSuggestions() {
            return hasMessages(MSG_UPDATE_SUGGESTION_STRIP);
        }

        public boolean hasPendingReopenDictionaries() {
            return hasMessages(MSG_REOPEN_DICTIONARIES);
        }

        public void postUpdateShiftState() {
            removeMessages(MSG_UPDATE_SHIFT_STATE);
            sendMessageDelayed(obtainMessage(MSG_UPDATE_SHIFT_STATE),
                    mDelayInMillisecondsToUpdateShiftState);
        }

        public void postDeallocateMemory() {
            sendMessageDelayed(obtainMessage(MSG_DEALLOCATE_MEMORY),
                    DELAY_DEALLOCATE_MEMORY_MILLIS);
        }

        public void cancelDeallocateMemory() {
            removeMessages(MSG_DEALLOCATE_MEMORY);
        }

        public boolean hasPendingDeallocateMemory() {
            return hasMessages(MSG_DEALLOCATE_MEMORY);
        }

        @UsedForTesting
        public void removeAllMessages() {
            for (int i = 0; i <= MSG_LAST; ++i) {
                removeMessages(i);
            }
        }

        public void showGesturePreviewAndSuggestionStrip(final SuggestedWords suggestedWords,
                final boolean dismissGestureFloatingPreviewText) {
            removeMessages(MSG_SHOW_GESTURE_PREVIEW_AND_SUGGESTION_STRIP);
            final int arg1 = dismissGestureFloatingPreviewText
                    ? ARG1_DISMISS_GESTURE_FLOATING_PREVIEW_TEXT
                    : ARG1_SHOW_GESTURE_FLOATING_PREVIEW_TEXT;
            obtainMessage(MSG_SHOW_GESTURE_PREVIEW_AND_SUGGESTION_STRIP, arg1,
                    ARG2_UNUSED, suggestedWords).sendToTarget();
        }

        public void showSuggestionStrip(final SuggestedWords suggestedWords) {
            removeMessages(MSG_SHOW_GESTURE_PREVIEW_AND_SUGGESTION_STRIP);
            obtainMessage(MSG_SHOW_GESTURE_PREVIEW_AND_SUGGESTION_STRIP,
                    ARG1_NOT_GESTURE_INPUT, ARG2_UNUSED, suggestedWords).sendToTarget();
        }

        public void showTailBatchInputResult(final SuggestedWords suggestedWords) {
            obtainMessage(MSG_UPDATE_TAIL_BATCH_INPUT_COMPLETED, suggestedWords).sendToTarget();
        }

        public void postSwitchLanguage(final InputMethodSubtype subtype) {
            obtainMessage(MSG_SWITCH_LANGUAGE_AUTOMATICALLY, subtype).sendToTarget();
        }

        // Working variables for the following methods.
        private boolean mIsOrientationChanging;
        private boolean mPendingSuccessiveImsCallback;
        private boolean mHasPendingStartInput;
        private boolean mHasPendingFinishInputView;
        private boolean mHasPendingFinishInput;
        private EditorInfo mAppliedEditorInfo;

        public void startOrientationChanging() {
            removeMessages(MSG_PENDING_IMS_CALLBACK);
            resetPendingImsCallback();
            mIsOrientationChanging = true;
            final LatinIME latinIme = getOwnerInstance();
            if (latinIme == null) {
                return;
            }
            if (latinIme.isInputViewShown()) {
                latinIme.mKeyboardSwitcher.saveKeyboardState();
            }
        }

        private void resetPendingImsCallback() {
            mHasPendingFinishInputView = false;
            mHasPendingFinishInput = false;
            mHasPendingStartInput = false;
        }

        private void executePendingImsCallback(final LatinIME latinIme, final EditorInfo editorInfo,
                boolean restarting) {
            if (mHasPendingFinishInputView) {
                latinIme.onFinishInputViewInternal(mHasPendingFinishInput);
            }
            if (mHasPendingFinishInput) {
                latinIme.onFinishInputInternal();
            }
            if (mHasPendingStartInput) {
                latinIme.onStartInputInternal(editorInfo, restarting);
            }
            resetPendingImsCallback();
        }

        public void onStartInput(final EditorInfo editorInfo, final boolean restarting) {
            if (hasMessages(MSG_PENDING_IMS_CALLBACK)) {
                // Typically this is the second onStartInput after orientation changed.
                mHasPendingStartInput = true;
            } else {
                if (mIsOrientationChanging && restarting) {
                    // This is the first onStartInput after orientation changed.
                    mIsOrientationChanging = false;
                    mPendingSuccessiveImsCallback = true;
                }
                final LatinIME latinIme = getOwnerInstance();
                if (latinIme != null) {
                    executePendingImsCallback(latinIme, editorInfo, restarting);
                    latinIme.onStartInputInternal(editorInfo, restarting);
                }
            }
        }

        public void onStartInputView(final EditorInfo editorInfo, final boolean restarting) {
            if (hasMessages(MSG_PENDING_IMS_CALLBACK)
                    && KeyboardId.equivalentEditorInfoForKeyboard(editorInfo, mAppliedEditorInfo)) {
                // Typically this is the second onStartInputView after orientation changed.
                resetPendingImsCallback();
            } else {
                if (mPendingSuccessiveImsCallback) {
                    // This is the first onStartInputView after orientation changed.
                    mPendingSuccessiveImsCallback = false;
                    resetPendingImsCallback();
                    sendMessageDelayed(obtainMessage(MSG_PENDING_IMS_CALLBACK),
                            PENDING_IMS_CALLBACK_DURATION_MILLIS);
                }
                final LatinIME latinIme = getOwnerInstance();
                if (latinIme != null) {
                    executePendingImsCallback(latinIme, editorInfo, restarting);
                    latinIme.onStartInputViewInternal(editorInfo, restarting);
                    mAppliedEditorInfo = editorInfo;
                }
                cancelDeallocateMemory();
            }
        }

        public void onFinishInputView(final boolean finishingInput) {
            if (hasMessages(MSG_PENDING_IMS_CALLBACK)) {
                // Typically this is the first onFinishInputView after orientation changed.
                mHasPendingFinishInputView = true;
            } else {
                final LatinIME latinIme = getOwnerInstance();
                if (latinIme != null) {
                    latinIme.onFinishInputViewInternal(finishingInput);
                    mAppliedEditorInfo = null;
                }
                if (!hasPendingDeallocateMemory()) {
                    postDeallocateMemory();
                }
            }
        }

        public void onFinishInput() {
            if (hasMessages(MSG_PENDING_IMS_CALLBACK)) {
                // Typically this is the first onFinishInput after orientation changed.
                mHasPendingFinishInput = true;
            } else {
                final LatinIME latinIme = getOwnerInstance();
                if (latinIme != null) {
                    executePendingImsCallback(latinIme, null, false);
                    latinIme.onFinishInputInternal();
                }
            }
        }
    }

    static final class SubtypeState {
        private InputMethodSubtype mLastActiveSubtype;
        private boolean mCurrentSubtypeHasBeenUsed;

        public void setCurrentSubtypeHasBeenUsed() {
            mCurrentSubtypeHasBeenUsed = true;
        }

        public void switchSubtype(final IBinder token, final RichInputMethodManager richImm) {
            final InputMethodSubtype currentSubtype = richImm.getInputMethodManager()
                    .getCurrentInputMethodSubtype();
            final InputMethodSubtype lastActiveSubtype = mLastActiveSubtype;
            final boolean currentSubtypeHasBeenUsed = mCurrentSubtypeHasBeenUsed;
            if (currentSubtypeHasBeenUsed) {
                mLastActiveSubtype = currentSubtype;
                mCurrentSubtypeHasBeenUsed = false;
            }
            if (currentSubtypeHasBeenUsed
                    && richImm.checkIfSubtypeBelongsToThisImeAndEnabled(lastActiveSubtype)
                    && !currentSubtype.equals(lastActiveSubtype)) {
                richImm.setInputMethodAndSubtype(token, lastActiveSubtype);
                return;
            }
            richImm.switchToNextInputMethod(token, true /* onlyCurrentIme */);
        }
    }

    // Loading the native library eagerly to avoid unexpected UnsatisfiedLinkError at the initial
    // JNI call as much as possible.
    static {
        JniUtils.loadNativeLibrary();
    }

    public LatinIME() {
        super();
        mSettings = Settings.getInstance();
        mKeyboardSwitcher = KeyboardSwitcher.getInstance();
        mStatsUtilsManager = StatsUtilsManager.getInstance();
        mIsHardwareAcceleratedDrawingEnabled =
                InputMethodServiceCompatUtils.enableHardwareAcceleration(this);
        Log.i(TAG, "Hardware accelerated drawing: " + mIsHardwareAcceleratedDrawingEnabled);
    }

    @Override
    public void onCreate() {
        Settings.init(this);
        DebugFlags.init(PreferenceManager.getDefaultSharedPreferences(this));
        RichInputMethodManager.init(this);
        mRichImm = RichInputMethodManager.getInstance();
        AudioAndHapticFeedbackManager.init(this);
        AccessibilityUtils.init(this);
        mStatsUtilsManager.onCreate(this /* context */, mDictionaryFacilitator);
        final WindowManager wm = getSystemService(WindowManager.class);
        mDisplayContext = getDisplayContext();
        KeyboardSwitcher.init(this);
        super.onCreate();

        mHandler.onCreate();

        // TODO: Resolve mutual dependencies of {@link #loadSettings()} and
        // {@link #resetDictionaryFacilitatorIfNecessary()}.
        loadSettings();
        resetDictionaryFacilitatorIfNecessary();

        // Register to receive ringer mode change.
        final IntentFilter filter = new IntentFilter();
        filter.addAction(AudioManager.RINGER_MODE_CHANGED_ACTION);
        registerReceiver(mRingerModeChangeReceiver, filter);

        // Register to receive installation and removal of a dictionary pack.
        final IntentFilter packageFilter = new IntentFilter();
        packageFilter.addAction(Intent.ACTION_PACKAGE_ADDED);
        packageFilter.addAction(Intent.ACTION_PACKAGE_REMOVED);
        packageFilter.addDataScheme(SCHEME_PACKAGE);
        registerReceiver(mDictionaryPackInstallReceiver, packageFilter);

        final IntentFilter newDictFilter = new IntentFilter();
        newDictFilter.addAction(DictionaryPackConstants.NEW_DICTIONARY_INTENT_ACTION);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(mDictionaryPackInstallReceiver, newDictFilter,
                    Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(mDictionaryPackInstallReceiver, newDictFilter);
        }

        final IntentFilter dictDumpFilter = new IntentFilter();
        dictDumpFilter.addAction(DictionaryDumpBroadcastReceiver.DICTIONARY_DUMP_INTENT_ACTION);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(mDictionaryDumpBroadcastReceiver, dictDumpFilter,
                    Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(mDictionaryDumpBroadcastReceiver, dictDumpFilter);
        }

        final IntentFilter hideSoftInputFilter = new IntentFilter();
        hideSoftInputFilter.addAction(ACTION_HIDE_SOFT_INPUT);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(mHideSoftInputReceiver, hideSoftInputFilter,
                    PERMISSION_HIDE_SOFT_INPUT, null /* scheduler */, Context.RECEIVER_EXPORTED);
        } else {
            registerReceiver(mHideSoftInputReceiver, hideSoftInputFilter,
                    PERMISSION_HIDE_SOFT_INPUT, null /* scheduler */);
        }

        StatsUtils.onCreate(mSettings.getCurrent(), mRichImm);
        PreferenceManager.getDefaultSharedPreferences(this)
                .registerOnSharedPreferenceChangeListener(mQrboardPrefListener);
    }

    // Has to be package-visible for unit tests
    @UsedForTesting
    void loadSettings() {
        final Locale locale = mRichImm.getCurrentSubtypeLocale();
        final EditorInfo editorInfo = getCurrentInputEditorInfo();
        final InputAttributes inputAttributes = new InputAttributes(
                editorInfo, isFullscreenMode(), getPackageName());
        mSettings.loadSettings(this, locale, inputAttributes);
        final SettingsValues currentSettingsValues = mSettings.getCurrent();
        AudioAndHapticFeedbackManager.getInstance().onSettingsChanged(currentSettingsValues);
        // This method is called on startup and language switch, before the new layout has
        // been displayed. Opening dictionaries never affects responsivity as dictionaries are
        // asynchronously loaded.
        if (!mHandler.hasPendingReopenDictionaries()) {
            resetDictionaryFacilitator(locale);
        }
        refreshPersonalizationDictionarySession(currentSettingsValues);
        resetDictionaryFacilitatorIfNecessary();
        mStatsUtilsManager.onLoadSettings(this /* context */, currentSettingsValues);
    }

    private void refreshPersonalizationDictionarySession(
            final SettingsValues currentSettingsValues) {
        if (!currentSettingsValues.mUsePersonalizedDicts) {
            // Remove user history dictionaries.
            PersonalizationHelper.removeAllUserHistoryDictionaries(this);
            mDictionaryFacilitator.clearUserHistoryDictionary(this);
        }
    }

    // Note that this method is called from a non-UI thread.
    @Override
    public void onUpdateMainDictionaryAvailability(final boolean isMainDictionaryAvailable) {
        final MainKeyboardView mainKeyboardView = mKeyboardSwitcher.getMainKeyboardView();
        if (mainKeyboardView != null) {
            mainKeyboardView.setMainDictionaryAvailability(isMainDictionaryAvailable);
        }
        if (mHandler.hasPendingWaitForDictionaryLoad()) {
            mHandler.cancelWaitForDictionaryLoad();
            mHandler.postResumeSuggestions(false /* shouldDelay */);
        }
    }

    void resetDictionaryFacilitatorIfNecessary() {
        final Locale subtypeSwitcherLocale = mRichImm.getCurrentSubtypeLocale();
        final Locale subtypeLocale;
        if (subtypeSwitcherLocale == null) {
            // This happens in very rare corner cases - for example, immediately after a switch
            // to LatinIME has been requested, about a frame later another switch happens. In this
            // case, we are about to go down but we still don't know it, however the system tells
            // us there is no current subtype.
            Log.e(TAG, "System is reporting no current subtype.");
            subtypeLocale = getResources().getConfiguration().locale;
        } else {
            subtypeLocale = subtypeSwitcherLocale;
        }
        if (mDictionaryFacilitator.isForLocale(subtypeLocale)
                && mDictionaryFacilitator.isForAccount(mSettings.getCurrent().mAccount)) {
            return;
        }
        resetDictionaryFacilitator(subtypeLocale);
    }

    /**
     * Reset the facilitator by loading dictionaries for the given locale and
     * the current settings values.
     *
     * @param locale the locale
     */
    // TODO: make sure the current settings always have the right locales, and read from them.
    private void resetDictionaryFacilitator(final Locale locale) {
        final SettingsValues settingsValues = mSettings.getCurrent();
        mDictionaryFacilitator.resetDictionaries(this /* context */, locale,
                settingsValues.mUseContactsDict, settingsValues.mUsePersonalizedDicts,
                false /* forceReloadMainDictionary */,
                settingsValues.mAccount, "" /* dictNamePrefix */,
                this /* DictionaryInitializationListener */);
        if (settingsValues.mAutoCorrectionEnabledPerUserSettings) {
            mInputLogic.mSuggest.setAutoCorrectionThreshold(
                    settingsValues.mAutoCorrectionThreshold);
        }
        mInputLogic.mSuggest.setPlausibilityThreshold(settingsValues.mPlausibilityThreshold);
    }

    /**
     * Reset suggest by loading the main dictionary of the current locale.
     */
    /* package private */ void resetSuggestMainDict() {
        final SettingsValues settingsValues = mSettings.getCurrent();
        mDictionaryFacilitator.resetDictionaries(this /* context */,
                mDictionaryFacilitator.getLocale(), settingsValues.mUseContactsDict,
                settingsValues.mUsePersonalizedDicts,
                true /* forceReloadMainDictionary */,
                settingsValues.mAccount, "" /* dictNamePrefix */,
                this /* DictionaryInitializationListener */);
    }

    @Override
    public void onDestroy() {
        cancelQrboardDictation();
        mQrboardVoice.close();
        stopQrboardServer();
        mDictionaryFacilitator.closeDictionaries();
        PreferenceManager.getDefaultSharedPreferences(this)
                .unregisterOnSharedPreferenceChangeListener(mQrboardPrefListener);
        mQrboardMainHandler.removeCallbacks(mRefreshQrboardOptions);
        mSettings.onDestroy();
        unregisterReceiver(mHideSoftInputReceiver);
        unregisterReceiver(mRingerModeChangeReceiver);
        unregisterReceiver(mDictionaryPackInstallReceiver);
        unregisterReceiver(mDictionaryDumpBroadcastReceiver);
        mStatsUtilsManager.onDestroy(this /* context */);
        super.onDestroy();
    }

    @UsedForTesting
    public void recycle() {
        unregisterReceiver(mDictionaryPackInstallReceiver);
        unregisterReceiver(mDictionaryDumpBroadcastReceiver);
        unregisterReceiver(mRingerModeChangeReceiver);
        mInputLogic.recycle();
    }

    private boolean isImeSuppressedByHardwareKeyboard() {
        final KeyboardSwitcher switcher = KeyboardSwitcher.getInstance();
        return !onEvaluateInputViewShown() && switcher.isImeSuppressedByHardwareKeyboard(
                mSettings.getCurrent(), switcher.getKeyboardSwitchState());
    }

    @Override
    public void onConfigurationChanged(final Configuration conf) {
        SettingsValues settingsValues = mSettings.getCurrent();
        if (settingsValues.mDisplayOrientation != conf.orientation) {
            mHandler.startOrientationChanging();
            mInputLogic.onOrientationChange(mSettings.getCurrent());
        }
        if (settingsValues.mHasHardwareKeyboard != Settings.readHasHardwareKeyboard(conf)) {
            // If the state of having a hardware keyboard changed, then we want to reload the
            // settings to adjust for that.
            // TODO: we should probably do this unconditionally here, rather than only when we
            // have a change in hardware keyboard configuration.
            loadSettings();
            settingsValues = mSettings.getCurrent();
            if (isImeSuppressedByHardwareKeyboard()) {
                // We call cleanupInternalStateForFinishInput() because it's the right thing to do;
                // however, it seems at the moment the framework is passing us a seemingly valid
                // but actually non-functional InputConnection object. So if this bug ever gets
                // fixed we'll be able to remove the composition, but until it is this code is
                // actually not doing much.
                cleanupInternalStateForFinishInput();
            }
        }
        super.onConfigurationChanged(conf);
    }

    @Override
    public void onInitializeInterface() {
        mDisplayContext = getDisplayContext();
        mKeyboardSwitcher.updateKeyboardTheme(mDisplayContext);
    }

    /**
     * Returns the context object whose resources are adjusted to match the metrics of the display.
     *
     * Note that before {@link android.os.Build.VERSION_CODES#KITKAT}, there is no way to support
     * multi-display scenarios, so the context object will just return the IME context itself.
     *
     * With initiating multi-display APIs from {@link android.os.Build.VERSION_CODES#KITKAT}, the
     * context object has to return with re-creating the display context according the metrics
     * of the display in runtime.
     *
     * Starts from {@link android.os.Build.VERSION_CODES#S_V2}, the returning context object has
     * became to IME context self since it ends up capable of updating its resources internally.
     *
     * @see android.content.Context#createDisplayContext(Display)
     */
    private @NonNull Context getDisplayContext() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.KITKAT) {
            // createDisplayContext is not available.
            return this;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S_V2) {
            // IME context sources is now managed by WindowProviderService from Android 12L.
            return this;
        }
        // An issue in Q that non-activity components Resources / DisplayMetrics in
        // Context doesn't well updated when the IME window moving to external display.
        // Currently we do a workaround is to create new display context directly and re-init
        // keyboard layout with this context.
        final WindowManager wm = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
        return createDisplayContext(wm.getDefaultDisplay());
    }

    @Override
    public View onCreateInputView() {
        StatsUtils.onCreateInputView();
        final View inputView = mKeyboardSwitcher.onCreateInputView(mDisplayContext,
                mIsHardwareAcceleratedDrawingEnabled);
        mQrboardPanel = inputView.findViewById(R.id.qrboard_panel);
        return inputView;
    }

    @Override
    public void setInputView(final View view) {
        super.setInputView(view);
        mInputView = view;
        mQrboardPanel = view.findViewById(R.id.qrboard_panel);
        applyQrboardTransparency();
        mInsetsUpdater = ViewOutlineProviderCompatUtils.setInsetsOutlineProvider(view);
        updateSoftInputWindowLayoutParameters();
        mSuggestionStripView = (SuggestionStripView)view.findViewById(R.id.suggestion_strip_view);
        if (hasSuggestionStripView()) {
            mSuggestionStripView.setListener(this, view);
            mSuggestionStripView.setVoiceIconColor(mQrboardVoiceIconColor);
        }
        final MainKeyboardView keyboard = mKeyboardSwitcher.getMainKeyboardView();
        if (keyboard != null) keyboard.setQrboardVoiceIconColor(mQrboardVoiceIconColor);
    }

    @Override
    public void setCandidatesView(final View view) {
        // To ensure that CandidatesView will never be set.
    }

    @Override
    public void onStartInput(final EditorInfo editorInfo, final boolean restarting) {
        cancelQrboardDictation();
        // Preserve the pairing token, but do not extend the hidden-server grace period merely
        // because another safe editor receives focus. onStartInputView cancels the stop timer.
        if (!isQrboardSafeEditor(editorInfo)) {
            // Never leave remote text entry available for password or otherwise unsafe fields.
            stopQrboardServer();
        }
        mHandler.onStartInput(editorInfo, restarting);
    }

    @Override
    public void onStartInputView(final EditorInfo editorInfo, final boolean restarting) {
        mQrboardInputViewActive = true;
        mQrboardMainHandler.removeCallbacks(mQrboardStopAfterHiddenGrace);
        cancelTvDpadLongPress();
        // A restart of the same editor (e.g. after a context-menu operation) is not a new field.
        if (!restarting) {
            resetQrboardSelectionState();
            mQrboardManualEditing = false;
            final MainKeyboardView mainKeyboardView = mKeyboardSwitcher.getMainKeyboardView();
            if (mainKeyboardView != null) mainKeyboardView.clearDpadSelection();
        }
        mHandler.onStartInputView(editorInfo, restarting);
        mStatsUtilsManager.onStartInputView();
        if (isQrboardSafeEditor(editorInfo)) {
            final Locale locale = mRichImm == null ? null : mRichImm.getCurrentSubtypeLocale();
            mQrboardVoice.warmUp(locale == null ? "ru" : locale.getLanguage());
        }
    }

    @Override
    public void onFinishInputView(final boolean finishingInput) {
        cancelQrboardDictation();
        mQrboardInputViewActive = false;
        scheduleQrboardServerStop();
        cancelTvDpadLongPress();
        resetQrboardSelectionState();
        mQrboardManualEditing = false;
        final MainKeyboardView mainKeyboardView = mKeyboardSwitcher.getMainKeyboardView();
        if (mainKeyboardView != null) {
            mainKeyboardView.clearDpadSelection();
        }
        StatsUtils.onFinishInputView();
        mHandler.onFinishInputView(finishingInput);
        mStatsUtilsManager.onFinishInputView();
        mGestureConsumer = GestureConsumer.NULL_GESTURE_CONSUMER;
    }

    @Override
    public void onFinishInput() {
        cancelQrboardDictation();
        mQrboardInputViewActive = false;
        // Search/Enter commonly finishes one editor before the next field is opened.
        // Keep the HTTP endpoint alive briefly; onStartInput cancels this stop for a new
        // safe field. The pairing token remains stable even if the grace period expires.
        scheduleQrboardServerStop();
        mHandler.onFinishInput();
    }

    @Override
    public void onCurrentInputMethodSubtypeChanged(final InputMethodSubtype systemSubtype) {
        final InputMethodSubtype subtype=QrLanguages.current(this);
        if (subtype==null) return;
        cancelQrboardDictation();
        // Note that the calling sequence of onCreate() and onCurrentInputMethodSubtypeChanged()
        // is not guaranteed. It may even be called at the same time on a different thread.
        InputMethodSubtype oldSubtype = mRichImm.getCurrentSubtype().getRawSubtype();
        StatsUtils.onSubtypeChanged(oldSubtype, subtype);
        mRichImm.onSubtypeChanged(subtype);
        mInputLogic.onSubtypeChanged(SubtypeLocaleUtils.getCombiningRulesExtraValue(subtype),
                mSettings.getCurrent());
        loadKeyboard();
    }

    void onStartInputInternal(final EditorInfo editorInfo, final boolean restarting) {
        if (!restarting && mQrboardVoice.active()) cancelQrboardDictation();
        super.onStartInput(editorInfo, restarting);

    }

    @SuppressWarnings("deprecation")
    void onStartInputViewInternal(final EditorInfo editorInfo, final boolean restarting) {
        super.onStartInputView(editorInfo, restarting);

        mDictionaryFacilitator.onStartInput();
        // Switch to the null consumer to handle cases leading to early exit below, for which we
        // also wouldn't be consuming gesture data.
        mGestureConsumer = GestureConsumer.NULL_GESTURE_CONSUMER;
        mRichImm.refreshSubtypeCaches();
        final KeyboardSwitcher switcher = mKeyboardSwitcher;
        switcher.updateKeyboardTheme(mDisplayContext);
        final MainKeyboardView mainKeyboardView = switcher.getMainKeyboardView();
        // If we are starting input in a different text field from before, we'll have to reload
        // settings, so currentSettingsValues can't be final.
        SettingsValues currentSettingsValues = mSettings.getCurrent();

        if (editorInfo == null) {
            Log.e(TAG, "Null EditorInfo in onStartInputView()");
            if (DebugFlags.DEBUG_ENABLED) {
                throw new NullPointerException("Null EditorInfo in onStartInputView()");
            }
            return;
        }
        if (DebugFlags.DEBUG_ENABLED) {
            Log.d(TAG, "onStartInputView: editorInfo:"
                    + String.format("inputType=0x%08x imeOptions=0x%08x",
                            editorInfo.inputType, editorInfo.imeOptions));
            Log.d(TAG, "All caps = "
                    + ((editorInfo.inputType & InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS) != 0)
                    + ", sentence caps = "
                    + ((editorInfo.inputType & InputType.TYPE_TEXT_FLAG_CAP_SENTENCES) != 0)
                    + ", word caps = "
                    + ((editorInfo.inputType & InputType.TYPE_TEXT_FLAG_CAP_WORDS) != 0));
        }
        Log.i(TAG, "Starting input. Cursor position = "
                + editorInfo.initialSelStart + "," + editorInfo.initialSelEnd);
        // TODO: Consolidate these checks with {@link InputAttributes}.
        if (InputAttributes.inPrivateImeOptions(null, NO_MICROPHONE_COMPAT, editorInfo)) {
            Log.w(TAG, "Deprecated private IME option specified: " + editorInfo.privateImeOptions);
            Log.w(TAG, "Use " + getPackageName() + "." + NO_MICROPHONE + " instead");
        }
        if (InputAttributes.inPrivateImeOptions(getPackageName(), FORCE_ASCII, editorInfo)) {
            Log.w(TAG, "Deprecated private IME option specified: " + editorInfo.privateImeOptions);
            Log.w(TAG, "Use EditorInfo.IME_FLAG_FORCE_ASCII flag instead");
        }

        // In landscape mode, this method gets called without the input view being created.
        if (mainKeyboardView == null) {
            return;
        }

        // Update to a gesture consumer with the current editor and IME state.
        mGestureConsumer = GestureConsumer.newInstance(editorInfo,
                mInputLogic.getPrivateCommandPerformer(),
                mRichImm.getCurrentSubtypeLocale(),
                switcher.getKeyboard());

        // Forward this event to the accessibility utilities, if enabled.
        final AccessibilityUtils accessUtils = AccessibilityUtils.getInstance();
        if (accessUtils.isTouchExplorationEnabled()) {
            accessUtils.onStartInputViewInternal(mainKeyboardView, editorInfo, restarting);
        }

        final boolean inputTypeChanged = !currentSettingsValues.isSameInputType(editorInfo);
        final boolean isDifferentTextField = !restarting || inputTypeChanged;

        StatsUtils.onStartInputView(editorInfo.inputType,
                Settings.getInstance().getCurrent().mDisplayOrientation,
                !isDifferentTextField);

        // The EditorInfo might have a flag that affects fullscreen mode.
        // Note: This call should be done by InputMethodService?
        updateFullscreenMode();

        // ALERT: settings have not been reloaded and there is a chance they may be stale.
        // In the practice, if it is, we should have gotten onConfigurationChanged so it should
        // be fine, but this is horribly confusing and must be fixed AS SOON AS POSSIBLE.

        // In some cases the input connection has not been reset yet and we can't access it. In
        // this case we will need to call loadKeyboard() later, when it's accessible, so that we
        // can go into the correct mode, so we need to do some housekeeping here.
        final boolean needToCallLoadKeyboardLater;
        final Suggest suggest = mInputLogic.mSuggest;
        if (!isImeSuppressedByHardwareKeyboard()) {
            // The app calling setText() has the effect of clearing the composing
            // span, so we should reset our state unconditionally, even if restarting is true.
            // We also tell the input logic about the combining rules for the current subtype, so
            // it can adjust its combiners if needed.
            mInputLogic.startInput(mRichImm.getCombiningRulesExtraValueOfCurrentSubtype(),
                    currentSettingsValues);

            resetDictionaryFacilitatorIfNecessary();

            // TODO[IL]: Can the following be moved to InputLogic#startInput?
            if (!mInputLogic.mConnection.resetCachesUponCursorMoveAndReturnSuccess(
                    editorInfo.initialSelStart, editorInfo.initialSelEnd,
                    false /* shouldFinishComposition */)) {
                // Sometimes, while rotating, for some reason the framework tells the app we are not
                // connected to it and that means we can't refresh the cache. In this case, schedule
                // a refresh later.
                // We try resetting the caches up to 5 times before giving up.
                mHandler.postResetCaches(isDifferentTextField, 5 /* remainingTries */);
                // mLastSelection{Start,End} are reset later in this method, no need to do it here
                needToCallLoadKeyboardLater = true;
            } else {
                // When rotating, and when input is starting again in a field from where the focus
                // didn't move (the keyboard having been closed with the back key),
                // initialSelStart and initialSelEnd sometimes are lying. Make a best effort to
                // work around this bug.
                mInputLogic.mConnection.tryFixLyingCursorPosition();
                mHandler.postResumeSuggestionsForStartInput(true /* shouldDelay */);
                needToCallLoadKeyboardLater = false;
            }
        } else {
            // If we have a hardware keyboard we don't need to call loadKeyboard later anyway.
            needToCallLoadKeyboardLater = false;
        }

        if (isDifferentTextField ||
                !currentSettingsValues.hasSameOrientation(getResources().getConfiguration())) {
            loadSettings();
        }
        if (isDifferentTextField) {
            mainKeyboardView.closing();
            currentSettingsValues = mSettings.getCurrent();

            if (currentSettingsValues.mAutoCorrectionEnabledPerUserSettings) {
                suggest.setAutoCorrectionThreshold(
                        currentSettingsValues.mAutoCorrectionThreshold);
            }
            suggest.setPlausibilityThreshold(currentSettingsValues.mPlausibilityThreshold);

            switcher.loadKeyboard(editorInfo, currentSettingsValues, getCurrentAutoCapsState(),
                    getCurrentRecapitalizeState());
            if (needToCallLoadKeyboardLater) {
                // If we need to call loadKeyboard again later, we need to save its state now. The
                // later call will be done in #retryResetCaches.
                switcher.saveKeyboardState();
            }
        } else if (switcher.getKeyboard() != null
                && switcher.getKeyboard().mId.mHasShortcutKey != mSettings.getCurrent().mShowsVoiceInputKey) {
            switcher.loadKeyboard(editorInfo, mSettings.getCurrent(), getCurrentAutoCapsState(),
                    getCurrentRecapitalizeState());
        } else if (restarting) {
            // TODO: Come up with a more comprehensive way to reset the keyboard layout when
            // a keyboard layout set doesn't get reloaded in this method.
            switcher.resetKeyboardStateToAlphabet(getCurrentAutoCapsState(),
                    getCurrentRecapitalizeState());
            // In apps like Talk, we come here when the text is sent and the field gets emptied and
            // we need to re-evaluate the shift state, but not the whole layout which would be
            // disruptive.
            // Space state must be updated before calling updateShiftState
            switcher.requestUpdatingShiftState(getCurrentAutoCapsState(),
                    getCurrentRecapitalizeState());
        }
        // This will set the punctuation suggestions if next word suggestion is off;
        // otherwise it will clear the suggestion strip.
        setNeutralSuggestionStrip();

        mHandler.cancelUpdateSuggestionStrip();

        mainKeyboardView.setMainDictionaryAvailability(
                mDictionaryFacilitator.hasAtLeastOneInitializedMainDictionary());
        mainKeyboardView.setKeyPreviewPopupEnabled(currentSettingsValues.mKeyPreviewPopupOn,
                currentSettingsValues.mKeyPreviewPopupDismissDelay);
        mainKeyboardView.setSlidingKeyInputPreviewEnabled(
                currentSettingsValues.mSlidingKeyInputPreviewEnabled);
        mainKeyboardView.setGestureHandlingEnabledByUser(
                currentSettingsValues.mGestureInputEnabled,
                currentSettingsValues.mGestureTrailEnabled,
                currentSettingsValues.mGestureFloatingPreviewTextEnabled);

        updateQrboardStrip(mSettings.getCurrent());
        logQrboardLayout();
        updateQrboardPanel(editorInfo);
        applyQrboardTransparency();
        mainKeyboardView.initializeDpadFocus();

        if (TRACE) Debug.startMethodTracing("/data/trace/latinime");
    }

    @Override
    public void onWindowShown() {
        super.onWindowShown();
        final MainKeyboardView mainKeyboardView = mKeyboardSwitcher.getMainKeyboardView();
        if (mainKeyboardView != null) mainKeyboardView.initializeDpadFocus();
        applyQrboardTransparency();
        updateNavigationBarColor();
    }

    @Override
    public void onWindowHidden() {
        cancelQrboardDictation();
        mQrboardInputViewActive = false;
        cancelTvDpadLongPress();
        scheduleQrboardServerStop();
        super.onWindowHidden();
        final MainKeyboardView mainKeyboardView = mKeyboardSwitcher.getMainKeyboardView();
        if (mainKeyboardView != null) {
            mainKeyboardView.closing();
        }
    }

    void onFinishInputInternal() {
        super.onFinishInput();

        mDictionaryFacilitator.onFinishInput(this);
        final MainKeyboardView mainKeyboardView = mKeyboardSwitcher.getMainKeyboardView();
        if (mainKeyboardView != null) {
            mainKeyboardView.closing();
        }
    }

    void onFinishInputViewInternal(final boolean finishingInput) {
        if (!mQrboardInputViewActive) scheduleQrboardServerStop();
        super.onFinishInputView(finishingInput);
        cleanupInternalStateForFinishInput();
    }

    private void cleanupInternalStateForFinishInput() {
        // Remove pending messages related to update suggestions
        mHandler.cancelUpdateSuggestionStrip();
        // Should do the following in onFinishInputInternal but until JB MR2 it's not called :(
        mInputLogic.finishInput();
    }

    protected void deallocateMemory() {
        mKeyboardSwitcher.deallocateMemory();
    }

    @Override
    public void onUpdateSelection(final int oldSelStart, final int oldSelEnd,
            final int newSelStart, final int newSelEnd,
            final int composingSpanStart, final int composingSpanEnd) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd,
                composingSpanStart, composingSpanEnd);
        if (DebugFlags.DEBUG_ENABLED) {
            Log.i(TAG, "onUpdateSelection: oss=" + oldSelStart + ", ose=" + oldSelEnd
                    + ", nss=" + newSelStart + ", nse=" + newSelEnd
                    + ", cs=" + composingSpanStart + ", ce=" + composingSpanEnd);
        }

        // This call happens whether our view is displayed or not, but if it's not then we should
        // not attempt recorrection. This is true even with a hardware keyboard connected: if the
        // view is not displayed we have no means of showing suggestions anyway, and if it is then
        // we want to show suggestions anyway.
        final SettingsValues settingsValues = mSettings.getCurrent();
        if (isInputViewShown() && mQrboardManualEditing) {
            if (!mInputLogic.mConnection.isBelatedExpectedUpdate(oldSelStart, newSelStart,
                    oldSelEnd, newSelEnd)) {
                mInputLogic.resetForQrboardManualEdit(newSelStart, newSelEnd);
            }
            return;
        }
        if (isInputViewShown()
                && mInputLogic.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd,
                        settingsValues)) {
            mKeyboardSwitcher.requestUpdatingShiftState(getCurrentAutoCapsState(),
                    getCurrentRecapitalizeState());
        }
    }

    /**
     * This is called when the user has clicked on the extracted text view,
     * when running in fullscreen mode.  The default implementation hides
     * the suggestions view when this happens, but only if the extracted text
     * editor has a vertical scroll bar because its text doesn't fit.
     * Here we override the behavior due to the possibility that a re-correction could
     * cause the suggestions strip to disappear and re-appear.
     */
    @Override
    public void onExtractedTextClicked() {
        if (mSettings.getCurrent().needsToLookupSuggestions()) {
            return;
        }

        super.onExtractedTextClicked();
    }

    /**
     * This is called when the user has performed a cursor movement in the
     * extracted text view, when it is running in fullscreen mode.  The default
     * implementation hides the suggestions view when a vertical movement
     * happens, but only if the extracted text editor has a vertical scroll bar
     * because its text doesn't fit.
     * Here we override the behavior due to the possibility that a re-correction could
     * cause the suggestions strip to disappear and re-appear.
     */
    @Override
    public void onExtractedCursorMovement(final int dx, final int dy) {
        if (mSettings.getCurrent().needsToLookupSuggestions()) {
            return;
        }

        super.onExtractedCursorMovement(dx, dy);
    }

    @Override
    public void hideWindow() {
        mKeyboardSwitcher.onHideWindow();

        if (TRACE) Debug.stopMethodTracing();
        if (isShowingOptionDialog()) {
            mOptionsDialog.dismiss();
            mOptionsDialog = null;
        }
        super.hideWindow();
    }

    @Override
    public void onDisplayCompletions(final CompletionInfo[] applicationSpecifiedCompletions) {
        if (DebugFlags.DEBUG_ENABLED) {
            Log.i(TAG, "Received completions:");
            if (applicationSpecifiedCompletions != null) {
                for (int i = 0; i < applicationSpecifiedCompletions.length; i++) {
                    Log.i(TAG, "  #" + i + ": " + applicationSpecifiedCompletions[i]);
                }
            }
        }
        if (!mSettings.getCurrent().isApplicationSpecifiedCompletionsOn()) {
            return;
        }
        // If we have an update request in flight, we need to cancel it so it does not override
        // these completions.
        if ((applicationSpecifiedCompletions == null || applicationSpecifiedCompletions.length == 0)
                && mSettings.getCurrent().needsToLookupSuggestions()) {
            mHandler.postUpdateSuggestionStrip(SuggestedWords.INPUT_STYLE_TYPING);
            return;
        }
        mHandler.cancelUpdateSuggestionStrip();
        if (applicationSpecifiedCompletions == null) {
            setNeutralSuggestionStrip();
            return;
        }

        final ArrayList<SuggestedWords.SuggestedWordInfo> applicationSuggestedWords =
                SuggestedWords.getFromApplicationSpecifiedCompletions(
                        applicationSpecifiedCompletions);
        final SuggestedWords suggestedWords = new SuggestedWords(applicationSuggestedWords,
                null /* rawSuggestions */,
                null /* typedWord */,
                false /* typedWordValid */,
                false /* willAutoCorrect */,
                false /* isObsoleteSuggestions */,
                SuggestedWords.INPUT_STYLE_APPLICATION_SPECIFIED /* inputStyle */,
                SuggestedWords.NOT_A_SEQUENCE_NUMBER);
        // When in fullscreen mode, show completions generated by the application forcibly
        setSuggestedWords(suggestedWords);
    }

    @Override
    public void onComputeInsets(final InputMethodService.Insets outInsets) {
        super.onComputeInsets(outInsets);
        // This method may be called before {@link #setInputView(View)}.
        if (mInputView == null) {
            return;
        }
        final SettingsValues settingsValues = mSettings.getCurrent();
        final View visibleKeyboardView = mKeyboardSwitcher.getVisibleKeyboardView();
        if (visibleKeyboardView == null || !hasSuggestionStripView()) {
            return;
        }
        final int inputHeight = mInputView.getHeight();
        if (isImeSuppressedByHardwareKeyboard() && !visibleKeyboardView.isShown()) {
            // If there is a hardware keyboard and a visible software keyboard view has been hidden,
            // no visual element will be shown on the screen.
            outInsets.contentTopInsets = inputHeight;
            outInsets.visibleTopInsets = inputHeight;
            mInsetsUpdater.setInsets(outInsets);
            return;
        }
        final int suggestionsHeight = (!mKeyboardSwitcher.isShowingEmojiPalettes()
                && mSuggestionStripView.getVisibility() == View.VISIBLE)
                ? mSuggestionStripView.getHeight() : 0;
        final int visibleTopY = inputHeight - visibleKeyboardView.getHeight() - suggestionsHeight;
        mSuggestionStripView.setMoreSuggestionsHeight(visibleTopY);
        // Need to set expanded touchable region only if a keyboard view is being shown.
        if (visibleKeyboardView.isShown()) {
            final int touchLeft = 0;
            final int touchTop = mKeyboardSwitcher.isShowingMoreKeysPanel() ? 0 : visibleTopY;
            final int touchRight = !mKeyboardSwitcher.isShowingEmojiPalettes()
                    && mQrboardPanel != null && mQrboardPanel.getVisibility() == View.VISIBLE
                    ? mQrboardPanel.getWidth() + visibleKeyboardView.getWidth()
                    : visibleKeyboardView.getWidth();
            final int touchBottom = inputHeight;
            outInsets.touchableInsets = InputMethodService.Insets.TOUCHABLE_INSETS_REGION;
            outInsets.touchableRegion.set(touchLeft, touchTop, touchRight, touchBottom);
        }
        outInsets.contentTopInsets = visibleTopY;
        outInsets.visibleTopInsets = visibleTopY;
        mInsetsUpdater.setInsets(outInsets);
    }

    public void startShowingInputView(final boolean needsToLoadKeyboard) {
        mIsExecutingStartShowingInputView = true;
        // This {@link #showWindow(boolean)} will eventually call back
        // {@link #onEvaluateInputViewShown()}.
        showWindow(true /* showInput */);
        mIsExecutingStartShowingInputView = false;
        if (needsToLoadKeyboard) {
            loadKeyboard();
        }
    }

    public void stopShowingInputView() {
        showWindow(false /* showInput */);
    }

    @Override
    public boolean onShowInputRequested(final int flags, final boolean configChange) {
        if (isImeSuppressedByHardwareKeyboard()) {
            return true;
        }
        return super.onShowInputRequested(flags, configChange);
    }

    @Override
    public boolean onEvaluateInputViewShown() {
        if (mIsExecutingStartShowingInputView) {
            return true;
        }
        return super.onEvaluateInputViewShown();
    }

    @Override
    public boolean onEvaluateFullscreenMode() {
        final SettingsValues settingsValues = mSettings.getCurrent();
        if (isImeSuppressedByHardwareKeyboard()) {
            // If there is a hardware keyboard, disable full screen mode.
            return false;
        }
        // Reread resource value here, because this method is called by the framework as needed.
        final boolean isFullscreenModeAllowed = Settings.readUseFullscreenMode(getResources());
        if (super.onEvaluateFullscreenMode() && isFullscreenModeAllowed) {
            // TODO: Remove this hack. Actually we should not really assume NO_EXTRACT_UI
            // implies NO_FULLSCREEN. However, the framework mistakenly does.  i.e. NO_EXTRACT_UI
            // without NO_FULLSCREEN doesn't work as expected. Because of this we need this
            // hack for now.  Let's get rid of this once the framework gets fixed.
            final EditorInfo ei = getCurrentInputEditorInfo();
            return !(ei != null && ((ei.imeOptions & EditorInfo.IME_FLAG_NO_EXTRACT_UI) != 0));
        }
        return false;
    }

    @Override
    public void updateFullscreenMode() {
        super.updateFullscreenMode();
        updateSoftInputWindowLayoutParameters();
    }

    private void updateSoftInputWindowLayoutParameters() {
        // Override layout parameters to expand {@link SoftInputWindow} to the entire screen.
        // See {@link InputMethodService#setinputView(View)} and
        // {@link SoftInputWindow#updateWidthHeight(WindowManager.LayoutParams)}.
        final Window window = getWindow().getWindow();
        ViewLayoutUtils.updateLayoutHeightOf(window, LayoutParams.MATCH_PARENT);
        // This method may be called before {@link #setInputView(View)}.
        if (mInputView != null) {
            // In non-fullscreen mode, {@link InputView} and its parent inputArea should expand to
            // the entire screen and be placed at the bottom of {@link SoftInputWindow}.
            // In fullscreen mode, these shouldn't expand to the entire screen and should be
            // coexistent with {@link #mExtractedArea} above.
            // See {@link InputMethodService#setInputView(View) and
            // com.android.internal.R.layout.input_method.xml.
            final int layoutHeight = isFullscreenMode()
                    ? LayoutParams.WRAP_CONTENT : LayoutParams.MATCH_PARENT;
            final View inputArea = window.findViewById(android.R.id.inputArea);
            ViewLayoutUtils.updateLayoutHeightOf(inputArea, layoutHeight);
            ViewLayoutUtils.updateLayoutGravityOf(inputArea, Gravity.BOTTOM);
            ViewLayoutUtils.updateLayoutHeightOf(mInputView, layoutHeight);
        }
    }

    int getCurrentAutoCapsState() {
        return mInputLogic.getCurrentAutoCapsState(mSettings.getCurrent());
    }

    int getCurrentRecapitalizeState() {
        return mInputLogic.getCurrentRecapitalizeState();
    }

    /**
     * @param codePoints code points to get coordinates for.
     * @return x,y coordinates for this keyboard, as a flattened array.
     */
    public int[] getCoordinatesForCurrentKeyboard(final int[] codePoints) {
        final Keyboard keyboard = mKeyboardSwitcher.getKeyboard();
        if (null == keyboard) {
            return CoordinateUtils.newCoordinateArray(codePoints.length,
                    Constants.NOT_A_COORDINATE, Constants.NOT_A_COORDINATE);
        }
        return keyboard.getCoordinates(codePoints);
    }

    // Callback for the {@link SuggestionStripView}, to call when the important notice strip is
    // pressed.
    @Override
    public void showImportantNoticeContents() {
        PermissionsManager.get(this).requestPermissions(
                this /* PermissionsResultCallback */,
                null /* activity */, permission.READ_CONTACTS);
    }

    @Override
    public void onRequestPermissionsResult(boolean allGranted) {
        ImportantNoticeUtils.updateContactsNoticeShown(this /* context */);
        setNeutralSuggestionStrip();
    }

    public void displaySettingsDialog() {
        if (isShowingOptionDialog()) {
            return;
        }
        showSubtypeSelectorAndSettings();
    }

    @Override
    public boolean onCustomRequest(final int requestCode) {
        if (isShowingOptionDialog()) return false;
        switch (requestCode) {
        case Constants.CUSTOM_CODE_SHOW_INPUT_METHOD_PICKER:
            if (mRichImm.hasMultipleEnabledIMEsOrSubtypes(true /* include aux subtypes */)) {
                mRichImm.getInputMethodManager().showInputMethodPicker();
                return true;
            }
            return false;
        }
        return false;
    }

    @Override
    public void onMovePointer(int steps) {
        if (steps < 0) {
            int availableCharacters =
                getCurrentInputConnection().getTextBeforeCursor(MAX_SPACESLIDE_CHARS, 0).length();
            steps = availableCharacters < -steps ? -availableCharacters : steps;
        } else if (steps > 0) {
            int availableCharacters =
                getCurrentInputConnection().getTextAfterCursor(MAX_SPACESLIDE_CHARS, 0).length();
            steps = availableCharacters < steps ? availableCharacters : steps;
        } else {
            return;
        }

        int newPosition = mInputLogic.mConnection.getExpectedSelectionStart() + steps;
        getCurrentInputConnection().setSelection(newPosition, newPosition);
    }

    private boolean isShowingOptionDialog() {
        return mOptionsDialog != null && mOptionsDialog.isShowing();
    }

    public void switchLanguage(final InputMethodSubtype subtype) {
        final IBinder token = getWindow().getWindow().getAttributes().token;
        mRichImm.setInputMethodAndSubtype(token, subtype);
    }

    // TODO: Revise the language switch key behavior to make it much smarter and more reasonable.
    public void switchToNextSubtype() {
        InputMethodSubtype next=QrLanguages.next(this);
        if(next!=null) onCurrentInputMethodSubtypeChanged(next);
    }

    private static boolean isQrboardEditingKey(final int code) {
        return code <= Constants.CODE_CURSOR_LEFT
                && code >= Constants.CODE_CLEAR_ALL;
    }

    private void resetQrboardSelectionState() {
        mQrboardTextSelectionMode = false;
        mQrboardSelectionAnchor = Constants.NOT_A_CURSOR_POSITION;
        mQrboardSelectionActive = Constants.NOT_A_CURSOR_POSITION;
    }

    // ExtractedText offsets are relative to its startOffset. Keep the actual editor selection
    // separate from the active end of a selection; editors may normalize reversed ranges.
    private ExtractedText getQrboardExtractedText(final InputConnection input) {
        final ExtractedTextRequest request = new ExtractedTextRequest();
        request.hintMaxChars = 100000;
        request.hintMaxLines = 10000;
        return input.getExtractedText(request, 0);
    }

    private int[] getQrboardSelection(final ExtractedText extracted) {
        if (extracted != null && extracted.text != null && extracted.startOffset >= 0
                && extracted.selectionStart >= 0 && extracted.selectionEnd >= 0
                && extracted.selectionStart <= extracted.text.length()
                && extracted.selectionEnd <= extracted.text.length()
                && extracted.partialStartOffset < 0) {
            return new int[] {extracted.startOffset + extracted.selectionStart,
                    extracted.startOffset + extracted.selectionEnd};
        }
        return new int[] {mInputLogic.mConnection.getExpectedSelectionStart(),
                mInputLogic.mConnection.getExpectedSelectionEnd()};
    }

    private void prepareQrboardManualEdit(final InputConnection input) {
        mQrboardManualEditing = true;
        mHandler.cancelQrboardRecorrection();
        // Finish composition before moving the caret, not after. Otherwise a composing word
        // retained by LatinIME can move the caret back to the end on the next key press.
        input.finishComposingText();
        final int[] selection = getQrboardSelection(getQrboardExtractedText(input));
        mInputLogic.resetForQrboardManualEdit(selection[0], selection[1]);
    }

    private void syncQrboardManualEdit(final InputConnection input) {
        final int[] selection = getQrboardSelection(getQrboardExtractedText(input));
        mInputLogic.resetForQrboardManualEdit(selection[0], selection[1]);
    }

    private boolean setQrboardManualSelection(final InputConnection input,
            final int start, final int end) {
        if (!input.setSelection(start, end)) return false;
        mInputLogic.resetForQrboardManualEdit(start, end);
        return true;
    }

    private void finishQrboardManualEditing() {
        final InputConnection input = getCurrentInputConnection();
        if (input != null) prepareQrboardManualEdit(input);
        resetQrboardSelectionState();
        mQrboardManualEditing = false;
    }

    private boolean handleQrboardEditingKey(final int code) {
        switch (code) {
            case Constants.CODE_CURSOR_LEFT:
                moveQrboardCursor(false);
                return true;
            case Constants.CODE_CURSOR_RIGHT:
                moveQrboardCursor(true);
                return true;
            case Constants.CODE_SELECT_TEXT:
                startQrboardTextSelection();
                return true;
            case Constants.CODE_SELECT_ALL:
                selectAllQrboardText();
                return true;
            case Constants.CODE_COPY:
                copyQrboardSelection(false /* cut */);
                return true;
            case Constants.CODE_CUT:
                copyQrboardSelection(true /* cut */);
                return true;
            case Constants.CODE_PASTE:
                pasteQrboardClipboard();
                return true;
            case Constants.CODE_CANCEL_SELECTION:
                cancelQrboardTextSelection(true /* collapseSelection */);
                return true;
            case Constants.CODE_CLEAR_ALL:
                // This key is activated only by the 300 ms TV OK hold timer.
                return true;
            default:
                return false;
        }
    }

    private void moveQrboardCursor(final boolean toRight) {
        final InputConnection input = getCurrentInputConnection();
        if (input == null) return;
        final ExtractedText extracted = getQrboardExtractedText(input);
        final int[] selection = getQrboardSelection(extracted);
        final int start = selection[0];
        final int end = selection[1];
        if (start < 0 || end < 0) {
            sendQrboardEditorArrow(toRight, mQrboardTextSelectionMode);
            return;
        }
        final int low = Math.min(start, end);
        final int high = Math.max(start, end);
        if (!mQrboardTextSelectionMode && low != high) {
            final int position = toRight ? high : low;
            setQrboardManualSelection(input, position, position);
            return;
        }

        // Maintain the anchor and active end independently of the editor's range ordering.
        if (mQrboardTextSelectionMode && (mQrboardSelectionAnchor < 0
                || mQrboardSelectionActive < 0
                || !QrboardCursorMath.matchesRange(mQrboardSelectionAnchor,
                        mQrboardSelectionActive, low, high))) {
            mQrboardSelectionAnchor = start;
            mQrboardSelectionActive = end;
        }
        final int cursor = mQrboardTextSelectionMode ? mQrboardSelectionActive : end;
        final int next;
        if (extracted != null && extracted.text != null && extracted.partialStartOffset < 0
                && cursor >= extracted.startOffset
                && cursor <= extracted.startOffset + extracted.text.length()
                && (toRight ? cursor < extracted.startOffset + extracted.text.length()
                            : cursor > extracted.startOffset)) {
            next = extracted.startOffset + QrboardCursorMath.step(extracted.text,
                    cursor - extracted.startOffset, toRight);
        } else {
            // getTextBeforeCursor/getTextAfterCursor refer to the outside of the selection,
            // not necessarily its active endpoint. For movement inside the selection use
            // the selected text itself, and for extension use the corresponding outside edge.
            final boolean inside = low != high && (toRight ? cursor == low : cursor == high);
            final CharSequence adjacent = inside ? input.getSelectedText(0)
                    : toRight ? input.getTextAfterCursor(2, 0) : input.getTextBeforeCursor(2, 0);
            next = QrboardCursorMath.stepAdjacent(cursor, adjacent, toRight);
        }
        if (next == cursor || next < 0) return;
        if (mQrboardTextSelectionMode) {
            if (setQrboardManualSelection(input, Math.min(mQrboardSelectionAnchor, next),
                    Math.max(mQrboardSelectionAnchor, next))) {
                mQrboardSelectionActive = next;
            }
        } else {
            setQrboardManualSelection(input, next, next);
        }
    }

    private void sendQrboardEditorArrow(final boolean toRight, final boolean extendSelection) {
        final InputConnection inputConnection = getCurrentInputConnection();
        if (inputConnection == null) return;
        final long now = SystemClock.uptimeMillis();
        final int keyCode = toRight ? KeyEvent.KEYCODE_DPAD_RIGHT : KeyEvent.KEYCODE_DPAD_LEFT;
        final int metaState = extendSelection ? KeyEvent.META_SHIFT_ON : 0;
        inputConnection.sendKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN,
                keyCode, 0, metaState));
        inputConnection.sendKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP,
                keyCode, 0, metaState));
    }

    private void startQrboardTextSelection() {
        final InputConnection input = getCurrentInputConnection();
        if (input == null) return;
        final int[] selection = getQrboardSelection(getQrboardExtractedText(input));
        final int cursor = selection[1];
        if (cursor < 0) {
            Toast.makeText(this, "Не удалось определить позицию курсора",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        if (selection[0] != cursor && !setQrboardManualSelection(input, cursor, cursor)) return;
        mQrboardSelectionAnchor = cursor;
        mQrboardSelectionActive = cursor;
        mQrboardTextSelectionMode = true;
        Toast.makeText(this, "Выделение: используйте стрелки влево и вправо",
                Toast.LENGTH_SHORT).show();
    }

    private void cancelQrboardTextSelection(final boolean collapseSelection) {
        final InputConnection input = getCurrentInputConnection();
        if (collapseSelection && input != null) {
            if (!mQrboardManualEditing) prepareQrboardManualEdit(input);
            final int[] selection = getQrboardSelection(getQrboardExtractedText(input));
            final int active = QrboardCursorMath.matchesRange(mQrboardSelectionAnchor,
                    mQrboardSelectionActive, selection[0], selection[1])
                    ? mQrboardSelectionActive : selection[1];
            if (active >= 0) setQrboardManualSelection(input, active, active);
        }
        resetQrboardSelectionState();
    }

    private void selectAllQrboardText() {
        final InputConnection inputConnection = getCurrentInputConnection();
        if (inputConnection == null) return;

        boolean selected = inputConnection.performContextMenuAction(android.R.id.selectAll);
        if (!selected) {
            final ExtractedTextRequest request = new ExtractedTextRequest();
            request.hintMaxChars = 100000;
            request.hintMaxLines = 10000;
            final ExtractedText extractedText = inputConnection.getExtractedText(request, 0);
            if (extractedText != null && extractedText.text != null) {
                final int start = Math.max(0, extractedText.startOffset);
                selected = inputConnection.setSelection(
                        start, start + extractedText.text.length());
            }
        }

        resetQrboardSelectionState();
        Toast.makeText(this, selected ? "Весь текст выделен"
                        : "Редактор не поддерживает выделение всего текста",
                Toast.LENGTH_SHORT).show();
    }

    private void copyQrboardSelection(final boolean cut) {
        final InputConnection inputConnection = getCurrentInputConnection();
        if (inputConnection == null) return;
        CharSequence selectedText = inputConnection.getSelectedText(0);
        final boolean hasSelection = (selectedText != null && selectedText.length() > 0)
                || mInputLogic.mConnection.hasSelection();
        if (!hasSelection) {
            Toast.makeText(this, "Сначала выделите текст", Toast.LENGTH_SHORT).show();
            return;
        }

        boolean handled = inputConnection.performContextMenuAction(
                cut ? android.R.id.cut : android.R.id.copy);
        if (!handled) {
            if (selectedText == null || selectedText.length() == 0) {
                selectedText = inputConnection.getSelectedText(0);
            }
            if (selectedText == null || selectedText.length() == 0) {
                Toast.makeText(this, "Редактор не предоставил выделенный текст",
                        Toast.LENGTH_SHORT).show();
                return;
            }
            final ClipboardManager clipboard =
                    (ClipboardManager)getSystemService(Context.CLIPBOARD_SERVICE);
            if (clipboard == null) return;
            clipboard.setPrimaryClip(ClipData.newPlainText("QRboard", selectedText));
            if (cut) {
                inputConnection.commitText("", 1);
            }
        }

        resetQrboardSelectionState();
        Toast.makeText(this, cut ? "Текст вырезан" : "Текст скопирован",
                Toast.LENGTH_SHORT).show();
    }

    private void pasteQrboardClipboard() {
        final InputConnection inputConnection = getCurrentInputConnection();
        if (inputConnection == null) return;

        if (inputConnection.performContextMenuAction(android.R.id.paste)) {
            resetQrboardSelectionState();
            Toast.makeText(this, "Вставка выполнена", Toast.LENGTH_SHORT).show();
            return;
        }

        final ClipboardManager clipboard =
                (ClipboardManager)getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard == null || !clipboard.hasPrimaryClip()) {
            Toast.makeText(this, "Буфер обмена пуст", Toast.LENGTH_SHORT).show();
            return;
        }
        final ClipData clip = clipboard.getPrimaryClip();
        if (clip == null || clip.getItemCount() == 0) {
            Toast.makeText(this, "Буфер обмена пуст", Toast.LENGTH_SHORT).show();
            return;
        }
        final CharSequence text = clip.getItemAt(0).coerceToText(this);
        if (text == null || text.length() == 0) {
            Toast.makeText(this, "В буфере нет текста", Toast.LENGTH_SHORT).show();
            return;
        }
        inputConnection.commitText(text, 1);
        resetQrboardSelectionState();
        Toast.makeText(this, "Текст вставлен", Toast.LENGTH_SHORT).show();
    }

    private boolean isQrboardSafeEditor(final EditorInfo editorInfo) {
        if (editorInfo == null) return false;
        final int typeClass = editorInfo.inputType & InputType.TYPE_MASK_CLASS;
        final int variation = editorInfo.inputType & InputType.TYPE_MASK_VARIATION;
        if (typeClass == InputType.TYPE_NULL) return false;
        if (typeClass == InputType.TYPE_CLASS_TEXT
                && (variation == InputType.TYPE_TEXT_VARIATION_PASSWORD
                || variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                || variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)) return false;
        return typeClass != InputType.TYPE_CLASS_NUMBER
                || variation != InputType.TYPE_NUMBER_VARIATION_PASSWORD;
    }

    public int getQrboardPanelWidth(final EditorInfo editorInfo, final int fullWidth) {
        final android.content.SharedPreferences prefs =
                PreferenceManager.getDefaultSharedPreferences(this);
        if (!prefs.getBoolean(Settings.PREF_QRBOARD_ENABLED, true)
                || !isQrboardSafeEditor(editorInfo)) return 0;
        int widthPercent = 22;
        try {
            widthPercent = Integer.parseInt(prefs.getString(Settings.PREF_QRBOARD_WIDTH, "22"));
        } catch (Exception ignored) {}
        widthPercent = Math.max(18, Math.min(30, widthPercent));
        return Math.min(fullWidth / 3, Math.round(fullWidth * widthPercent / 100.0f));
    }

    private static float qrboardOpacity(final android.content.SharedPreferences prefs,
            final String key) {
        int transparency = 0;
        try { transparency = Integer.parseInt(prefs.getString(key, "0")); }
        catch (RuntimeException ignored) { }
        return 1.0f - Math.max(0, Math.min(90, transparency)) / 100.0f;
    }

    private void applyQrboardTransparency() {
        if (mInputView == null) return;
        final android.content.SharedPreferences prefs =
                PreferenceManager.getDefaultSharedPreferences(this);
        final float keyboardAlpha = qrboardOpacity(prefs, "qrboard_keyboard_transparency");
        final float qrAlpha = qrboardOpacity(prefs, "qrboard_panel_transparency");
        final View keyboard = mInputView.findViewById(R.id.keyboard_content);
        final View emoji = mInputView.findViewById(R.id.emoji_palettes_view);
        if (keyboard != null) keyboard.setAlpha(keyboardAlpha);
        if (emoji != null) emoji.setAlpha(keyboardAlpha);
        if (mQrboardPanel != null) mQrboardPanel.setAlpha(qrAlpha);
        // The parent window must not paint an opaque layer behind the two independent views.
        final Window window = getWindow() == null ? null : getWindow().getWindow();
        if (window != null) window.setBackgroundDrawable(new ColorDrawable(0x00000000));
    }

    private void updateQrboardPanel(final EditorInfo editorInfo) {
        if (mQrboardPanel == null) return;
        final int widthPx = getQrboardPanelWidth(editorInfo,
                getResources().getDisplayMetrics().widthPixels);
        if (widthPx == 0) {
            stopQrboardServer();
            mQrboardPanel.setVisibility(View.GONE);
            return;
        }
        mQrboardPanel.setPanelWidth(widthPx);
        mQrboardPanel.setVisibility(View.VISIBLE);
        startQrboardServer();
    }

    private int dp(final int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private String getQrboardPairingToken() {
        final android.content.SharedPreferences prefs =
                PreferenceManager.getDefaultSharedPreferences(this);
        String token = prefs.getString(QRBOARD_PAIRING_TOKEN_PREF, null);
        if (token == null || !token.matches("[0-9a-f]{32}")) {
            token = UUID.randomUUID().toString().replace("-", "");
            prefs.edit().putString(QRBOARD_PAIRING_TOKEN_PREF, token).apply();
        }
        return token;
    }

    private void startQrboardServer() {
        if (mQrboardPanel == null) return;
        if (mQrboardServer != null) {
            mQrboardPanel.showPairing(mQrboardPairingUrl);
            mQrboardPanel.setConnected(mQrboardServer.isPhoneConnected());
            return;
        }
        final String ip = findQrboardWifiAddress();
        if (ip == null) {
            mQrboardPanel.showUnavailable("Подключите Wi-Fi");
            return;
        }
        final String sessionToken = UUID.randomUUID().toString().replace("-", "");
        final String pairingToken = getQrboardPairingToken();
        mQrboardSessionToken = sessionToken;
        mQrboardServer = new QrboardHttpServer(pairingToken, ip,
                new QrboardHttpServer.InputSink() {
            @Override public boolean insertText(final String text) {
                return runQrboardOnMainAndWait(sessionToken, () -> {
                    final InputConnection connection = getCurrentInputConnection();
                    if (connection != null && isQrboardSafeEditor(getCurrentInputEditorInfo())) {
                        connection.commitText(text, 1);
                    }
                });
            }
            @Override public boolean deleteBackward(final int utf16Length) {
                return runQrboardOnMainAndWait(sessionToken, () -> {
                    final InputConnection connection = getCurrentInputConnection();
                    if (connection == null || !isQrboardSafeEditor(getCurrentInputEditorInfo())) return;
                    final CharSequence selected = connection.getSelectedText(0);
                    if (selected != null && selected.length() > 0) connection.commitText("", 1);
                    else connection.deleteSurroundingText(utf16Length, 0);
                });
            }
            @Override public boolean replaceText(final String text, final int cursor) {
                return runQrboardOnMainAndWait(sessionToken, () -> replaceQrboardEditorText(text, cursor));
            }
            @Override public boolean moveCursor(final int cursor) {
                return runQrboardOnMainAndWait(sessionToken, () -> moveQrboardRemoteCursor(cursor));
            }
            @Override public boolean setSelection(final int start, final int end) {
                return runQrboardOnMainAndWait(sessionToken, () -> setQrboardEditorSelection(start, end));
            }
            @Override public boolean clearText() {
                return runQrboardOnMainAndWait(sessionToken, () -> clearQrboardEditorText());
            }
            @Override public boolean editorAction(final String action) {
                return runQrboardOnMainAndWait(sessionToken, () -> performQrboardEditorAction(action));
            }
            @Override public org.json.JSONObject getEditorState() {
                final AtomicReference<org.json.JSONObject> result = new AtomicReference<>();
                runQrboardOnMainAndWait(sessionToken, () -> result.set(getQrboardEditorStateOnMain()));
                return result.get();
            }
        });
        mQrboardServer.start();
        final String url = "http://" + ip + ":" + QrboardHttpServer.PORT
                + "/?token=" + pairingToken;
        mQrboardPairingUrl = url;
        mQrboardPanel.showPairing(url);
        mQrboardMainHandler.removeCallbacks(mQrboardConnectionMonitor);
        mQrboardMainHandler.postDelayed(() -> {
            if (sessionToken.equals(mQrboardSessionToken)
                    && mQrboardServer != null && mQrboardPanel != null) {
                if (!mQrboardServer.isBound()) {
                    mQrboardPanel.showUnavailable("Порт недоступен");
                    stopQrboardServer();
                } else {
                    mQrboardPanel.setConnected(mQrboardServer.isPhoneConnected());
                    mQrboardMainHandler.post(mQrboardConnectionMonitor);
                }
            }
        }, 500L);
    }

    private void scheduleQrboardServerStop() {
        if (mQrboardServer == null) return;
        mQrboardMainHandler.removeCallbacks(mQrboardStopAfterHiddenGrace);
        mQrboardMainHandler.postDelayed(mQrboardStopAfterHiddenGrace,
                QRBOARD_HIDDEN_SESSION_GRACE_MS);
    }

    private void stopQrboardServer() {
        mQrboardMainHandler.removeCallbacks(mQrboardStopAfterHiddenGrace);
        mQrboardMainHandler.removeCallbacks(mQrboardConnectionMonitor);
        if (mQrboardServer != null) {
            mQrboardServer.stopServer();
            mQrboardServer = null;
        }
        mQrboardSessionToken = null;
        mQrboardPairingUrl = null;
    }

    private boolean isQrboardEditorActive(final String sessionToken) {
        return mQrboardInputViewActive && sessionToken.equals(mQrboardSessionToken)
                && isInputViewShown() && getCurrentInputConnection() != null
                && isQrboardSafeEditor(getCurrentInputEditorInfo());
    }

    private boolean runQrboardOnMainAndWait(final String sessionToken, final Runnable action) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            if (!isQrboardEditorActive(sessionToken)) return false;
            action.run();
            return true;
        }
        final CountDownLatch latch = new CountDownLatch(1);
        final AtomicBoolean applied = new AtomicBoolean(false);
        final AtomicBoolean expired = new AtomicBoolean(false);
        mQrboardMainHandler.post(() -> {
            try {
                if (!expired.get() && isQrboardEditorActive(sessionToken)) {
                    action.run();
                    applied.set(true);
                }
            } catch (Exception e) { Log.w(TAG, "QRboard editor operation failed", e); }
            finally { latch.countDown(); }
        });
        try {
            if (latch.await(1500L, TimeUnit.MILLISECONDS)) return applied.get();
        } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        expired.set(true);
        return false;
    }

    private void moveQrboardRemoteCursor(final int cursor) {
        final InputConnection connection = getCurrentInputConnection();
        if (connection == null || !isQrboardSafeEditor(getCurrentInputEditorInfo())) return;
        final ExtractedTextRequest request = new ExtractedTextRequest();
        request.hintMaxChars = 100000;
        final ExtractedText extracted = connection.getExtractedText(request, 0);
        if (extracted == null || extracted.text == null) return;
        connection.finishComposingText();
        final int position = Math.max(0, extracted.startOffset)
                + Math.max(0, Math.min(cursor, extracted.text.length()));
        connection.setSelection(position, position);
        resetQrboardSelectionState();
    }

    private void replaceQrboardEditorText(final String text, final int cursor) {
        final InputConnection connection = getCurrentInputConnection();
        if (connection == null || !isQrboardSafeEditor(getCurrentInputEditorInfo())) return;
        connection.beginBatchEdit();
        try {
            connection.finishComposingText();
            // Prefer a complete editor-level select-all to a possibly partial extracted snapshot.
            boolean selectedAll = connection.performContextMenuAction(android.R.id.selectAll);
            if (!selectedAll) {
                final ExtractedTextRequest request = new ExtractedTextRequest();
                request.hintMaxChars = 100000;
                request.hintMaxLines = 10000;
                final ExtractedText extracted = connection.getExtractedText(request, 0);
                if (extracted != null && extracted.text != null && extracted.startOffset == 0
                        && extracted.partialStartOffset < 0) {
                    selectedAll = connection.setSelection(0, extracted.text.length());
                }
            }
            if (!selectedAll) return;
            if (connection.commitText(text, 1)) {
                final int position = Math.max(0, Math.min(cursor, text.length()));
                connection.setSelection(position, position);
                resetQrboardSelectionState();
            }
        } finally {
            connection.endBatchEdit();
        }
    }

    private void setQrboardEditorSelection(final int selectionStart, final int selectionEnd) {
        final InputConnection connection = getCurrentInputConnection();
        if (connection == null || !isQrboardSafeEditor(getCurrentInputEditorInfo())) return;
        final ExtractedTextRequest request = new ExtractedTextRequest();
        request.hintMaxChars = 100000;
        request.hintMaxLines = 10000;
        final ExtractedText extracted = connection.getExtractedText(request, 0);
        final int base = extracted == null ? 0 : Math.max(0, extracted.startOffset);
        final int length = extracted == null || extracted.text == null
                ? Integer.MAX_VALUE : extracted.text.length();
        final int start = base + Math.max(0, Math.min(selectionStart, length));
        final int end = base + Math.max(0, Math.min(selectionEnd, length));
        connection.finishComposingText();
        connection.setSelection(Math.min(start, end), Math.max(start, end));
        resetQrboardSelectionState();
    }

    private void performQrboardEditorAction(final String action) {
        final InputConnection connection = getCurrentInputConnection();
        final EditorInfo editorInfo = getCurrentInputEditorInfo();
        if (connection == null || !isQrboardSafeEditor(editorInfo)) return;
        connection.finishComposingText();
        final int actionId = InputTypeUtils.getImeOptionsActionIdFromEditorInfo(editorInfo);
        if (InputTypeUtils.IME_ACTION_CUSTOM_LABEL == actionId) {
            connection.performEditorAction(editorInfo.actionId);
        } else if (EditorInfo.IME_ACTION_NONE != actionId) {
            // Match the standard AOSP Enter/action key behavior for Search, Go, Send,
            // Next, Done, Previous, and the unspecified default action.
            connection.performEditorAction(actionId);
        } else {
            // IME_FLAG_NO_ENTER_ACTION explicitly requests a regular Enter key.
            connection.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER));
            connection.sendKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER));
        }
    }

    private String getQrboardEditorActionLabel(final EditorInfo editorInfo) {
        if (editorInfo == null) return "Ввести";
        if (editorInfo.actionLabel != null && editorInfo.actionLabel.length() > 0) {
            return editorInfo.actionLabel.toString();
        }
        final int actionId = InputTypeUtils.getImeOptionsActionIdFromEditorInfo(editorInfo);
        switch (actionId) {
            case EditorInfo.IME_ACTION_GO: return "Перейти";
            case EditorInfo.IME_ACTION_SEARCH: return "Поиск";
            case EditorInfo.IME_ACTION_SEND: return "Отправить";
            case EditorInfo.IME_ACTION_NEXT: return "Далее";
            case EditorInfo.IME_ACTION_DONE: return "Готово";
            case EditorInfo.IME_ACTION_PREVIOUS: return "Назад";
            case EditorInfo.IME_ACTION_NONE: return "Enter";
            default: return "Ввести";
        }
    }

    private org.json.JSONObject getQrboardEditorStateOnMain() {
        final org.json.JSONObject result = new org.json.JSONObject();
        final InputConnection connection = getCurrentInputConnection();
        final EditorInfo editorInfo = getCurrentInputEditorInfo();
        if (connection == null || !isQrboardSafeEditor(editorInfo)) return result;
        try {
            result.put("actionLabel", getQrboardEditorActionLabel(editorInfo));
            final ExtractedTextRequest request = new ExtractedTextRequest();
            request.hintMaxChars = 100000;
            request.hintMaxLines = 10000;
            final ExtractedText extracted = connection.getExtractedText(request, 0);
            if (extracted != null && extracted.text != null) {
                final String text = extracted.text.toString();
                final int cursor = Math.max(0, Math.min(text.length(), extracted.selectionEnd));
                result.put("text", text);
                result.put("cursor", cursor);
                result.put("selectionStart", Math.max(0, Math.min(text.length(), extracted.selectionStart)));
                result.put("selectionEnd", cursor);
                return result;
            }
            final CharSequence before = connection.getTextBeforeCursor(30000, 0);
            final CharSequence selected = connection.getSelectedText(0);
            final CharSequence after = connection.getTextAfterCursor(30000, 0);
            final String left = before == null ? "" : before.toString();
            final String middle = selected == null ? "" : selected.toString();
            final String right = after == null ? "" : after.toString();
            result.put("text", left + middle + right);
            result.put("cursor", left.length());
            result.put("selectionStart", left.length());
            result.put("selectionEnd", left.length() + middle.length());
        } catch (Exception e) {
            Log.w(TAG, "Unable to read QRboard editor state", e);
        }
        return result;
    }

    private String findQrboardWifiAddress() {
        try {
            final Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            if (interfaces == null) return null;
            String fallback = null;
            for (final NetworkInterface networkInterface : Collections.list(interfaces)) {
                if (!networkInterface.isUp() || networkInterface.isLoopback()) continue;
                final String name = networkInterface.getName().toLowerCase(Locale.ROOT);
                if (name.startsWith("tun") || name.startsWith("ppp") || name.startsWith("rmnet")) continue;
                for (final java.net.InetAddress address : Collections.list(networkInterface.getInetAddresses())) {
                    if (!(address instanceof Inet4Address) || address.isLoopbackAddress()
                            || address.isLinkLocalAddress()) continue;
                    final String host = address.getHostAddress();
                    if ("wlan0".equals(name) || name.startsWith("wlan")) return host;
                    if (fallback == null) fallback = host;
                }
            }
            return fallback;
        } catch (SocketException e) {
            Log.w(TAG, "Unable to find local Wi-Fi address", e);
            return null;
        }
    }

    private void clearQrboardEditorText() {
        final InputConnection inputConnection = getCurrentInputConnection();
        if (inputConnection == null) return;
        inputConnection.beginBatchEdit();
        try {
            inputConnection.finishComposingText();
            boolean selected = inputConnection.performContextMenuAction(android.R.id.selectAll);
            if (!selected) {
                final ExtractedTextRequest request = new ExtractedTextRequest();
                request.hintMaxChars = 100000;
                request.hintMaxLines = 10000;
                final ExtractedText extracted = inputConnection.getExtractedText(request, 0);
                if (extracted != null && extracted.text != null && extracted.startOffset == 0
                        && extracted.partialStartOffset < 0) {
                    selected = inputConnection.setSelection(0, extracted.text.length());
                }
            }
            if (selected) {
                inputConnection.commitText("", 1);
                inputConnection.setSelection(0, 0);
                resetQrboardSelectionState();
            }
        } finally {
            inputConnection.endBatchEdit();
        }
    }

    // TODO: Instead of checking for alphabetic keyboard here, separate keycodes for
    // alphabetic shift and shift while in symbol layout and get rid of this method.
    private int getCodePointForKeyboard(final int codePoint) {
        if (Constants.CODE_SHIFT == codePoint) {
            final Keyboard currentKeyboard = mKeyboardSwitcher.getKeyboard();
            if (null != currentKeyboard && currentKeyboard.mId.isAlphabetKeyboard()) {
                return codePoint;
            }
            return Constants.CODE_SYMBOL_SHIFT;
        }
        return codePoint;
    }

    private boolean updateQrboardStrip(final SettingsValues v) {
        final boolean show = VoiceUi.strip(v.mInputAssistanceEnabled,
                v.isSuggestionsEnabledPerUserSettings(), v.mInputAttributes.mIsPasswordField,
                v.mInputAttributes.mShouldShowSuggestions, v.isApplicationSpecifiedCompletionsOn());
        if (mSuggestionStripView != null) {
            mSuggestionStripView.updateVisibility(show, isFullscreenMode());
        }
        final EditorInfo field = getCurrentInputEditorInfo();
        if (field != null && !v.mInputAttributes.mIsPasswordField && !v.mInputAttributes.mNoLearning) {
            Log.i("QR20Suggest", "type=" + Integer.toHexString(field.inputType)
                    + " action=" + (field.imeOptions & EditorInfo.IME_MASK_ACTION)
                    + " help=" + v.mInputAssistanceEnabled + " strip=" + show
                    + " lookup=" + v.needsToLookupSuggestions() + " dictionary="
                    + mDictionaryFacilitator.hasAtLeastOneInitializedMainDictionary());
        }
        return show;
    }

    private void logQrboardLayout() {
        final Keyboard k = mKeyboardSwitcher.getKeyboard();
        if (k == null) return;
        final SettingsValues v = mSettings.getCurrent();
        Log.i("QR18Voice", "Layout micSetting=" + v.mShowsVoiceInputKey
                + " micKey=" + (k.getKey(Constants.CODE_SHORTCUT) != null)
                + " suggestions=" + v.isSuggestionsEnabledPerUserSettings()
                + " stripVisible=" + (mSuggestionStripView != null
                        && mSuggestionStripView.getVisibility() == View.VISIBLE));
    }

    private void refreshQrboardOptions() {
        final EditorInfo info = getCurrentInputEditorInfo();
        if (!mQrboardInputViewActive || info == null || !isInputViewShown()) return;
        final MainKeyboardView view = mKeyboardSwitcher.getMainKeyboardView();
        if (view == null) return;
        final SettingsValues settings = mSettings.getCurrent();
        final Keyboard k = view.getKeyboard();
        if (k != null && k.mId.mHasShortcutKey != settings.mShowsVoiceInputKey) {
            final int selected = view.getDpadSelectedKeyCode();
            mKeyboardSwitcher.loadKeyboard(info, settings, getCurrentAutoCapsState(),
                    getCurrentRecapitalizeState());
            view.restoreDpadFocus(selected);
        }
        if (updateQrboardStrip(settings) && settings.needsToLookupSuggestions()) {
            mHandler.postUpdateSuggestionStrip(SuggestedWords.INPUT_STYLE_TYPING);
        }
        logQrboardLayout();
    }

    private boolean qrboardVoiceEditor() {
        return isQrboardSafeEditor(getCurrentInputEditorInfo())
                && getCurrentInputConnection() != null;
    }

    private void setQrboardVoiceIconColor(final int color) {
        mQrboardVoiceIconColor = color;
        final MainKeyboardView keyboard = mKeyboardSwitcher.getMainKeyboardView();
        if (keyboard != null) keyboard.setQrboardVoiceIconColor(color);
        if (mSuggestionStripView != null) {
            mSuggestionStripView.setVoiceIconColor(color);
        }
    }

    private final Runnable mClearVoiceCheck = () -> {
        if (mQrboardVoiceIconColor == MainKeyboardView.QRBOARD_VOICE_ACCEPTED) {
            setQrboardVoiceIconColor(android.graphics.Color.TRANSPARENT);
        }
    };

    private void showVoiceCheck() {
        mQrboardMainHandler.removeCallbacks(mClearVoiceCheck);
        setQrboardVoiceIconColor(MainKeyboardView.QRBOARD_VOICE_ACCEPTED);
        mQrboardMainHandler.postDelayed(mClearVoiceCheck, 3000L);
    }

    private void startQrboardPulse() {
        if (mQrboardPulsing) return;
        mQrboardPulsing = true;
        mQrboardPulseStart = android.os.SystemClock.uptimeMillis();
        mQrboardPulse.run();
    }

    private void stopQrboardPulse() {
        mQrboardPulsing = false;
        mQrboardMainHandler.removeCallbacks(mQrboardPulse);
    }

    private void onQrboardVoiceState(final QrboardVoice.State state) {
        mQrboardMainHandler.removeCallbacks(mClearVoiceCheck);
        switch (state) {
            case PREPARING:
                stopQrboardPulse();
                setQrboardVoiceIconColor(0xffff3030);
                break;
            case RECORDING:
            case SPEAKING:
                if (!mQrboardPulsing) setQrboardVoiceIconColor(0xffff3030);
                break;
            case PROCESSING:
                startQrboardPulse();
                break;
            default:
                stopQrboardPulse();
                mQrboardVoiceOwner = 0;
                mQrboardVoiceRemoteKeyDown = false;
                mQrboardVoiceCenterDown = false;
                setQrboardVoiceIconColor(android.graphics.Color.TRANSPARENT);
                break;
        }
    }

    // Only move the remote highlight. OK must remain a separate user action.
    private boolean focusEnterAfterDictation() {
        final MainKeyboardView view = mKeyboardSwitcher.getMainKeyboardView();
        if (view == null || !isInputViewShown()) return false;
        final Keyboard layout = view.getKeyboard();
        if (layout == null) return false;
        for (int code : new int[] { Constants.CODE_ENTER, Constants.CODE_SHIFT_ENTER }) {
            final com.android.inputmethod.keyboard.Key key = layout.getKey(code);
            if (key == null || !key.isEnabled() || key.isSpacer()) continue;
            if (mSuggestionStripView != null && mSuggestionStripView.isDpadFocusActive()) {
                mSuggestionStripView.clearDpadFocus();
            }
            view.restoreDpadFocus(code);
            return view.getDpadSelectedKeyCode() == code;
        }
        return false;
    }

    private void startQrboardDictation(final boolean autoStopOnSilence) {
        if (!qrboardVoiceEditor()) {
            onQrboardVoiceState(QrboardVoice.State.ERROR);
            Toast.makeText(this, "Голосовой ввод недоступен для этого поля",
                    Toast.LENGTH_SHORT).show();
            return;
        }

        final String recordAudio = android.Manifest.permission.RECORD_AUDIO;
        if (checkSelfPermission(recordAudio)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            PermissionsManager.get(getApplicationContext()).requestPermissions(granted -> {
                if (granted) {
                    Toast.makeText(this, "Доступ к микрофону разрешён. Нажмите микрофон ещё раз",
                            Toast.LENGTH_SHORT).show();
                } else {
                    onQrboardVoiceState(QrboardVoice.State.ERROR);
                    Toast.makeText(this, "Для голосового ввода нужен доступ к микрофону",
                            Toast.LENGTH_SHORT).show();
                }
            }, null, recordAudio);
            return;
        }

        final InputConnection editor = getCurrentInputConnection();
        final Locale currentLocale = mRichImm == null ? null : mRichImm.getCurrentSubtypeLocale();
        final String language = currentLocale == null ? "ru" : currentLocale.getLanguage();
        mQrboardVoice.start(language, autoStopOnSilence, text -> {
            if (qrboardVoiceEditor() && getCurrentInputConnection() == editor) {
                prepareQrboardManualEdit(editor);
                final boolean accepted = editor.commitText(text, 1);
                if (accepted) {
                    syncQrboardManualEdit(editor);
                    resetQrboardSelectionState();
                    final boolean enterFocused = focusEnterAfterDictation();
                    showVoiceCheck();
                    Log.i("QR18Voice", "Committed dictation, length=" + text.length()
                            + " enterFocused=" + enterFocused);
                } else {
                    Toast.makeText(this, "Поле ввода отклонило текст",
                            Toast.LENGTH_SHORT).show();
                    onQrboardVoiceState(QrboardVoice.State.ERROR);
                }
            } else {
                Log.i("QR18Voice", "Editor changed before text insertion");
                Toast.makeText(this, "Поле ввода сменилось до вставки текста",
                        Toast.LENGTH_SHORT).show();
                onQrboardVoiceState(QrboardVoice.State.ERROR);
            }
        }, error -> Toast.makeText(this, error, Toast.LENGTH_SHORT).show());
    }

    private void beginQrboardVoiceHold(final int owner) {
        if (mQrboardVoice.active() || mQrboardVoiceOwner != 0) {
            if (owner != VOICE_REMOTE && mQrboardVoiceOwner == 0 && !mQrboardPulsing) {
                startQrboardPulse();
                mQrboardVoice.finish();
            }
            return;
        }
        Log.i("QR18Voice", "PTT DOWN source=" + owner);
        mScreenMicDown = android.os.SystemClock.uptimeMillis();
        startQrboardDictation(owner != VOICE_REMOTE);
        if (mQrboardVoice.active()) mQrboardVoiceOwner = owner;
    }

    private void endQrboardVoiceHold(final int owner, final boolean cancelled) {
        if (mQrboardVoiceOwner != owner) return;
        mQrboardVoiceOwner = 0;
        Log.i("QR18Voice", "PTT UP source=" + owner + " cancel=" + cancelled);
        if (cancelled) mQrboardVoice.cancel();
        else if (owner != VOICE_REMOTE && android.os.SystemClock.uptimeMillis() - mScreenMicDown < 500L) {
            Log.i("QR18Voice", "Screen tap: listening until pause");
        } else {
            startQrboardPulse();
            mQrboardVoice.finish();
        }
    }

    @Override
    public void onVoiceHoldStart() { beginQrboardVoiceHold(VOICE_STRIP); }

    @Override
    public void onVoiceHoldEnd(final boolean cancelled) {
        endQrboardVoiceHold(VOICE_STRIP, cancelled);
    }

    private void cancelQrboardDictation() {
        stopQrboardPulse();
        mQrboardVoiceOwner = 0;
        mQrboardVoiceRemoteKeyDown = false;
        mQrboardVoiceCenterDown = false;
        mQrboardVoice.cancel();
    }

    private static boolean isQrboardRemoteVoiceKey(final int code, final KeyEvent event) {
        if (code == KeyEvent.KEYCODE_VOICE_ASSIST || code == KeyEvent.KEYCODE_ASSIST) return true;
        // Xiaomi remote emits Linux KEY_F5 (63). MSC_SCAN 0x7003e is a HID usage.
        if (code != KeyEvent.KEYCODE_F5 && event.getScanCode() != 63) return false;
        final android.view.InputDevice d = event.getDevice();
        final boolean remote = d != null && !d.isVirtual()
                && (d.getKeyboardType() != android.view.InputDevice.KEYBOARD_TYPE_ALPHABETIC
                || (d.getVendorId() == 0x2717 && d.getProductId() == 0x32b8));
        if (event.getRepeatCount() == 0) {
            Log.i("QR18Voice", "F5 candidate code=" + code + " scan=" + event.getScanCode()
                    + " device=" + event.getDeviceId() + " accepted=" + remote);
        }
        return remote;
    }

    // Implementation of {@link KeyboardActionListener}.
    @Override
    public void onCodeInput(final int codePoint, final int x, final int y,
            final boolean isKeyRepeat) {
        if (codePoint == Constants.CODE_SHORTCUT) {
            // Touch/DPAD PTT has already been handled by DOWN/UP. A direct accessibility
            // click on the suggestion strip may still request a one-shot dictation.
            if (x == Constants.SUGGESTION_STRIP_COORDINATE && !isKeyRepeat
                    && !mQrboardVoice.active()) startQrboardDictation(true);
            return;
        }
        if (isQrboardEditingKey(codePoint)) {
            final MainKeyboardView view = mKeyboardSwitcher.getMainKeyboardView();
            final int focus = view == null ? Constants.CODE_UNSPECIFIED
                    : view.getDpadSelectedKeyCode();
            final InputConnection input = getCurrentInputConnection();
            if (input != null && codePoint != Constants.CODE_CLEAR_ALL
                    && !mQrboardManualEditing) {
                prepareQrboardManualEdit(input);
            }
            if (handleQrboardEditingKey(codePoint)) {
                // Direct caret changes already synchronize the cache. Context-menu edits can
                // change the text or selection asynchronously, so read back their result.
                if (input != null && (codePoint == Constants.CODE_SELECT_ALL
                        || codePoint == Constants.CODE_COPY || codePoint == Constants.CODE_CUT
                        || codePoint == Constants.CODE_PASTE)) {
                    syncQrboardManualEdit(input);
                }
                final MainKeyboardView current = mKeyboardSwitcher.getMainKeyboardView();
                if (current != null && (focus == Constants.CODE_CURSOR_LEFT
                        || focus == Constants.CODE_CURSOR_RIGHT)) current.restoreDpadFocus(focus);
                return;
            }
        }
        // TODO: this processing does not belong inside LatinIME, the caller should be doing this.
        final MainKeyboardView mainKeyboardView = mKeyboardSwitcher.getMainKeyboardView();
        // x and y include some padding, but everything down the line (especially native
        // code) needs the coordinates in the keyboard frame.
        // TODO: We should reconsider which coordinate system should be used to represent
        // keyboard event. Also we should pull this up -- LatinIME has no business doing
        // this transformation, it should be done already before calling onEvent.
        final int keyX = mainKeyboardView.getKeyX(x);
        final int keyY = mainKeyboardView.getKeyY(y);
        final Event event = createSoftwareKeypressEvent(getCodePointForKeyboard(codePoint),
                keyX, keyY, isKeyRepeat);
        onEvent(event);
    }

    // This method is public for testability of LatinIME, but also in the future it should
    // completely replace #onCodeInput.
    public void onEvent(@Nonnull final Event event) {
        if (mQrboardManualEditing && (event.mCodePoint > 0
                || event.mKeyCode == Constants.CODE_DELETE)) finishQrboardManualEditing();
        if (Constants.CODE_SHORTCUT == event.mKeyCode) {
            // Do not start a second recognition on the synthetic click at key release.
            return;
        }
        final InputTransaction completeInputTransaction =
                mInputLogic.onCodeInput(mSettings.getCurrent(), event,
                        mKeyboardSwitcher.getKeyboardShiftMode(),
                        mKeyboardSwitcher.getCurrentKeyboardScriptId(), mHandler);
        updateStateAfterInputTransaction(completeInputTransaction);
        mKeyboardSwitcher.onEvent(event, getCurrentAutoCapsState(), getCurrentRecapitalizeState());
    }

    // A helper method to split the code point and the key code. Ultimately, they should not be
    // squashed into the same variable, and this method should be removed.
    // public for testing, as we don't want to copy the same logic into test code
    @Nonnull
    public static Event createSoftwareKeypressEvent(final int keyCodeOrCodePoint, final int keyX,
             final int keyY, final boolean isKeyRepeat) {
        final int keyCode;
        final int codePoint;
        if (keyCodeOrCodePoint <= 0) {
            keyCode = keyCodeOrCodePoint;
            codePoint = Event.NOT_A_CODE_POINT;
        } else {
            keyCode = Event.NOT_A_KEY_CODE;
            codePoint = keyCodeOrCodePoint;
        }
        return Event.createSoftwareKeypressEvent(codePoint, keyCode, keyX, keyY, isKeyRepeat);
    }

    // Called from PointerTracker through the KeyboardActionListener interface
    @Override
    public void onTextInput(final String rawText) {
        if (mQrboardManualEditing) finishQrboardManualEditing();
        // TODO: have the keyboard pass the correct key code when we need it.
        final Event event = Event.createSoftwareTextEvent(rawText, Constants.CODE_OUTPUT_TEXT);
        final InputTransaction completeInputTransaction =
                mInputLogic.onTextInput(mSettings.getCurrent(), event,
                        mKeyboardSwitcher.getKeyboardShiftMode(), mHandler);
        updateStateAfterInputTransaction(completeInputTransaction);
        mKeyboardSwitcher.onEvent(event, getCurrentAutoCapsState(), getCurrentRecapitalizeState());
    }

    @Override
    public void onStartBatchInput() {
        mInputLogic.onStartBatchInput(mSettings.getCurrent(), mKeyboardSwitcher, mHandler);
        mGestureConsumer.onGestureStarted(
                mRichImm.getCurrentSubtypeLocale(),
                mKeyboardSwitcher.getKeyboard());
    }

    @Override
    public void onUpdateBatchInput(final InputPointers batchPointers) {
        mInputLogic.onUpdateBatchInput(batchPointers);
    }

    @Override
    public void onEndBatchInput(final InputPointers batchPointers) {
        mInputLogic.onEndBatchInput(batchPointers);
        mGestureConsumer.onGestureCompleted(batchPointers);
    }

    @Override
    public void onCancelBatchInput() {
        mInputLogic.onCancelBatchInput(mHandler);
        mGestureConsumer.onGestureCanceled();
    }

    /**
     * To be called after the InputLogic has gotten a chance to act on the suggested words by the
     * IME for the full gesture, possibly updating the TextView to reflect the first suggestion.
     * <p>
     * This method must be run on the UI Thread.
     * @param suggestedWords suggested words by the IME for the full gesture.
     */
    public void onTailBatchInputResultShown(final SuggestedWords suggestedWords) {
        mGestureConsumer.onImeSuggestionsProcessed(suggestedWords,
                mInputLogic.getComposingStart(), mInputLogic.getComposingLength(),
                mDictionaryFacilitator);
    }

    // This method must run on the UI Thread.
    void showGesturePreviewAndSuggestionStrip(@Nonnull final SuggestedWords suggestedWords,
            final boolean dismissGestureFloatingPreviewText) {
        showSuggestionStrip(suggestedWords);
        final MainKeyboardView mainKeyboardView = mKeyboardSwitcher.getMainKeyboardView();
        mainKeyboardView.showGestureFloatingPreviewText(suggestedWords,
                dismissGestureFloatingPreviewText /* dismissDelayed */);
    }

    // Called from PointerTracker through the KeyboardActionListener interface
    @Override
    public void onFinishSlidingInput() {
        // User finished sliding input.
        mKeyboardSwitcher.onFinishSlidingInput(getCurrentAutoCapsState(),
                getCurrentRecapitalizeState());
    }

    // Called from PointerTracker through the KeyboardActionListener interface
    @Override
    public void onCancelInput() {
        endQrboardVoiceHold(VOICE_TOUCH, true);
    }

    public boolean hasSuggestionStripView() {
        return null != mSuggestionStripView;
    }

    private void setSuggestedWords(final SuggestedWords suggestedWords) {
        final SettingsValues currentSettingsValues = mSettings.getCurrent();
        mInputLogic.setSuggestedWords(suggestedWords);
        // TODO: Modify this when we support suggestions with hard keyboard
        if (!hasSuggestionStripView()) {
            return;
        }
        if (!mQrboardInputViewActive && !isInputViewShown() && !onEvaluateInputViewShown()) {
            return;
        }

        if (!updateQrboardStrip(currentSettingsValues)) return;
        final boolean shouldShowImportantNotice =
                ImportantNoticeUtils.shouldShowImportantNotice(this, currentSettingsValues);

        final boolean isEmptyApplicationSpecifiedCompletions =
                currentSettingsValues.isApplicationSpecifiedCompletionsOn()
                && suggestedWords.isEmpty();
        final boolean noSuggestionsFromDictionaries = suggestedWords.isEmpty()
                || suggestedWords.isPunctuationSuggestions()
                || isEmptyApplicationSpecifiedCompletions;
        final boolean isBeginningOfSentencePrediction = (suggestedWords.mInputStyle
                == SuggestedWords.INPUT_STYLE_BEGINNING_OF_SENTENCE_PREDICTION);
        final boolean noSuggestionsToOverrideImportantNotice = noSuggestionsFromDictionaries
                || isBeginningOfSentencePrediction;
        if (shouldShowImportantNotice && noSuggestionsToOverrideImportantNotice) {
            if (mSuggestionStripView.maybeShowImportantNoticeTitle()) {
                return;
            }
        }

        if (currentSettingsValues.isSuggestionsEnabledPerUserSettings()
                || currentSettingsValues.isApplicationSpecifiedCompletionsOn()
                // We should clear the contextual strip if there is no suggestion from dictionaries.
                || noSuggestionsFromDictionaries) {
            Log.i("QR20Suggest", "count=" + suggestedWords.size()
                    + " width=" + mSuggestionStripView.getWidth());
            mSuggestionStripView.setSuggestions(suggestedWords,
                    mRichImm.getCurrentSubtype().isRtlSubtype());
        }
    }

    // TODO[IL]: Move this out of LatinIME.
    public void getSuggestedWords(final int inputStyle, final int sequenceNumber,
            final OnGetSuggestedWordsCallback callback) {
        final Keyboard keyboard = mKeyboardSwitcher.getKeyboard();
        if (keyboard == null) {
            callback.onGetSuggestedWords(SuggestedWords.getEmptyInstance());
            return;
        }
        mInputLogic.getSuggestedWords(mSettings.getCurrent(), keyboard,
                mKeyboardSwitcher.getKeyboardShiftMode(), inputStyle, sequenceNumber, callback);
    }

    @Override
    public void showSuggestionStrip(final SuggestedWords suggestedWords) {
        if (suggestedWords.isEmpty()) {
            setNeutralSuggestionStrip();
        } else {
            setSuggestedWords(suggestedWords);
        }
        // Cache the auto-correction in accessibility code so we can speak it if the user
        // touches a key that will insert it.
        AccessibilityUtils.getInstance().setAutoCorrection(suggestedWords);
    }

    // Called from {@link SuggestionStripView} through the {@link SuggestionStripView#Listener}
    // interface
    @Override
    public void pickSuggestionManually(final SuggestedWordInfo suggestionInfo) {
        final InputTransaction completeInputTransaction = mInputLogic.onPickSuggestionManually(
                mSettings.getCurrent(), suggestionInfo,
                mKeyboardSwitcher.getKeyboardShiftMode(),
                mKeyboardSwitcher.getCurrentKeyboardScriptId(),
                mHandler);
        updateStateAfterInputTransaction(completeInputTransaction);
        if (mSuggestionStripView != null) mSuggestionStripView.clearDpadFocus();
        final MainKeyboardView mainKeyboardView = mKeyboardSwitcher.getMainKeyboardView();
        if (mainKeyboardView != null) mainKeyboardView.resetDpadFocusToCenter();
    }

    // This will show either an empty suggestion strip (if prediction is enabled) or
    // punctuation suggestions (if it's disabled).
    @Override
    public void setNeutralSuggestionStrip() {
        final SettingsValues currentSettings = mSettings.getCurrent();
        final SuggestedWords neutralSuggestions = currentSettings.mBigramPredictionEnabled
                ? SuggestedWords.getEmptyInstance()
                : currentSettings.mSpacingAndPunctuations.mSuggestPuncList;
        setSuggestedWords(neutralSuggestions);
    }

    // Outside LatinIME, only used by the {@link InputTestsBase} test suite.
    @UsedForTesting
    void loadKeyboard() {
        // Since we are switching languages, the most urgent thing is to let the keyboard graphics
        // update. LoadKeyboard does that, but we need to wait for buffer flip for it to be on
        // the screen. Anything we do right now will delay this, so wait until the next frame
        // before we do the rest, like reopening dictionaries and updating suggestions. So we
        // post a message.
        mHandler.postReopenDictionaries();
        loadSettings();
        if (mKeyboardSwitcher.getMainKeyboardView() != null) {
            // Reload keyboard because the current language has been changed.
            mKeyboardSwitcher.loadKeyboard(getCurrentInputEditorInfo(), mSettings.getCurrent(),
                    getCurrentAutoCapsState(), getCurrentRecapitalizeState());
        }
    }

    /**
     * After an input transaction has been executed, some state must be updated. This includes
     * the shift state of the keyboard and suggestions. This method looks at the finished
     * inputTransaction to find out what is necessary and updates the state accordingly.
     * @param inputTransaction The transaction that has been executed.
     */
    private void updateStateAfterInputTransaction(final InputTransaction inputTransaction) {
        switch (inputTransaction.getRequiredShiftUpdate()) {
        case InputTransaction.SHIFT_UPDATE_LATER:
            mHandler.postUpdateShiftState();
            break;
        case InputTransaction.SHIFT_UPDATE_NOW:
            mKeyboardSwitcher.requestUpdatingShiftState(getCurrentAutoCapsState(),
                    getCurrentRecapitalizeState());
            break;
        default: // SHIFT_NO_UPDATE
        }
        if (inputTransaction.requiresUpdateSuggestions()) {
            final int inputStyle;
            if (inputTransaction.mEvent.isSuggestionStripPress()) {
                // Suggestion strip press: no input.
                inputStyle = SuggestedWords.INPUT_STYLE_NONE;
            } else if (inputTransaction.mEvent.isGesture()) {
                inputStyle = SuggestedWords.INPUT_STYLE_TAIL_BATCH;
            } else {
                inputStyle = SuggestedWords.INPUT_STYLE_TYPING;
            }
            mHandler.postUpdateSuggestionStrip(inputStyle);
        }
        if (inputTransaction.didAffectContents()) {
            mSubtypeState.setCurrentSubtypeHasBeenUsed();
        }
    }

    private void hapticAndAudioFeedback(final int code, final int repeatCount) {
        final MainKeyboardView keyboardView = mKeyboardSwitcher.getMainKeyboardView();
        if (keyboardView != null && keyboardView.isInDraggingFinger()) {
            // No need to feedback while finger is dragging.
            return;
        }
        if (repeatCount > 0) {
            if (code == Constants.CODE_DELETE && !mInputLogic.mConnection.canDeleteCharacters()) {
                // No need to feedback when repeat delete key will have no effect.
                return;
            }
            // TODO: Use event time that the last feedback has been generated instead of relying on
            // a repeat count to thin out feedback.
            if (repeatCount % PERIOD_FOR_AUDIO_AND_HAPTIC_FEEDBACK_IN_KEY_REPEAT == 0) {
                return;
            }
        }
        final AudioAndHapticFeedbackManager feedbackManager =
                AudioAndHapticFeedbackManager.getInstance();
        if (repeatCount == 0) {
            // TODO: Reconsider how to perform haptic feedback when repeating key.
            feedbackManager.performHapticFeedback(keyboardView);
        }
        feedbackManager.performAudioFeedback(code);
    }

    // Callback of the {@link KeyboardActionListener}. This is called when a key is depressed;
    // release matching call is {@link #onReleaseKey(int,boolean)} below.
    @Override
    public void onPressKey(final int primaryCode, final int repeatCount,
            final boolean isSinglePointer) {
        if (primaryCode == Constants.CODE_SHORTCUT) {
            if (repeatCount == 0) beginQrboardVoiceHold(VOICE_TOUCH);
            return;
        }
        if (!isQrboardEditingKey(primaryCode)) {
            mKeyboardSwitcher.onPressKey(primaryCode, isSinglePointer, getCurrentAutoCapsState(),
                    getCurrentRecapitalizeState());
        }
        hapticAndAudioFeedback(primaryCode, repeatCount);
    }

    // Callback of the {@link KeyboardActionListener}. This is called when a key is released;
    // press matching call is {@link #onPressKey(int,int,boolean)} above.
    @Override
    public void onReleaseKey(final int primaryCode, final boolean withSliding) {
        if (primaryCode == Constants.CODE_SHORTCUT) {
            endQrboardVoiceHold(VOICE_TOUCH, withSliding);
            return;
        }
        if (!isQrboardEditingKey(primaryCode)) {
            mKeyboardSwitcher.onReleaseKey(primaryCode, withSliding, getCurrentAutoCapsState(),
                    getCurrentRecapitalizeState());
        }
    }

    private HardwareEventDecoder getHardwareKeyEventDecoder(final int deviceId) {
        final HardwareEventDecoder decoder = mHardwareEventDecoders.get(deviceId);
        if (null != decoder) return decoder;
        // TODO: create the decoder according to the specification
        final HardwareEventDecoder newDecoder = new HardwareKeyboardEventDecoder(deviceId);
        mHardwareEventDecoders.put(deviceId, newDecoder);
        return newDecoder;
    }

    private static boolean isTvDpadKey(final int keyCode) {
        return keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN
                || keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
                || keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER;
    }

    private static boolean isTvDpadActivationKey(final int keyCode) {
        // The TV remote's OK button is DPAD_CENTER. Do not reinterpret a physical ENTER
        // key as a request to reopen the IME after it has been hidden.
        return keyCode == KeyEvent.KEYCODE_DPAD_CENTER;
    }

    private void cancelTvDpadLongPress() {
        if(mKeyboardSwitcher!=null && mKeyboardSwitcher.getMainKeyboardView()!=null)
            mKeyboardSwitcher.getMainKeyboardView().finishQrAlternative(false);
        mHandler.removeCallbacks(mTvDpadLongPressRunnable);
        mTvDpadCenterDown = false;
        mTvDpadLongPressTriggered = false;
        mTvDpadSuggestionActivation = false;
    }

    // Hooks for hardware keyboard and Android TV remote.
    @Override
    public boolean onKeyDown(final int keyCode, final KeyEvent keyEvent) {
        if (isQrboardRemoteVoiceKey(keyCode, keyEvent) && qrboardVoiceEditor()) {
            if (keyEvent.getRepeatCount() == 0) {
                if (mQrboardVoiceOwner == VOICE_REMOTE) cancelQrboardDictation();
                mQrboardVoiceRemoteKeyDown = true;
                mQrboardRemoteDevice = keyEvent.getDeviceId();
                mQrboardRemoteCode = keyCode;
                Log.i("QR18Voice", "Remote DOWN key=" + keyCode
                        + " scan=" + keyEvent.getScanCode());
                if (!QrboardVoice.joinRemotePress()) beginQrboardVoiceHold(VOICE_REMOTE);
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_BACK && mQrboardVoice.active()) {
            cancelQrboardDictation();
            mTvDpadBackKeyConsumed = true;
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER && mQrboardVoiceCenterDown) {
            if (keyEvent.getRepeatCount() == 0) cancelQrboardDictation();
            else return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER && isInputViewShown()
                && (mSuggestionStripView == null || !mSuggestionStripView.isDpadFocusActive())) {
            final MainKeyboardView keyboard = mKeyboardSwitcher.getMainKeyboardView();
            if (keyboard != null && keyboard.getDpadSelectedKeyCode() == Constants.CODE_SHORTCUT) {
                if (keyEvent.getRepeatCount() == 0) {
                    mQrboardVoiceCenterDown = true;
                    beginQrboardVoiceHold(VOICE_CENTER);
                }
                return true;
            }
        }
        if (mEmojiAltPhysicalKeyDetector == null) {
            mEmojiAltPhysicalKeyDetector = new EmojiAltPhysicalKeyDetector(
                    getApplicationContext().getResources());
        }
        mEmojiAltPhysicalKeyDetector.onKeyDown(keyEvent);

        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (mTvDpadBackKeyConsumed) {
                return true;
            }
            if (isInputViewShown()) {
                final MainKeyboardView keyboardView = mKeyboardSwitcher.getMainKeyboardView();
                if (keyboardView != null && keyboardView.dismissMoreKeysPanelForDpad()) {
                    mTvDpadBackKeyConsumed = true;
                    return true;
                }
                if (mQrboardTextSelectionMode) {
                    cancelQrboardTextSelection(true /* collapseSelection */);
                    mTvDpadBackKeyConsumed = true;
                    Toast.makeText(this, "Режим выделения отменён",
                            Toast.LENGTH_SHORT).show();
                    return true;
                }
            }
        }

        if (isTvDpadKey(keyCode)) {
            // After BACK hides the IME, do not send OK to the stale selected key. If the editor
            // is still active, use OK to request the keyboard again; otherwise let the app handle it.
            if (!isInputViewShown()) {
                if (isTvDpadActivationKey(keyCode) && getCurrentInputConnection() != null) {
                    mConsumedTvDpadKeys.put(keyCode, Boolean.TRUE);
                    requestShowSelf(0);
                    return true;
                }
                return super.onKeyDown(keyCode, keyEvent);
            }

            final MainKeyboardView tvKeyboard = mKeyboardSwitcher.getMainKeyboardView();
            if (mSuggestionStripView != null && mSuggestionStripView.isDpadFocusActive()) {
                if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER) {
                    if (!mTvDpadCenterDown) {
                        mTvDpadCenterDown = true;
                        mTvDpadSuggestionActivation = true;
                        mQrboardCenterDownKey = Constants.CODE_UNSPECIFIED;
                        mTvDpadLongPressTriggered = false;
                        mHandler.removeCallbacks(mTvDpadLongPressRunnable);
                    }
                    mConsumedTvDpadKeys.put(keyCode, Boolean.TRUE);
                    return true;
                }
                if (mSuggestionStripView.handleDpadKey(keyCode)) {
                    mConsumedTvDpadKeys.put(keyCode, Boolean.TRUE);
                    return true;
                }
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP && tvKeyboard != null
                    && tvKeyboard.isDpadSelectedTopRow() && mSuggestionStripView != null
                    && mSuggestionStripView.enterDpadFocus()) {
                mConsumedTvDpadKeys.put(keyCode, Boolean.TRUE);
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER) {
                if (!mTvDpadCenterDown) {
                    mTvDpadCenterDown = true;
                    mTvDpadSuggestionActivation = false;
                    mQrboardCenterDownKey = tvKeyboard == null ? Constants.CODE_UNSPECIFIED
                            : tvKeyboard.getDpadSelectedKeyCode();
                    mTvDpadLongPressTriggered = false;
                    mHandler.removeCallbacks(mTvDpadLongPressRunnable);
                    final long timeout = tvKeyboard != null
                            && tvKeyboard.getDpadSelectedKeyCode() == Constants.CODE_CLEAR_ALL
                            ? QRBOARD_CLEAR_LONG_PRESS_TIMEOUT_MS
                            : TV_DPAD_LONG_PRESS_TIMEOUT_MS;
                    mHandler.postDelayed(mTvDpadLongPressRunnable, timeout);
                }
                mConsumedTvDpadKeys.put(keyCode, Boolean.TRUE);
                return true;
            }
            if (tvKeyboard != null && tvKeyboard.handleDpadKey(keyCode)) {
                mConsumedTvDpadKeys.put(keyCode, Boolean.TRUE);
                return true;
            }
            return super.onKeyDown(keyCode, keyEvent);
        }

        if (!ProductionFlags.IS_HARDWARE_KEYBOARD_SUPPORTED) {
            return super.onKeyDown(keyCode, keyEvent);
        }
        final Event event = getHardwareKeyEventDecoder(
                keyEvent.getDeviceId()).decodeHardwareKey(keyEvent);
        // If the event is not handled by LatinIME, we just pass it to the parent implementation.
        // If it's handled, we return true because we did handle it.
        if (event.isHandled()) {
            mInputLogic.onCodeInput(mSettings.getCurrent(), event,
                    mKeyboardSwitcher.getKeyboardShiftMode(),
                    // TODO: this is not necessarily correct for a hardware keyboard right now
                    mKeyboardSwitcher.getCurrentKeyboardScriptId(),
                    mHandler);
            return true;
        }
        return super.onKeyDown(keyCode, keyEvent);
    }

    @Override
    public boolean onKeyUp(final int keyCode, final KeyEvent keyEvent) {
        if (mQrboardVoiceRemoteKeyDown && mQrboardRemoteCode == keyCode
                && mQrboardRemoteDevice == keyEvent.getDeviceId()) {
            mQrboardVoiceRemoteKeyDown = false;
            Log.i("QR18Voice", "Remote UP key=" + keyCode
                    + " scan=" + keyEvent.getScanCode());
            if (!QrboardVoice.releaseRemotePress(keyEvent.isCanceled()))
                endQrboardVoiceHold(VOICE_REMOTE, keyEvent.isCanceled());
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER && mQrboardVoiceCenterDown) {
            mQrboardVoiceCenterDown = false;
            endQrboardVoiceHold(VOICE_CENTER, keyEvent.isCanceled());
            return true;
        }
        if (mEmojiAltPhysicalKeyDetector == null) {
            mEmojiAltPhysicalKeyDetector = new EmojiAltPhysicalKeyDetector(
                    getApplicationContext().getResources());
        }
        mEmojiAltPhysicalKeyDetector.onKeyUp(keyEvent);

        if (keyCode == KeyEvent.KEYCODE_BACK && mTvDpadBackKeyConsumed) {
            mTvDpadBackKeyConsumed = false;
            return true;
        }

        if (isTvDpadKey(keyCode)) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER && mTvDpadCenterDown) {
                mHandler.removeCallbacks(mTvDpadLongPressRunnable);
                final boolean longPressHandled = mTvDpadLongPressTriggered;
                final boolean clearWasPressed = mQrboardCenterDownKey == Constants.CODE_CLEAR_ALL;
                final boolean suggestionActivation = mTvDpadSuggestionActivation;
                mTvDpadCenterDown = false;
                mTvDpadLongPressTriggered = false;
                mTvDpadSuggestionActivation = false;
                mConsumedTvDpadKeys.remove(keyCode);
                if (longPressHandled && !clearWasPressed && !suggestionActivation) {
                    MainKeyboardView v=mKeyboardSwitcher.getMainKeyboardView();
                    if(v!=null)v.finishQrAlternative(!keyEvent.isCanceled() && isInputViewShown());
                }
                if (suggestionActivation) {
                    if (!keyEvent.isCanceled() && !longPressHandled && isInputViewShown() && mSuggestionStripView != null) {
                        mSuggestionStripView.activateDpadFocusedSuggestion();
                    }
                    return true;
                }
                if (!keyEvent.isCanceled() && !longPressHandled && !clearWasPressed && isInputViewShown()) {
                    final MainKeyboardView tvKeyboard = mKeyboardSwitcher.getMainKeyboardView();
                    if (tvKeyboard != null
                            && tvKeyboard.getDpadSelectedKeyCode() != Constants.CODE_CLEAR_ALL) {
                        tvKeyboard.handleDpadKey(KeyEvent.KEYCODE_DPAD_CENTER);
                    }
                }
                return true;
            }
            if (mConsumedTvDpadKeys.get(keyCode) != null) {
                mConsumedTvDpadKeys.remove(keyCode);
                return true;
            }
            // A DOWN that was not consumed by the IME must have its matching UP passed through too.
            return super.onKeyUp(keyCode, keyEvent);
        }

        if (!ProductionFlags.IS_HARDWARE_KEYBOARD_SUPPORTED) {
            return super.onKeyUp(keyCode, keyEvent);
        }
        final long keyIdentifier = keyEvent.getDeviceId() << 32 + keyEvent.getKeyCode();
        if (mInputLogic.mCurrentlyPressedHardwareKeys.remove(keyIdentifier)) {
            return true;
        }
        return super.onKeyUp(keyCode, keyEvent);
    }

    // onKeyDown and onKeyUp are the main events we are interested in. There are two more events
    // related to handling of hardware key events that we may want to implement in the future:
    // boolean onKeyLongPress(final int keyCode, final KeyEvent event);
    // boolean onKeyMultiple(final int keyCode, final int count, final KeyEvent event);

    // receive ringer mode change.
    private final BroadcastReceiver mRingerModeChangeReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(final Context context, final Intent intent) {
            final String action = intent.getAction();
            if (action.equals(AudioManager.RINGER_MODE_CHANGED_ACTION)) {
                AudioAndHapticFeedbackManager.getInstance().onRingerModeChanged();
            }
        }
    };

    /**
     * Starts {@link android.app.Activity} on the same display where the IME is shown.
     *
     * @param intent {@link Intent} to be used to start {@link android.app.Activity}.
     */
    private void startActivityOnTheSameDisplay(Intent intent) {
        // Note that WindowManager#getDefaultDisplay() returns the display ID associated with the
        // Context from which the WindowManager instance was obtained. Therefore the following code
        // returns the display ID for the window where the IME is shown.
        final int currentDisplayId = ((WindowManager) getSystemService(Context.WINDOW_SERVICE))
                .getDefaultDisplay().getDisplayId();

        startActivity(intent,
                ActivityOptions.makeBasic().setLaunchDisplayId(currentDisplayId).toBundle());
    }

    void launchSettings(final String extraEntryValue) {
        mInputLogic.commitTyped(mSettings.getCurrent(), LastComposedWord.NOT_A_SEPARATOR);
        requestHideSelf(0);
        final MainKeyboardView mainKeyboardView = mKeyboardSwitcher.getMainKeyboardView();
        if (mainKeyboardView != null) {
            mainKeyboardView.closing();
        }
        final Intent intent = new Intent();
        intent.setClass(LatinIME.this, com.android.inputmethod.latin.settings.TvSettings.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
                | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        intent.putExtra(SettingsActivity.EXTRA_SHOW_HOME_AS_UP, true);
        intent.putExtra(SettingsActivity.EXTRA_ENTRY_KEY, extraEntryValue);
        startActivityOnTheSameDisplay(intent);
    }

    private void showSubtypeSelectorAndSettings() {
        final CharSequence title = getString(R.string.english_ime_input_options);
        // TODO: Should use new string "Select active input modes".
        final CharSequence languageSelectionTitle = getString(R.string.language_selection_title);
        final CharSequence[] items = new CharSequence[] {
                languageSelectionTitle,
                getString(ApplicationUtils.getActivityTitleResId(this, SettingsActivity.class))
        };
        final String imeId = mRichImm.getInputMethodIdOfThisIme();
        final OnClickListener listener = new OnClickListener() {
            @Override
            public void onClick(DialogInterface di, int position) {
                di.dismiss();
                switch (position) {
                case 0:
                    final Intent intent = IntentUtils.getInputLanguageSelectionIntent(
                            imeId,
                            Intent.FLAG_ACTIVITY_NEW_TASK
                                    | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
                                    | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                    intent.putExtra(Intent.EXTRA_TITLE, languageSelectionTitle);
                    startActivityOnTheSameDisplay(intent);
                    break;
                case 1:
                    launchSettings(SettingsActivity.EXTRA_ENTRY_VALUE_LONG_PRESS_COMMA);
                    break;
                }
            }
        };
        final AlertDialog.Builder builder = new AlertDialog.Builder(
                DialogUtils.getPlatformDialogThemeContext(this));
        builder.setItems(items, listener).setTitle(title);
        final AlertDialog dialog = builder.create();
        dialog.setCancelable(true /* cancelable */);
        dialog.setCanceledOnTouchOutside(true /* cancelable */);
        showOptionDialog(dialog);
    }

    // TODO: Move this method out of {@link LatinIME}.
    private void showOptionDialog(final AlertDialog dialog) {
        final IBinder windowToken = mKeyboardSwitcher.getMainKeyboardView().getWindowToken();
        if (windowToken == null) {
            return;
        }

        final Window window = dialog.getWindow();
        final WindowManager.LayoutParams lp = window.getAttributes();
        lp.token = windowToken;
        lp.type = WindowManager.LayoutParams.TYPE_APPLICATION_ATTACHED_DIALOG;
        window.setAttributes(lp);
        window.addFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);

        mOptionsDialog = dialog;
        dialog.show();
    }

    @UsedForTesting
    SuggestedWords getSuggestedWordsForTest() {
        // You may not use this method for anything else than debug
        return DebugFlags.DEBUG_ENABLED ? mInputLogic.mSuggestedWords : null;
    }

    // DO NOT USE THIS for any other purpose than testing. This is information private to LatinIME.
    @UsedForTesting
    void waitForLoadingDictionaries(final long timeout, final TimeUnit unit)
            throws InterruptedException {
        mDictionaryFacilitator.waitForLoadingDictionariesForTesting(timeout, unit);
    }

    // DO NOT USE THIS for any other purpose than testing. This can break the keyboard badly.
    @UsedForTesting
    void replaceDictionariesForTest(final Locale locale) {
        final SettingsValues settingsValues = mSettings.getCurrent();
        mDictionaryFacilitator.resetDictionaries(this, locale,
            settingsValues.mUseContactsDict, settingsValues.mUsePersonalizedDicts,
            false /* forceReloadMainDictionary */,
            settingsValues.mAccount, "", /* dictionaryNamePrefix */
            this /* DictionaryInitializationListener */);
    }

    // DO NOT USE THIS for any other purpose than testing.
    @UsedForTesting
    void clearPersonalizedDictionariesForTest() {
        mDictionaryFacilitator.clearUserHistoryDictionary(this);
    }

    @UsedForTesting
    List<InputMethodSubtype> getEnabledSubtypesForTest() {
        return (mRichImm != null) ? mRichImm.getMyEnabledInputMethodSubtypeList(
                true /* allowsImplicitlySelectedSubtypes */) : new ArrayList<InputMethodSubtype>();
    }

    public void dumpDictionaryForDebug(final String dictName) {
        if (!mDictionaryFacilitator.isActive()) {
            resetDictionaryFacilitatorIfNecessary();
        }
        mDictionaryFacilitator.dumpDictionaryForDebug(dictName);
    }

    public void debugDumpStateAndCrashWithException(final String context) {
        final SettingsValues settingsValues = mSettings.getCurrent();
        final StringBuilder s = new StringBuilder(settingsValues.toString());
        s.append("\nAttributes : ").append(settingsValues.mInputAttributes)
                .append("\nContext : ").append(context);
        throw new RuntimeException(s.toString());
    }

    @Override
    protected void dump(final FileDescriptor fd, final PrintWriter fout, final String[] args) {
        super.dump(fd, fout, args);

        final Printer p = new PrintWriterPrinter(fout);
        p.println("LatinIME state :");
        p.println("  VersionCode = " + ApplicationUtils.getVersionCode(this));
        p.println("  VersionName = " + ApplicationUtils.getVersionName(this));
        final Keyboard keyboard = mKeyboardSwitcher.getKeyboard();
        final int keyboardMode = keyboard != null ? keyboard.mId.mMode : -1;
        p.println("  Keyboard mode = " + keyboardMode);
        final SettingsValues settingsValues = mSettings.getCurrent();
        p.println(settingsValues.dump());
        p.println(mDictionaryFacilitator.dump(this /* context */));
        // TODO: Dump all settings values
    }

    public boolean shouldSwitchToOtherInputMethods() {
        // TODO: Revisit here to reorganize the settings. Probably we can/should use different
        // strategy once the implementation of
        // {@link InputMethodManager#shouldOfferSwitchingToNextInputMethod} is defined well.
        final boolean fallbackValue = mSettings.getCurrent().mIncludesOtherImesInLanguageSwitchList;
        final IBinder token = getWindow().getWindow().getAttributes().token;
        if (token == null) {
            return fallbackValue;
        }
        return mRichImm.shouldOfferSwitchingToNextInputMethod(token, fallbackValue);
    }

    public boolean shouldShowLanguageSwitchKey() {
        return QrLanguages.enabled(this).size()>1;
    }

    /** @noinspection deprecation*/
    private void updateNavigationBarColor() {
        // This may happen for devices with a physical keyboard
        if (mInputView == null)
            return;

        if (BuildCompatUtils.EFFECTIVE_SDK_INT > Build.VERSION_CODES.R) {
            Drawable bg = mInputView.findViewById(R.id.keyboard_view).getBackground();
            Window w = getWindow().getWindow();
            if (bg instanceof ColorDrawable) {
                w.setNavigationBarColor(((ColorDrawable) bg).getColor());
            }

            int nightModeFlags = mDisplayContext.getResources().getConfiguration().uiMode &
                    Configuration.UI_MODE_NIGHT_MASK;
            int flags = FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS;
            if (nightModeFlags != Configuration.UI_MODE_NIGHT_YES) {
                flags |= APPEARANCE_LIGHT_NAVIGATION_BARS;
            }
            w.getDecorView().setSystemUiVisibility(flags);
        }
    }
}
