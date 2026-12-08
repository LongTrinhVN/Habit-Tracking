package vn.longtrinh.gymtrack;

import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;
import android.widget.RemoteViewsService;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** Today's events for the scrolling list in the wide widget. */
public class EventsService extends RemoteViewsService {
    @Override
    public RemoteViewsFactory onGetViewFactory(Intent intent) {
        return new Factory(getApplicationContext());
    }

    private static final class Factory implements RemoteViewsFactory {
        private final Context c;
        private List<Cal.Event> events = new ArrayList<>();

        Factory(Context c) {
            this.c = c;
        }

        @Override
        public void onDataSetChanged() {
            LocalDate today = LocalDate.now();
            events = Cal.canRead(c) ? Cal.forDay(Cal.range(c, today, today), today) : new ArrayList<>();
        }

        @Override
        public RemoteViews getViewAt(int position) {
            RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_event);
            if (position < 0 || position >= events.size()) return v;
            Cal.Event e = events.get(position);
            int accent = GymWidget.lift(e.color);
            v.setInt(R.id.evBar, "setBackgroundColor", accent);
            v.setTextViewText(R.id.evTime, Cal.time(new Store(c), e));
            v.setTextColor(R.id.evTime, accent);
            v.setTextViewText(R.id.evTitle, e.title);
            v.setOnClickFillInIntent(R.id.evRoot, new Intent());
            return v;
        }

        @Override
        public int getCount() {
            return events.size();
        }

        @Override
        public long getItemId(int position) {
            return position < events.size() ? events.get(position).id : position;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public RemoteViews getLoadingView() {
            return null;
        }

        @Override
        public int getViewTypeCount() {
            return 1;
        }

        @Override
        public void onCreate() {
        }

        @Override
        public void onDestroy() {
        }
    }
}
