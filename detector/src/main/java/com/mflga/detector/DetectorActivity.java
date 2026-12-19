package com.mflga.detector;

import android.Manifest;
import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.sqlite.SQLiteException;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.RoundedCorner;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.AbsListView;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.Space;
import android.widget.TextView;
import android.widget.Toast;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

public final class DetectorActivity extends Activity {
    static final String SHOW_HISTORY = "com.mflga.detector.SHOW_HISTORY";
    private static boolean clearing;
    private LinearLayout history;
    private boolean openHistory;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService databaseWorker = Executors.newSingleThreadExecutor();
    private Timeline timeline;
    private ListView list;
    private SignalPanel signals;
    private HistoryAdapter adapter;
    private TextView blank;
    private TextView backToTop;
    private boolean newChanges;
    private TextView clearAction;
    private Dialog confirmation;
    private Dialog language;
    private boolean asked;
    private boolean loading;
    private boolean restoreConfirmation;
    private long request;
    private long shownReadings = -1;
    private boolean readingsFailed;
    private boolean historyFailed;
    private int monitorProblem;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        timeline = new Timeline(getApplicationContext());
        var retained = (HistoryAdapter.Feed) getLastNonConfigurationInstance();
        boolean restore = retained != null && retained.generation == Timeline.clears.get() && retained.revision >= 0;
        adapter = new HistoryAdapter(restore ? retained : new HistoryAdapter.Feed());
        asked = state != null && state.getBoolean("asked");
        restoreConfirmation = state != null && state.getBoolean("confirm");
        openHistory = state == null ? SHOW_HISTORY.equals(getIntent().getAction()) : state.getBoolean("openHistory");
        buildPage(state);
        signals.setVisibility(View.GONE);
        bindSignals();
        if (restore) showHistoryState();
        else loadPage(null);
    }

    @Override
    public Object onRetainNonConfigurationInstance() {
        return adapter.feed;
    }

    private void buildPage(Bundle state) {
        Space scrollEnd = new Space(this);
        FrameLayout viewport = new FrameLayout(this);
        viewport.setBackgroundColor(getColor(R.color.paper));
        viewport.setOnApplyWindowInsetsListener((view, insets) -> {
            Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            int stableBottom = insets.getInsetsIgnoringVisibility(
                    WindowInsets.Type.navigationBars() | WindowInsets.Type.displayCutout()).bottom;
            int lowerCorners = Math.max(cornerRadius(insets, RoundedCorner.POSITION_BOTTOM_LEFT),
                    cornerRadius(insets, RoundedCorner.POSITION_BOTTOM_RIGHT));
            viewport.setPadding(bars.left, bars.top, bars.right, 0);
            int bottom = Math.max(Math.max(bars.bottom, stableBottom), lowerCorners);
            scrollEnd.setMinimumHeight(dp(80) + bottom);
            backToTop.setTranslationY(-bottom);
            return insets;
        });
        list = new ListView(this);
        list.setId(R.id.detector_feed);
        list.setPadding(dp(16), 0, dp(16), 0);
        list.setClipToPadding(false);
        list.setDivider(null);
        list.setSelector(new ColorDrawable(Color.TRANSPARENT));
        list.setDefaultFocusHighlightEnabled(false);
        list.setVerticalScrollBarEnabled(true);
        list.setVerticalScrollbarPosition(View.SCROLLBAR_POSITION_RIGHT);
        list.setScrollBarStyle(View.SCROLLBARS_OUTSIDE_OVERLAY);
        list.setScrollBarSize(dp(3));
        GradientDrawable thumb = shape(R.color.muted, 3);
        thumb.setSize(dp(3), dp(16));
        list.setVerticalScrollbarThumbDrawable(thumb);
        list.setSmoothScrollbarEnabled(true);
        list.setScrollbarFadingEnabled(true);
        list.setScrollBarDefaultDelayBeforeFade(650);
        list.setScrollBarFadeDuration(220);
        viewport.addView(list);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(0, dp(20), 0, 0);
        header.addView(BrandHeader.inflate(this, header));
        header.requireViewById(R.id.language).setOnClickListener(v -> language = DetectorDialogs.language(this));
        signals = new SignalPanel(this);
        if (state != null) signals.restore(state);
        signals.setPadding(0, dp(20), 0, 0);
        header.addView(signals, MATCH_PARENT, WRAP_CONTENT);
        history = new LinearLayout(this);
        history.setPadding(0, dp(12), 0, 0);
        history.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text(R.string.history_recent, 18, R.color.ink);
        title.setAccessibilityHeading(true);
        history.addView(title, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        clearAction = text(R.string.history_clear, 14, R.color.muted);
        clearAction.setOnClickListener(v -> confirmClear());
        clearAction.setVisibility(View.GONE);
        history.addView(clearAction);
        header.addView(history, MATCH_PARENT, WRAP_CONTENT);
        blank = text(R.string.history_empty, 14, R.color.muted);
        blank.setTypeface(Typeface.DEFAULT);
        blank.setVisibility(View.GONE);
        header.addView(blank, MATCH_PARENT, WRAP_CONTENT);

        backToTop = text(R.string.history_latest, 14, R.color.link);
        backToTop.setGravity(Gravity.CENTER);
        backToTop.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_back_to_top, 0, 0, 0);
        backToTop.setBackground(shape(R.color.highlight, 24));
        backToTop.setForeground(getDrawable(R.drawable.section_ripple));
        backToTop.setClipToOutline(true);
        backToTop.setElevation(dp(4));
        backToTop.setVisibility(View.INVISIBLE);
        backToTop.setOnClickListener(v -> {
            list.setSelectionFromTop(0, 0);
            if (newChanges) loadPage(null);
        });
        var cue = new FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.BOTTOM | Gravity.END);
        cue.setMarginEnd(dp(20));
        cue.bottomMargin = dp(16);
        viewport.addView(backToTop, cue);
        setNewChanges(false);

        list.addHeaderView(header, null, true);
        list.addFooterView(scrollEnd, null, false);
        list.setAdapter(adapter);
        list.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override public void onScrollStateChanged(AbsListView view, int state) {}
            @Override public void onScroll(AbsListView view, int first, int visible, int total) {
                updateBackToTop();
                if (!loading && !clearing && !historyFailed && adapter.feed.next != null && first + visible >= total - 8) {
                    loadPage(adapter.feed.next);
                }
            }
        });
        setContentView(viewport);
        int lightBars = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
        boolean dark = getResources().getConfiguration().isNightModeActive();
        getWindow().getInsetsController().setSystemBarsAppearance(dark ? 0 : lightBars, lightBars);
        viewport.requestApplyInsets();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (!SHOW_HISTORY.equals(intent.getAction())) return;
        if (language != null) language.dismiss();
        if (confirmation != null) confirmation.dismiss();
        openHistory = true;
        loadPage(null);
    }

    @Override
    protected void onPostResume() {
        super.onPostResume();
        if (!hasLocationPermission() && !asked) {
            asked = true;
            requestPermissions(new String[]{Manifest.permission.ACCESS_COARSE_LOCATION,
                    Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
        if (readingsFailed) shownReadings = -1;
        refreshPage(true);
    }

    @Override
    protected void onPause() {
        main.removeCallbacks(refresh);
        super.onPause();
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        state.putBoolean("asked", asked);
        state.putBoolean("openHistory", openHistory);
        signals.save(state);
        state.putBoolean("confirm", confirmation != null && confirmation.isShowing());
        super.onSaveInstanceState(state);
    }

    @Override
    protected void onDestroy() {
        main.removeCallbacks(refresh);
        if (confirmation != null) confirmation.dismiss();
        if (language != null) language.dismiss();
        request++;
        list.setOnScrollListener(null);
        databaseWorker.execute(timeline::close);
        databaseWorker.shutdown();
        super.onDestroy();
    }

    private boolean hasLocationPermission() {
        return checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    private final Runnable refresh = () -> refreshPage(false);

    private void refreshPage(boolean resumed) {
        if (!hasLocationPermission()) {
            monitorProblem = R.string.monitor_permission;
        } else if (!getSystemService(LocationManager.class).isLocationEnabled()) {
            monitorProblem = R.string.monitor_location_off;
        } else {
            monitorProblem = MonitorService.ensureStarted(this, resumed);
        }
        bindSignals();
        showMonitorState();
        adapter.refreshTime();
        clearAction.setEnabled(!clearing);
        if (!loading && !clearing) {
            if (adapter.feed.generation != Timeline.clears.get()) {
                loadPage(null);
            } else if (resumed && historyFailed) {
                loadPage(adapter.feed.next);
            } else if (!historyFailed && adapter.feed.revision != Timeline.eventsRevision.get()) {
                View first = list.getChildAt(0);
                if (list.getFirstVisiblePosition() == 0 && (first == null || first.getTop() >= 0)) {
                    loadPage(null);
                } else if (!newChanges) {
                    setNewChanges(true);
                }
            }
        }
        main.postDelayed(refresh, 1_000);
    }

    private void showMonitorState() {
        signals.monitor(readingsFailed && monitorProblem == 0 ? R.string.readings_failed : monitorProblem,
                readingsFailed ? 0 : MonitorService.liveSession());
    }

    private void bindSignals() {
        long revision = Timeline.readingsRevision.get();
        if (shownReadings == revision) return;
        shownReadings = revision;
        databaseWorker.execute(() -> {
            Timeline.Snapshot snapshot;
            try {
                snapshot = timeline.snapshot();
            } catch (SQLiteException e) {
                snapshot = null;
            }
            Timeline.Snapshot result = snapshot;
            main.post(() -> {
                if (isDestroyed() || revision != shownReadings) return;
                readingsFailed = result == null;
                signals.bind(readingsFailed ? new Timeline.Snapshot(0, java.util.List.of()) : result);
                signals.setVisibility(View.VISIBLE);
                showMonitorState();
            });
        });
    }

    private void setNewChanges(boolean pending) {
        newChanges = pending;
        backToTop.setText(pending ? getString(R.string.history_latest) : "");
        backToTop.setContentDescription(getString(pending ? R.string.back_to_latest : R.string.back_to_top));
        backToTop.setCompoundDrawablePadding(pending ? dp(6) : 0);
        backToTop.setPaddingRelative(dp(12), 0, dp(pending ? 16 : 12), 0);
        updateBackToTop();
    }

    private void updateBackToTop() {
        View first = list.getChildAt(0);
        boolean away = first != null && (list.getFirstVisiblePosition() > 0 || first.getTop() < -list.getHeight() * 0.75f);
        boolean visible = away || newChanges;
        if (visible == (backToTop.getVisibility() == View.VISIBLE)) return;
        backToTop.animate().cancel();
        backToTop.setVisibility(visible ? View.VISIBLE : View.INVISIBLE);
        if (visible) {
            backToTop.setAlpha(0f);
            backToTop.animate().alpha(1f).setDuration(150).start();
        }
    }

    private void loadPage(Timeline.PageKey after) {
        long generation = Timeline.clears.get();
        if (after != null && generation != adapter.feed.generation) return;
        long revision = Timeline.eventsRevision.get();
        long token = ++request;
        loading = true;
        historyFailed = false;
        if (generation != adapter.feed.generation) {
            adapter.feed.generation = generation;
            adapter.feed.revision = -1;
            adapter.apply(new Timeline.Page(java.util.List.of(), null), true);
            clearAction.setVisibility(View.GONE);
        }
        if (after == null && newChanges) setNewChanges(false);
        databaseWorker.execute(() -> {
            Timeline.Page page;
            try {
                page = timeline.events(after);
            } catch (SQLiteException e) {
                main.post(() -> {
                    if (token != request) return;
                    loading = false;
                    historyFailed = true;
                    if (adapter.isEmpty()) {
                        blank.setText(R.string.history_read_failed);
                        blank.setVisibility(View.VISIBLE);
                    } else {
                        Toast.makeText(this, R.string.history_read_failed, Toast.LENGTH_LONG).show();
                    }
                });
                return;
            }
            main.post(() -> {
                if (token != request) return;
                loading = false;
                if (generation != Timeline.clears.get()) return;
                if (after == null) {
                    adapter.feed.revision = revision;
                    adapter.feed.generation = generation;
                }
                adapter.apply(page, after == null);
                showHistoryState();
            });
        });
    }

    private void showHistoryState() {
        blank.setText(R.string.history_empty);
        blank.setVisibility(adapter.isEmpty() ? View.VISIBLE : View.GONE);
        clearAction.setVisibility(adapter.isEmpty() ? View.GONE : View.VISIBLE);
        if (restoreConfirmation && !adapter.isEmpty() && !clearing) confirmClear();
        restoreConfirmation = false;
        if (openHistory) {
            list.post(() -> {
                if (isDestroyed() || !openHistory) return;
                list.setSelectionFromTop(0, -history.getTop());
                openHistory = false;
            });
        }
    }

    private void confirmClear() {
        confirmation = DetectorDialogs.clear(this, this::clearHistory);
    }

    private void clearHistory() {
        if (clearing) return;
        clearing = true;
        clearAction.setEnabled(false);
        databaseWorker.execute(() -> {
            try {
                timeline.clearHistory();
            } catch (SQLiteException failure) {
                main.post(() -> Toast.makeText(getApplicationContext(), R.string.history_failed, Toast.LENGTH_LONG).show());
            } finally {
                main.post(() -> {
                    clearing = false;
                    if (!isDestroyed()) {
                        clearAction.setEnabled(true);
                        if (adapter.feed.generation != Timeline.clears.get()) loadPage(null);
                    }
                });
            }
        });
    }

    private TextView text(int id, int sp, int color) {
        TextView view = new TextView(this);
        view.setText(id);
        view.setTextSize(sp);
        view.setTextColor(getColor(color));
        view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        view.setMinHeight(dp(48));
        view.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        return view;
    }

    private GradientDrawable shape(int color, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(getColor(color));
        drawable.setCornerRadius(dp(radius));
        return drawable;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private static int cornerRadius(WindowInsets insets, int position) {
        RoundedCorner corner = insets.getRoundedCorner(position);
        return corner == null ? 0 : corner.getRadius();
    }
}
