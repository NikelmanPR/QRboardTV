/*
 * Copyright (C) 2011 The Android Open Source Project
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

package com.android.inputmethod.latin.suggestions;

import android.content.Context;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.drawable.Drawable;
import androidx.core.view.ViewCompat;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.GestureDetector;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.View.OnClickListener;
import android.view.View.OnLongClickListener;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.accessibility.AccessibilityEvent;
import android.widget.ImageButton;
import android.widget.RelativeLayout;
import android.widget.TextView;

import com.android.inputmethod.accessibility.AccessibilityUtils;
import com.android.inputmethod.keyboard.Keyboard;
import com.android.inputmethod.keyboard.MainKeyboardView;
import com.android.inputmethod.keyboard.MoreKeysPanel;
import com.android.inputmethod.latin.AudioAndHapticFeedbackManager;
import com.android.inputmethod.latin.R;
import com.android.inputmethod.latin.SuggestedWords;
import com.android.inputmethod.latin.SuggestedWords.SuggestedWordInfo;
import com.android.inputmethod.latin.common.Constants;
import com.android.inputmethod.latin.define.DebugFlags;
import com.android.inputmethod.latin.settings.Settings;
import com.android.inputmethod.latin.settings.SettingsValues;
import com.android.inputmethod.latin.suggestions.MoreSuggestionsView.MoreSuggestionsListener;
import com.android.inputmethod.latin.utils.ImportantNoticeUtils;

import java.util.ArrayList;

public final class SuggestionStripView extends RelativeLayout implements OnClickListener,
        OnLongClickListener {
    public interface Listener {
        public void showImportantNoticeContents();
        public void pickSuggestionManually(SuggestedWordInfo word);
        public void onCodeInput(int primaryCode, int x, int y, boolean isKeyRepeat);
        default void onVoiceHoldStart() { }
        default void onVoiceHoldEnd(boolean cancelled) { }
    }

    static final boolean DBG = DebugFlags.DEBUG_ENABLED;
    private static final float DEBUG_INFO_TEXT_SIZE_IN_DIP = 6.0f;

    private final ViewGroup mSuggestionsStrip;
    private final ImageButton mVoiceKey;
    private int mVoiceIconColor = Color.TRANSPARENT;
    private final View mImportantNoticeStrip;
    MainKeyboardView mMainKeyboardView;

    private final View mMoreSuggestionsContainer;
    private final MoreSuggestionsView mMoreSuggestionsView;
    private final MoreSuggestions.Builder mMoreSuggestionsBuilder;

    private final ArrayList<TextView> mWordViews = new ArrayList<>();
    private final ArrayList<TextView> mDebugInfoViews = new ArrayList<>();
    private final ArrayList<View> mDividerViews = new ArrayList<>();

    Listener mListener;
    private SuggestedWords mSuggestedWords = SuggestedWords.getEmptyInstance();
    private int mStartIndexOfMoreSuggestions;
    private boolean mDpadFocusActive;
    private int mDpadFocusedPosition = -1;
    private int mSavedKeyboardDpadKeyCode = Constants.CODE_UNSPECIFIED;

    private final SuggestionStripLayoutHelper mLayoutHelper;
    private final StripVisibilityGroup mStripVisibilityGroup;

    private static class StripVisibilityGroup {
        private final View mSuggestionStripView;
        private final View mSuggestionsStrip;
        private final View mImportantNoticeStrip;

        public StripVisibilityGroup(final View suggestionStripView,
                final ViewGroup suggestionsStrip, final View importantNoticeStrip) {
            mSuggestionStripView = suggestionStripView;
            mSuggestionsStrip = suggestionsStrip;
            mImportantNoticeStrip = importantNoticeStrip;
            showSuggestionsStrip();
        }

        public void setLayoutDirection(final boolean isRtlLanguage) {
            final int layoutDirection = isRtlLanguage ? ViewCompat.LAYOUT_DIRECTION_RTL
                    : ViewCompat.LAYOUT_DIRECTION_LTR;
            ViewCompat.setLayoutDirection(mSuggestionStripView, layoutDirection);
            ViewCompat.setLayoutDirection(mSuggestionsStrip, layoutDirection);
            ViewCompat.setLayoutDirection(mImportantNoticeStrip, layoutDirection);
        }

        public void showSuggestionsStrip() {
            mSuggestionsStrip.setVisibility(VISIBLE);
            mImportantNoticeStrip.setVisibility(INVISIBLE);
        }

        public void showImportantNoticeStrip() {
            mSuggestionsStrip.setVisibility(INVISIBLE);
            mImportantNoticeStrip.setVisibility(VISIBLE);
        }

        public boolean isShowingImportantNoticeStrip() {
            return mImportantNoticeStrip.getVisibility() == VISIBLE;
        }
    }

    /**
     * Construct a {@link SuggestionStripView} for showing suggestions to be picked by the user.
     * @param context
     * @param attrs
     */
    public SuggestionStripView(final Context context, final AttributeSet attrs) {
        this(context, attrs, R.attr.suggestionStripViewStyle);
    }

    public SuggestionStripView(final Context context, final AttributeSet attrs,
            final int defStyle) {
        super(context, attrs, defStyle);

        final LayoutInflater inflater = LayoutInflater.from(context);
        inflater.inflate(R.layout.suggestions_strip, this);

        mSuggestionsStrip = (ViewGroup)findViewById(R.id.suggestions_strip);
        mVoiceKey = (ImageButton)findViewById(R.id.suggestions_strip_voice_key);
        mImportantNoticeStrip = findViewById(R.id.important_notice_strip);
        mStripVisibilityGroup = new StripVisibilityGroup(this, mSuggestionsStrip,
                mImportantNoticeStrip);

        for (int pos = 0; pos < SuggestedWords.MAX_SUGGESTIONS; pos++) {
            final TextView word = new TextView(context, null, R.attr.suggestionWordStyle);
            word.setContentDescription(getResources().getString(R.string.spoken_empty_suggestion));
            word.setOnClickListener(this);
            word.setOnLongClickListener(this);
            mWordViews.add(word);
            final View divider = inflater.inflate(R.layout.suggestion_divider, null);
            mDividerViews.add(divider);
            final TextView info = new TextView(context, null, R.attr.suggestionWordStyle);
            info.setTextColor(Color.WHITE);
            info.setTextSize(TypedValue.COMPLEX_UNIT_DIP, DEBUG_INFO_TEXT_SIZE_IN_DIP);
            mDebugInfoViews.add(info);
        }

        mLayoutHelper = new SuggestionStripLayoutHelper(
                context, attrs, defStyle, mWordViews, mDividerViews, mDebugInfoViews);

        mMoreSuggestionsContainer = inflater.inflate(R.layout.more_suggestions, null);
        mMoreSuggestionsView = (MoreSuggestionsView)mMoreSuggestionsContainer
                .findViewById(R.id.more_suggestions_view);
        mMoreSuggestionsBuilder = new MoreSuggestions.Builder(context, mMoreSuggestionsView);

        final Resources res = context.getResources();
        mMoreSuggestionsModalTolerance = res.getDimensionPixelOffset(
                R.dimen.config_more_suggestions_modal_tolerance);
        mMoreSuggestionsSlidingDetector = new GestureDetector(
                context, mMoreSuggestionsSlidingListener);

        final TypedArray keyboardAttr = context.obtainStyledAttributes(attrs,
                R.styleable.Keyboard, defStyle, R.style.SuggestionStripView);
        final Drawable iconVoice = keyboardAttr.getDrawable(R.styleable.Keyboard_iconShortcutKey);
        keyboardAttr.recycle();
        mVoiceKey.setImageDrawable(iconVoice);
        mVoiceKey.setOnClickListener(this);
        mVoiceKey.setOnTouchListener((v, event) -> {
            if (mListener == null) return false;
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    v.setPressed(true);
                    mListener.onVoiceHoldStart();
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    v.setPressed(false);
                    mListener.onVoiceHoldEnd(event.getActionMasked() == MotionEvent.ACTION_CANCEL);
                    return true;
                default:
                    return true;
            }
        });
        applyVoiceIconColor();
    }

    public void setVoiceIconColor(final int color) {
        mVoiceIconColor = color;
        applyVoiceIconColor();
    }

    private void applyVoiceIconColor() {
        if (mVoiceKey == null) return;
        if (mVoiceIconColor == Color.TRANSPARENT) {
            mVoiceKey.clearColorFilter();
        } else {
            mVoiceKey.setColorFilter(mVoiceIconColor, PorterDuff.Mode.SRC_IN);
        }
    }

    /**
     * A connection back to the input method.
     * @param listener
     */
    public void setListener(final Listener listener, final View inputView) {
        mListener = listener;
        mMainKeyboardView = (MainKeyboardView)inputView.findViewById(R.id.keyboard_view);
    }

    public void updateVisibility(final boolean shouldBeVisible, final boolean isFullscreenMode) {
        final int visibility = shouldBeVisible ? VISIBLE : GONE;
        setVisibility(visibility);
        if (visibility != VISIBLE) clearDpadFocus();
        refreshVoiceKeyVisibility();
        post(this::refreshVoiceKeyVisibility);
    }

    public void refreshVoiceKeyVisibility() {
        // The TV microphone belongs to the bottom row only.
        mVoiceKey.setVisibility(GONE);
    }

    public void setSuggestions(final SuggestedWords suggestedWords, final boolean isRtlLanguage) {
        final boolean restoreDpadFocus = mDpadFocusActive;
        final String previous = restoreDpadFocus ?
                mSuggestedWords.getLabel(ring.get(mDpadFocusedPosition)) : null;
        clear();
        mStripVisibilityGroup.setLayoutDirection(isRtlLanguage);
        mSuggestedWords = suggestedWords;
        mStartIndexOfMoreSuggestions = mLayoutHelper.layoutAndReturnStartIndexOfMoreSuggestions(
                getContext(), mSuggestedWords, mSuggestionsStrip, this);
        mStripVisibilityGroup.showSuggestionsStrip();
        prepareRing(isRtlLanguage);
        if (!suggestedWords.isEmpty()) {
            final boolean unmeasured = mSuggestionsStrip.getWidth() == 0;
            post(() -> {
                if (mSuggestedWords != suggestedWords || !isShown()) return;
                if (unmeasured && mSuggestionsStrip.getWidth() > 0) {
                    setSuggestions(suggestedWords, isRtlLanguage);
                    return;
                }
                int visibleWords = 0;
                for (TextView word : mWordViews) {
                    if (word.getParent() == mSuggestionsStrip && word.isShown()
                            && word.getWidth() > 0 && word.getHeight() > 0
                            && word.length() > 0) visibleWords++;
                }
                android.util.Log.i("QR20Suggest", "visibleWords=" + visibleWords
                        + " stripWidth=" + mSuggestionsStrip.getWidth());
            });
        }
        if (restoreDpadFocus) {
            for(int i=0;i<ring.size();i++) {
                if(TextUtils.equals(previous,mSuggestedWords.getLabel(ring.get(i)))) {
                    initial=i;
                    break;
                }
            }
            enterDpadFocus();
        }
    }

    private final ArrayList<Integer> ring = new ArrayList<>();
    private final ArrayList<View> idleViews = new ArrayList<>();
    private int initial;
    private int normalColor;
    private boolean rtl;

    private int px(int dp) {
        return Math.round(dp * getResources().getDisplayMetrics().density);
    }

    private void prepareRing(boolean reverse) {
        rtl = reverse;
        ring.clear();
        initial = 0;
        int distance = Integer.MAX_VALUE;
        final int middle = mSuggestionsStrip.getChildCount()/2;
        for (int i=0; i<mSuggestionsStrip.getChildCount(); ++i) {
            View v=mSuggestionsStrip.getChildAt(i);
            if (!(v instanceof TextView) || !(v.getTag() instanceof Integer) || !v.isEnabled()) continue;
            int index=(Integer)v.getTag();
            if(index<0 || index>=mSuggestedWords.size() || ring.contains(index)
                    || TextUtils.isEmpty(mSuggestedWords.getLabel(index))) continue;
            if(Math.abs(i-middle)<distance) {
                distance=Math.abs(i-middle);
                initial=ring.size();
                normalColor=((TextView)v).getCurrentTextColor();
            }
            ring.add(index);
        }
        if(ring.isEmpty())return;
        for(int i=0;i<mSuggestedWords.size();++i) {
            if(!ring.contains(i) && !mSuggestedWords.getInfo(i).isKindOf(SuggestedWordInfo.KIND_TYPED)
                    && !TextUtils.isEmpty(mSuggestedWords.getLabel(i))) ring.add(i);
        }
        if(ring.size()>1) {
            addArrow(true);
            addArrow(false);
        }
    }

    private void addArrow(boolean first) {
        final boolean right = first == rtl;
        TextView a=new TextView(getContext());
        a.setGravity(android.view.Gravity.CENTER);
        a.setIncludeFontPadding(false);
        a.setText(right ? "\u276f" : "\u276e");
        a.setTextSize(TypedValue.COMPLEX_UNIT_DIP,18);
        a.setTextColor(normalColor);
        a.setContentDescription(right ? "Вправо" : "Влево");
        a.setOnClickListener(v -> {
            if(isDpadFocusActive() || enterDpadFocus()) moveRing(right);
        });
        a.setFocusable(false);
        mSuggestionsStrip.addView(a,first ? 0 : -1,new android.widget.LinearLayout.LayoutParams(px(32),-1));
    }

    private void drawRing() {
        mSuggestionsStrip.removeAllViews();
        if(ring.size()>1)addArrow(true);
        final int n=ring.size();
        for(int slot=0;slot<Math.min(n,3);slot++) {
            int pos=SuggestionDpadNavigator.slot(n,mDpadFocusedPosition,slot);
            int index=ring.get(pos);
            boolean selected=pos==mDpadFocusedPosition;
            TextView word=new TextView(getContext());
            word.setSingleLine(true);
            word.setEllipsize(TextUtils.TruncateAt.END);
            word.setGravity(android.view.Gravity.CENTER);
            word.setIncludeFontPadding(false);
            word.setTextSize(TypedValue.COMPLEX_UNIT_DIP,16);
            word.setText(mSuggestedWords.getLabel(index));
            word.setTag(index);
            word.setOnClickListener(this);
            word.setFocusable(false);
            word.setSelected(selected);
            word.setTextColor(selected ? Color.WHITE : normalColor);
            if(selected) {
                android.graphics.drawable.GradientDrawable bg=new android.graphics.drawable.GradientDrawable();
                bg.setColor(0xff005bbb);
                bg.setCornerRadius(px(10));
                bg.setStroke(px(2),0xff78e9ff);
                word.setBackground(bg);
                word.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            }
            word.setPadding(px(8),0,px(8),0);
            android.widget.LinearLayout.LayoutParams lp=new android.widget.LinearLayout.LayoutParams(0,-1,selected && n>=3 ? 1.35f:1f);
            lp.setMargins(px(3),px(2),px(3),px(2));
            mSuggestionsStrip.addView(word,lp);
        }
        if(n>1)addArrow(false);
    }

    private void moveRing(boolean right) {
        if(ring.size()<2)return;
        mDpadFocusedPosition=SuggestionDpadNavigator.rotate(ring.size(),mDpadFocusedPosition,right,rtl);
        drawRing();
    }

    public boolean canEnterDpadFocus() {
        return getVisibility()==VISIBLE && mSuggestionsStrip.getVisibility()==VISIBLE && !ring.isEmpty();
    }

    public boolean enterDpadFocus() {
        if(!canEnterDpadFocus())return false;
        if(mDpadFocusActive)return true;
        mSavedKeyboardDpadKeyCode=mMainKeyboardView==null ? Constants.CODE_UNSPECIFIED :
                mMainKeyboardView.getDpadSelectedKeyCode();
        if(mMainKeyboardView!=null)mMainKeyboardView.clearDpadSelection();
        idleViews.clear();
        for(int i=0;i<mSuggestionsStrip.getChildCount();i++)idleViews.add(mSuggestionsStrip.getChildAt(i));
        mDpadFocusActive=true;
        mDpadFocusedPosition=initial;
        drawRing();
        return true;
    }

    public boolean isDpadFocusActive() {
        return mDpadFocusActive && mDpadFocusedPosition >= 0;
    }

    /** Handles arrows while the remote highlight is on the suggestion strip. */
    public boolean handleDpadKey(final int keyCode) {
        if (!isDpadFocusActive()) return false;
        if (keyCode == android.view.KeyEvent.KEYCODE_DPAD_DOWN) {
            clearDpadFocus();
            return true;
        }
        if (keyCode == android.view.KeyEvent.KEYCODE_DPAD_UP) return true;
        if (keyCode == android.view.KeyEvent.KEYCODE_DPAD_LEFT
                || keyCode == android.view.KeyEvent.KEYCODE_DPAD_RIGHT) {
            moveRing(keyCode == android.view.KeyEvent.KEYCODE_DPAD_RIGHT);
            return true;
        }
        return false;
    }

    /** Activates the highlighted word using the regular AOSP suggestion-selection path. */
    public void activateDpadFocusedSuggestion() {
        if (!isDpadFocusActive() || mListener == null) return;
        final int index = ring.get(mDpadFocusedPosition);
        if (index < 0 || index >= mSuggestedWords.size()) {
            clearDpadFocus();
            return;
        }
        final SuggestedWordInfo wordInfo = mSuggestedWords.getInfo(index);
        clearDpadFocus(false /* restoreKeyboardFocus */);
        mListener.pickSuggestionManually(wordInfo);
        dismissMoreSuggestionsPanel();
    }

    public void clearDpadFocus() {
        clearDpadFocus(true /* restoreKeyboardFocus */);
    }

    private void clearDpadFocus(final boolean restoreKeyboardFocus) {
        if (!mDpadFocusActive) return;
        mSuggestionsStrip.removeAllViews();
        for(View child:idleViews)mSuggestionsStrip.addView(child);
        idleViews.clear();
        mDpadFocusedPosition = -1;
        mDpadFocusActive = false;
        if (restoreKeyboardFocus && mMainKeyboardView != null) {
            if (mSavedKeyboardDpadKeyCode != Constants.CODE_UNSPECIFIED) {
                mMainKeyboardView.restoreDpadFocus(mSavedKeyboardDpadKeyCode);
            } else {
                mMainKeyboardView.initializeDpadFocus();
            }
        }
        mSavedKeyboardDpadKeyCode = Constants.CODE_UNSPECIFIED;
    }

    public void setMoreSuggestionsHeight(final int remainingHeight) {
        mLayoutHelper.setMoreSuggestionsHeight(remainingHeight);
    }

    // This method checks if we should show the important notice (checks on permanent storage if
    // it has been shown once already or not, and if in the setup wizard). If applicable, it shows
    // the notice. In all cases, it returns true if it was shown, false otherwise.
    public boolean maybeShowImportantNoticeTitle() {
        final SettingsValues currentSettingsValues = Settings.getInstance().getCurrent();
        if (!ImportantNoticeUtils.shouldShowImportantNotice(getContext(), currentSettingsValues)) {
            return false;
        }
        if (getWidth() <= 0) {
            return false;
        }
        final String importantNoticeTitle = ImportantNoticeUtils.getSuggestContactsNoticeTitle(
                getContext());
        if (TextUtils.isEmpty(importantNoticeTitle)) {
            return false;
        }
        if (isShowingMoreSuggestionPanel()) {
            dismissMoreSuggestionsPanel();
        }
        clearDpadFocus();
        mLayoutHelper.layoutImportantNotice(mImportantNoticeStrip, importantNoticeTitle);
        mStripVisibilityGroup.showImportantNoticeStrip();
        mImportantNoticeStrip.setOnClickListener(this);
        return true;
    }

    public void clear() {
        clearDpadFocus();
        ring.clear();
        mSuggestionsStrip.removeAllViews();
        removeAllDebugInfoViews();
        mStripVisibilityGroup.showSuggestionsStrip();
        dismissMoreSuggestionsPanel();
    }

    private void removeAllDebugInfoViews() {
        // The debug info views may be placed as children views of this {@link SuggestionStripView}.
        for (final View debugInfoView : mDebugInfoViews) {
            final ViewParent parent = debugInfoView.getParent();
            if (parent instanceof ViewGroup) {
                ((ViewGroup)parent).removeView(debugInfoView);
            }
        }
    }

    private final MoreSuggestionsListener mMoreSuggestionsListener = new MoreSuggestionsListener() {
        @Override
        public void onSuggestionSelected(final SuggestedWordInfo wordInfo) {
            mListener.pickSuggestionManually(wordInfo);
            dismissMoreSuggestionsPanel();
        }

        @Override
        public void onCancelInput() {
            dismissMoreSuggestionsPanel();
        }
    };

    private final MoreKeysPanel.Controller mMoreSuggestionsController =
            new MoreKeysPanel.Controller() {
        @Override
        public void onDismissMoreKeysPanel() {
            mMainKeyboardView.onDismissMoreKeysPanel();
        }

        @Override
        public void onShowMoreKeysPanel(final MoreKeysPanel panel) {
            mMainKeyboardView.onShowMoreKeysPanel(panel);
        }

        @Override
        public void onCancelMoreKeysPanel() {
            dismissMoreSuggestionsPanel();
        }
    };

    public boolean isShowingMoreSuggestionPanel() {
        return mMoreSuggestionsView.isShowingInParent();
    }

    public void dismissMoreSuggestionsPanel() {
        mMoreSuggestionsView.dismissMoreKeysPanel();
    }

    @Override
    public boolean onLongClick(final View view) {
        AudioAndHapticFeedbackManager.getInstance().performHapticAndAudioFeedback(
                Constants.NOT_A_CODE, this);
        return showMoreSuggestions();
    }

    boolean showMoreSuggestions() {
        final Keyboard parentKeyboard = mMainKeyboardView.getKeyboard();
        if (parentKeyboard == null) {
            return false;
        }
        final SuggestionStripLayoutHelper layoutHelper = mLayoutHelper;
        if (mSuggestedWords.size() <= mStartIndexOfMoreSuggestions) {
            return false;
        }
        final int stripWidth = getWidth();
        final View container = mMoreSuggestionsContainer;
        final int maxWidth = stripWidth - container.getPaddingLeft() - container.getPaddingRight();
        final MoreSuggestions.Builder builder = mMoreSuggestionsBuilder;
        builder.layout(mSuggestedWords, mStartIndexOfMoreSuggestions, maxWidth,
                (int)(maxWidth * layoutHelper.mMinMoreSuggestionsWidth),
                layoutHelper.getMaxMoreSuggestionsRow(), parentKeyboard);
        mMoreSuggestionsView.setKeyboard(builder.build());
        container.measure(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);

        final MoreKeysPanel moreKeysPanel = mMoreSuggestionsView;
        final int pointX = stripWidth / 2;
        final int pointY = -layoutHelper.mMoreSuggestionsBottomGap;
        moreKeysPanel.showMoreKeysPanel(this, mMoreSuggestionsController, pointX, pointY,
                mMoreSuggestionsListener);
        mOriginX = mLastX;
        mOriginY = mLastY;
        for (int i = 0; i < mStartIndexOfMoreSuggestions; i++) {
            mWordViews.get(i).setPressed(false);
        }
        return true;
    }

    // Working variables for {@link onInterceptTouchEvent(MotionEvent)} and
    // {@link onTouchEvent(MotionEvent)}.
    private int mLastX;
    private int mLastY;
    private int mOriginX;
    private int mOriginY;
    private final int mMoreSuggestionsModalTolerance;
    private boolean mNeedsToTransformTouchEventToHoverEvent;
    private boolean mIsDispatchingHoverEventToMoreSuggestions;
    private final GestureDetector mMoreSuggestionsSlidingDetector;
    private final GestureDetector.OnGestureListener mMoreSuggestionsSlidingListener =
            new GestureDetector.SimpleOnGestureListener() {
        @Override
        public boolean onScroll(MotionEvent down, MotionEvent me, float deltaX, float deltaY) {
            final float dy = me.getY() - down.getY();
            if (deltaY > 0 && dy < 0) {
                return showMoreSuggestions();
            }
            return false;
        }
    };

    @Override
    public boolean onInterceptTouchEvent(final MotionEvent me) {
        if (mStripVisibilityGroup.isShowingImportantNoticeStrip()) {
            return false;
        }
        // Detecting sliding up finger to show {@link MoreSuggestionsView}.
        if (!mMoreSuggestionsView.isShowingInParent()) {
            mLastX = (int)me.getX();
            mLastY = (int)me.getY();
            return mMoreSuggestionsSlidingDetector.onTouchEvent(me);
        }
        if (mMoreSuggestionsView.isInModalMode()) {
            return false;
        }

        final int action = me.getAction();
        final int index = me.getActionIndex();
        final int x = (int)me.getX(index);
        final int y = (int)me.getY(index);
        if (Math.abs(x - mOriginX) >= mMoreSuggestionsModalTolerance
                || mOriginY - y >= mMoreSuggestionsModalTolerance) {
            // Decided to be in the sliding suggestion mode only when the touch point has been moved
            // upward. Further {@link MotionEvent}s will be delivered to
            // {@link #onTouchEvent(MotionEvent)}.
            mNeedsToTransformTouchEventToHoverEvent =
                    AccessibilityUtils.getInstance().isTouchExplorationEnabled();
            mIsDispatchingHoverEventToMoreSuggestions = false;
            return true;
        }

        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP) {
            // Decided to be in the modal input mode.
            mMoreSuggestionsView.setModalMode();
        }
        return false;
    }

    @Override
    public boolean dispatchPopulateAccessibilityEvent(final AccessibilityEvent event) {
        // Don't populate accessibility event with suggested words and voice key.
        return true;
    }

    @Override
    public boolean onTouchEvent(final MotionEvent me) {
        if (!mMoreSuggestionsView.isShowingInParent()) {
            // Ignore any touch event while more suggestions panel hasn't been shown.
            // Detecting sliding up is done at {@link #onInterceptTouchEvent}.
            return true;
        }
        // In the sliding input mode. {@link MotionEvent} should be forwarded to
        // {@link MoreSuggestionsView}.
        final int index = me.getActionIndex();
        final int x = mMoreSuggestionsView.translateX((int)me.getX(index));
        final int y = mMoreSuggestionsView.translateY((int)me.getY(index));
        me.setLocation(x, y);
        if (!mNeedsToTransformTouchEventToHoverEvent) {
            mMoreSuggestionsView.onTouchEvent(me);
            return true;
        }
        // In sliding suggestion mode with accessibility mode on, a touch event should be
        // transformed to a hover event.
        final int width = mMoreSuggestionsView.getWidth();
        final int height = mMoreSuggestionsView.getHeight();
        final boolean onMoreSuggestions = (x >= 0 && x < width && y >= 0 && y < height);
        if (!onMoreSuggestions && !mIsDispatchingHoverEventToMoreSuggestions) {
            // Just drop this touch event because dispatching hover event isn't started yet and
            // the touch event isn't on {@link MoreSuggestionsView}.
            return true;
        }
        final int hoverAction;
        if (onMoreSuggestions && !mIsDispatchingHoverEventToMoreSuggestions) {
            // Transform this touch event to a hover enter event and start dispatching a hover
            // event to {@link MoreSuggestionsView}.
            mIsDispatchingHoverEventToMoreSuggestions = true;
            hoverAction = MotionEvent.ACTION_HOVER_ENTER;
        } else if (me.getActionMasked() == MotionEvent.ACTION_UP) {
            // Transform this touch event to a hover exit event and stop dispatching a hover event
            // after this.
            mIsDispatchingHoverEventToMoreSuggestions = false;
            mNeedsToTransformTouchEventToHoverEvent = false;
            hoverAction = MotionEvent.ACTION_HOVER_EXIT;
        } else {
            // Transform this touch event to a hover move event.
            hoverAction = MotionEvent.ACTION_HOVER_MOVE;
        }
        me.setAction(hoverAction);
        mMoreSuggestionsView.onHoverEvent(me);
        return true;
    }

    @Override
    public void onClick(final View view) {
        AudioAndHapticFeedbackManager.getInstance().performHapticAndAudioFeedback(
                Constants.CODE_UNSPECIFIED, this);
        if (view == mImportantNoticeStrip) {
            mListener.showImportantNoticeContents();
            return;
        }
        if (view == mVoiceKey) {
            mListener.onCodeInput(Constants.CODE_SHORTCUT,
                    Constants.SUGGESTION_STRIP_COORDINATE, Constants.SUGGESTION_STRIP_COORDINATE,
                    false /* isKeyRepeat */);
            return;
        }

        final Object tag = view.getTag();
        // {@link Integer} tag is set at
        // {@link SuggestionStripLayoutHelper#setupWordViewsTextAndColor(SuggestedWords,int)} and
        // {@link SuggestionStripLayoutHelper#layoutPunctuationSuggestions(SuggestedWords,ViewGroup}
        if (tag instanceof Integer) {
            final int index = (Integer) tag;
            if (index >= mSuggestedWords.size()) {
                return;
            }
            final SuggestedWordInfo wordInfo = mSuggestedWords.getInfo(index);
            mListener.pickSuggestionManually(wordInfo);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        clearDpadFocus();
        dismissMoreSuggestionsPanel();
    }

    @Override
    protected void onSizeChanged(final int w, final int h, final int oldw, final int oldh) {
        // Called by the framework when the size is known. Show the important notice if applicable.
        // This may be overriden by showing suggestions later, if applicable.
        if (oldw <= 0 && w > 0) {
            maybeShowImportantNoticeTitle();
        }
    }
}
