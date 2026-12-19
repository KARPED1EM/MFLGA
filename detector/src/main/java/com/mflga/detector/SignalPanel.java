package com.mflga.detector;

import android.content.Context;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.mflga.detector.Signal.Counts;
import com.mflga.detector.Signal.Group;
import com.mflga.detector.Signal.Reading;
import com.mflga.detector.Signal.Summary;
import java.util.EnumMap;
import java.util.List;
import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

final class SignalPanel extends LinearLayout {
    private final TextView stale = text(13, R.color.muted, false);
    private final TextView headline = text(21, R.color.ink, true);
    private final TextView note = text(13, R.color.muted, false);
    private final TextView notice = text(13, R.color.muted, false);
    private final LinearLayout metrics = row();
    private final TextView[] numbers = new TextView[3];
    private final LinearLayout details = column();
    private final EnumMap<Group, Section> sections = new EnumMap<>(Group.class);
    private long session;

    SignalPanel(Context context) {
        super(context);
        setOrientation(VERTICAL);
        var overview = column();
        overview.setBackgroundResource(R.drawable.event_card);
        overview.setPadding(dp(16), dp(18), dp(16), dp(18));
        addView(overview, MATCH_PARENT, WRAP_CONTENT);
        stale.setText(R.string.status_last);
        stale.setPadding(0, 0, 0, dp(6));
        overview.addView(stale);
        headline.setAccessibilityHeading(true);
        headline.setCompoundDrawablePadding(dp(9));
        headline.setGravity(Gravity.CENTER_VERTICAL);
        overview.addView(headline);
        for (TextView message : List.of(note, notice)) {
            message.setPadding(0, dp(6), 0, 0);
            overview.addView(message);
        }
        metrics.setPadding(0, dp(18), 0, 0);
        overview.addView(metrics, MATCH_PARENT, WRAP_CONTENT);
        addMetric(0, R.string.status_detected, R.drawable.ic_detected);
        addMetric(1, R.string.status_not_detected, R.drawable.ic_absent);
        addMetric(2, R.string.status_unavailable, R.drawable.ic_unavailable);
        var title = text(18, R.color.ink, true);
        title.setText(R.string.signals_title);
        title.setAccessibilityHeading(true);
        title.setPadding(0, dp(24), 0, dp(10));
        details.addView(title);
        var card = column();
        card.setBackgroundResource(R.drawable.event_card);
        card.setClipToOutline(true);
        details.addView(card, MATCH_PARENT, WRAP_CONTENT);
        for (Group group : Group.values()) {
            Section section = new Section(group);
            sections.put(group, section);
            card.addView(section.container, MATCH_PARENT, WRAP_CONTENT);
        }
        addView(details, MATCH_PARENT, WRAP_CONTENT);
    }

    private void addMetric(int index, int label, int icon) {
        if (index != 0) metrics.addView(divider(), Math.max(1, dp(1)), dp(36));
        var cell = column();
        cell.setGravity(Gravity.CENTER);
        numbers[index] = text(25, R.color.ink, true);
        numbers[index].setFontFeatureSettings("tnum");
        cell.addView(numbers[index], WRAP_CONTENT, WRAP_CONTENT);
        TextView caption = text(13, R.color.muted, false);
        caption.setText(label);
        caption.setGravity(Gravity.CENTER);
        var symbol = getContext().getDrawable(icon);
        symbol.setBounds(0, 0, dp(15), dp(15));
        caption.setCompoundDrawablesRelative(symbol, null, null, null);
        caption.setCompoundDrawablePadding(dp(4));
        caption.setPadding(0, dp(3), 0, 0);
        cell.addView(caption, WRAP_CONTENT, WRAP_CONTENT);
        metrics.addView(cell, new LayoutParams(0, WRAP_CONTENT, 1));
    }

    void bind(Timeline.Snapshot snapshot) {
        session = snapshot.session();
        var items = snapshot.readings();
        var summary = Signal.fakeLocation(items);
        Counts counts = Counts.of(items);
        headline.setText(switch (summary) {
            case DETECTED -> R.string.overview_detected;
            case NOT_DETECTED -> R.string.overview_absent;
            case UNAVAILABLE -> R.string.overview_unavailable;
            case INCONCLUSIVE -> R.string.status_inconclusive;
            case EMPTY -> R.string.signals_empty;
        });
        headline.setCompoundDrawablesRelativeWithIntrinsicBounds(switch (summary) {
            case DETECTED -> R.drawable.ic_detected;
            case NOT_DETECTED -> R.drawable.ic_absent;
            default -> R.drawable.ic_unavailable;
        }, 0, 0, 0);
        boolean onlyMock = summary != Summary.DETECTED && counts.detected() > 0;
        note.setVisibility(onlyMock || summary == Summary.INCONCLUSIVE ? VISIBLE : GONE);
        note.setText(onlyMock ? R.string.overview_mock : R.string.overview_partial);
        metrics.setVisibility(items.isEmpty() ? GONE : VISIBLE);
        numbers[0].setText(getContext().getString(R.string.metric_number, counts.detected()));
        numbers[1].setText(getContext().getString(R.string.metric_number, counts.absent()));
        numbers[2].setText(getContext().getString(R.string.metric_number, counts.unavailable()));
        details.setVisibility(items.isEmpty() ? GONE : VISIBLE);
        boolean first = true;
        for (Group group : Group.values()) {
            var rows = items.stream().filter(item -> item.signal().group == group).toList();
            sections.get(group).bind(rows, first);
            if (!rows.isEmpty()) first = false;
        }
    }

