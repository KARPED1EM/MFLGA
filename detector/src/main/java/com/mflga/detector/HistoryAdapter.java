package com.mflga.detector;

import android.text.SpannableStringBuilder;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.TextView;
import com.mflga.detector.Timeline.Event;
import java.time.ZoneId;
import java.util.ArrayList;

final class HistoryAdapter extends BaseAdapter {
    static final class Feed {
        final ArrayList<Event> items = new ArrayList<>();
        Timeline.PageKey next;
        long generation;
        long revision = -1;
    }

    final Feed feed;
    private HistoryPeriods periods = new HistoryPeriods(System.currentTimeMillis(), ZoneId.systemDefault());

    HistoryAdapter(Feed feed) {
        this.feed = feed;
    }

    void apply(Timeline.Page page, boolean replace) {
        if (replace) feed.items.clear();
        feed.items.addAll(page.events());
        feed.next = page.next();
        periods = new HistoryPeriods(System.currentTimeMillis(), ZoneId.systemDefault());
        notifyDataSetChanged();
    }

    void refreshTime() {
        long now = System.currentTimeMillis();
        ZoneId zone = ZoneId.systemDefault();
        if (periods.needsRefresh(now, zone)) {
            periods = new HistoryPeriods(now, zone);
            notifyDataSetChanged();
        }
    }

    @Override public int getCount() { return feed.items.size(); }
    @Override public Event getItem(int position) { return feed.items.get(position); }
    @Override public long getItemId(int position) { return getItem(position).id(); }
    @Override public boolean hasStableIds() { return true; }
    @Override public boolean areAllItemsEnabled() { return false; }
    @Override public boolean isEnabled(int position) { return false; }

    private static int heading(HistoryPeriods.Period period) {
        return switch (period) {
            case FUTURE -> R.string.period_future;
            case LAST_HOUR -> R.string.period_hour;
            case TODAY -> R.string.period_today;
            case YESTERDAY -> R.string.period_yesterday;
            case THIS_WEEK -> R.string.period_week;
            case THIS_MONTH -> R.string.period_month;
            case LAST_30_DAYS -> R.string.period_30_days;
            case EARLIER -> R.string.period_earlier;
        };
    }

    @Override
    public View getView(int position, View view, ViewGroup parent) {
        var context = parent.getContext();
        if (view == null) view = LayoutInflater.from(context).inflate(R.layout.history_event, parent, false);
        var event = getItem(position);
        var period = periods.period(event.time());
        boolean first = position == 0 || period != periods.period(getItem(position - 1).time());
        TextView header = view.requireViewById(R.id.period);
        header.setVisibility(first ? View.VISIBLE : View.GONE);
        if (first) header.setText(heading(period));
        TextView timestamp = view.requireViewById(R.id.time);
        timestamp.setText(periods.timestamp(event.time()));
        TextView title = view.requireViewById(R.id.event_title);
        TextView summary = view.requireViewById(R.id.summary);
        TextView body = view.requireViewById(R.id.evidence);
        title.setText(SignalRow.name(context, event.signal()));
        timestamp.append("  ·  " + context.getString(SignalRow.group(event.signal().group)));
        var transition = new SpannableStringBuilder();
        SignalRow.appendStatus(context, transition, event.before().status());
        transition.append("   →   ");
        SignalRow.appendStatus(context, transition, event.after().status());
        summary.setText(transition);
        body.setText(context.getString(R.string.event_details, SignalRow.description(context, event.before()),
                SignalRow.description(context, event.after())));
        return view;
    }
}
