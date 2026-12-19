package com.mflga.detector;

import android.content.Context;
import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.mflga.detector.Signal.Counts;
import com.mflga.detector.Signal.Result;
import com.mflga.detector.Signal.Status;

final class SignalRow extends LinearLayout {
    private final TextView label;
    private final TextView detail;
    private final TextView state;
    private Signal.Reading current;

    SignalRow(Context context) {
        super(context);
        setOrientation(VERTICAL);
        LinearLayout heading = new LinearLayout(context);
        label = new TextView(context);
        label.setTextSize(14);
        label.setTextColor(context.getColor(R.color.ink));
        label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        heading.addView(label, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        state = new TextView(context);
        state.setTextSize(13);
        state.setPaddingRelative(Math.round(8 * getResources().getDisplayMetrics().density), 0, 0, 0);
        heading.addView(state);
        addView(heading, LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        detail = new TextView(context);
        detail.setTextSize(13);
        detail.setTextColor(context.getColor(R.color.muted));
        detail.setPadding(0, Math.round(4 * getResources().getDisplayMetrics().density), 0, 0);
        addView(detail);
    }

    void bind(Signal.Reading reading) {
        if (reading.equals(current)) return;
        current = reading;
        label.setText(name(getContext(), reading.signal()));
        var caption = new SpannableStringBuilder();
        appendStatus(getContext(), caption, reading.result().status());
        state.setText(caption);
        detail.setText(description(getContext(), reading.result()));
    }

    static String name(Context context, Signal signal) {
        return switch (signal) {
            case FL -> context.getString(R.string.signal_install);
            case XPOSED -> context.getString(R.string.signal_xposed);
            case MOCK -> context.getString(R.string.signal_mock);
            default -> signal.identifier;
        };
    }

    static int group(Signal.Group group) {
        return switch (group) {
            case APP -> R.string.group_apps;
            case BINDER -> R.string.group_binder;
            case LOCATION -> R.string.group_location;
            case SYSTEM -> R.string.group_system;
        };
    }

    static String description(Context context, Result result) {
        int id = switch (result.reason()) {
            case INSTALLED -> R.string.reason_installed;
            case PACKAGE_NOT_FOUND -> R.string.reason_no_package;
            case HANDLE -> R.string.reason_handle;
            case NO_HANDLE -> R.string.reason_no_handle;
            case TIMESTAMP -> R.string.reason_timestamp;
            case NO_TIMESTAMP -> R.string.reason_no_timestamp;
            case INVALID_TIMESTAMP -> R.string.reason_invalid_timestamp;
            case DIRECTORY_VISIBLE -> R.string.reason_directory;
            case PATH_VISIBLE -> R.string.reason_path;
            case PATH_MISSING -> R.string.reason_no_path;
            case MOCK_MARKED -> R.string.reason_mock;
            case MOCK_UNMARKED -> R.string.reason_no_mock;
            case NO_FIX -> R.string.reason_no_fix;
            case NO_PROVIDER -> R.string.location_unavailable;
            case DENIED -> R.string.reason_denied;
            case QUERY_FAILED -> R.string.reason_query;
        };
        String text = context.getString(id);
        return result.detail().isEmpty() ? text : text + " · " + result.detail();
    }

    static void appendStatus(Context context, SpannableStringBuilder text, Status status) {
        int id = switch (status) {
            case DETECTED -> R.string.status_detected;
            case NOT_DETECTED -> R.string.status_not_detected;
            case UNAVAILABLE -> R.string.status_unavailable;
        };
        colored(context, text, context.getString(id), status);
    }

    static CharSequence groupCounts(Context context, Counts counts) {
        var text = new SpannableStringBuilder();
        if (counts.summary() == Signal.Summary.NOT_DETECTED) {
            colored(context, text, context.getString(R.string.group_none_detected), Status.NOT_DETECTED);
            return text;
        }
        if (counts.detected() > 0) {
            colored(context, text, context.getString(R.string.count_detected, counts.detected()), Status.DETECTED);
        }
        if (counts.unavailable() > 0) {
            if (text.length() > 0) text.append(" · ");
            colored(context, text, context.getString(R.string.count_unavailable, counts.unavailable()), Status.UNAVAILABLE);
        }
        return text;
    }

    static int color(Status status) {
        return switch (status) {
            case DETECTED -> R.color.detected;
            case NOT_DETECTED -> R.color.not_detected;
            case UNAVAILABLE -> R.color.unavailable;
        };
    }

    private static void colored(Context context, SpannableStringBuilder text, String value, Status status) {
        int start = text.length();
        text.append(value);
        text.setSpan(new ForegroundColorSpan(context.getColor(color(status))), start, text.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }
}