    void monitor(int problem, long liveSession) {
        stale.setVisibility(session != 0 && session != liveSession ? VISIBLE : GONE);
        notice.setVisibility(problem == 0 ? GONE : VISIBLE);
        if (problem != 0 && !getContext().getString(problem).contentEquals(notice.getText())) {
            notice.setText(problem);
        }
    }

    void restore(Bundle state) {
        sections.forEach((group, section) -> {
            section.open = state.getBoolean(group.name());
            section.applyExpansion();
        });
    }

    void save(Bundle state) {
        sections.forEach((group, section) -> state.putBoolean(group.name(), section.open));
    }

    private final class Section {
        final LinearLayout container = column();
        final View line = divider();
        final TextView counts = text(13, R.color.muted, false);
        final ImageView chevron = new ImageView(getContext());
        final LinearLayout body = column();
        boolean open;

        Section(Group group) {
            LayoutParams rule = new LayoutParams(MATCH_PARENT, Math.max(1, dp(0.5f)));
            rule.setMarginStart(dp(16));
            rule.setMarginEnd(dp(16));
            container.addView(line, rule);
            container.setBackgroundResource(R.drawable.section_ripple);
            LinearLayout header = row();
            header.setMinimumHeight(dp(58));
            header.setPaddingRelative(dp(16), dp(12), dp(14), dp(12));
            TextView title = text(15, R.color.ink, true);
            title.setText(SignalRow.group(group));
            title.setPaddingRelative(0, 0, dp(8), 0);
            header.addView(title, new LayoutParams(0, WRAP_CONTENT, 1));
            counts.setGravity(Gravity.END);
            counts.setMaxWidth(dp(166));
            header.addView(counts);
            chevron.setImageResource(R.drawable.ic_chevron);
            chevron.setPaddingRelative(dp(8), 0, 0, 0);
            header.addView(chevron);
            container.setOnClickListener(v -> {
                open = !open;
                applyExpansion();
            });
            container.addView(header, MATCH_PARENT, WRAP_CONTENT);
            body.setPadding(dp(16), 0, dp(16), dp(16));
            container.addView(body, MATCH_PARENT, WRAP_CONTENT);
            applyExpansion();
        }

        void bind(List<Reading> rows, boolean first) {
            container.setVisibility(rows.isEmpty() ? GONE : VISIBLE);
            line.setVisibility(first ? GONE : VISIBLE);
            counts.setText(SignalRow.groupCounts(getContext(), Counts.of(rows)));
            while (body.getChildCount() > rows.size()) body.removeViewAt(body.getChildCount() - 1);
            for (int i = 0; i < rows.size(); i++) {
                if (i == body.getChildCount()) {
                    var item = new SignalRow(getContext());
                    item.setPadding(0, i == 0 ? 0 : dp(14), 0, 0);
                    body.addView(item, MATCH_PARENT, WRAP_CONTENT);
                }
                ((SignalRow) body.getChildAt(i)).bind(rows.get(i));
            }
        }

        void applyExpansion() {
            container.setStateDescription(getContext().getString(open ? R.string.expanded : R.string.collapsed));
            chevron.setScaleY(open ? -1 : 1);
            body.setVisibility(open ? VISIBLE : GONE);
        }
    }

    private LinearLayout row() {
        var row = new LinearLayout(getContext());
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }

    private LinearLayout column() {
        var column = new LinearLayout(getContext());
        column.setOrientation(VERTICAL);
        return column;
    }

    private View divider() {
        var divider = new View(getContext());
        divider.setBackgroundColor(getContext().getColor(R.color.divider));
        return divider;
    }

    private TextView text(int sp, int color, boolean medium) {
        var text = new TextView(getContext());
        text.setTextSize(sp);
        text.setTextColor(getContext().getColor(color));
        text.setIncludeFontPadding(false);
        if (medium) text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return text;
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
